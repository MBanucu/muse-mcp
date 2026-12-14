package dev.muse.mcp;

import android.content.res.AssetManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Public tunnel. With an ngrok authtoken the tunnel uses a fixed domain; otherwise
 * it falls back to cloudflared (named tunnel token, or a quick tunnel).
 */
final class Tunnel {
    private static final String CLOUDFLARED_VERSION = "2026.12.0";
    private static final String NGROK_VERSION = "3.39.14";
    private static final Pattern QUICK = Pattern.compile(
            "https://[a-z0-9-]+\\.trycloudflare\\.com");
    private static final String NGROK_API = "http://127.0.0.1:4040/api/tunnels";

    private static final int MAX_ATTEMPTS = 3;

    private final McpService service;
    private Process process;
    private volatile boolean running;
    private volatile boolean stopping;
    private int attempts;

    Tunnel(McpService service) {
        this.service = service;
    }

    void start(int port) {
        if (process != null) {
            return;
        }
        // A previous instance may still hold the static endpoint (or the port), which
        // makes ngrok refuse to start. Kill our own leftovers first.
        killStaleProcesses();
        if (!Config.ngrokToken(service).isEmpty()) {
            startNgrok(port);
        } else {
            startCloudflared(port);
        }
    }

    private void startNgrok(int port) {
        try {
            String token = Config.ngrokToken(service);
            String domain = Config.publicUrl(service);
            File config = writeNgrokConfig(token);
            List<String> cmd = new ArrayList<String>();
            cmd.add(ensureBinary("ngrok", NGROK_VERSION).getAbsolutePath());
            cmd.add("http");
            cmd.add(String.valueOf(port));
            cmd.add("--config");
            cmd.add(config.getAbsolutePath());
            cmd.add("--log=stdout");
            cmd.add("--log-format=json");
            if (!domain.isEmpty()) {
                cmd.add("--url");
                cmd.add(domain);
            }
            State.setTunnel("starting", "");
            State.log("tunnel: starting ngrok"
                    + (domain.isEmpty() ? "" : " for " + domain));
            process = launch(cmd);
            running = true;
            startPump(false);
            startNgrokProbe();
        } catch (Exception e) {
            State.setTunnel("failed", "");
            State.log("tunnel: ngrok failed to start: " + e);
        }
    }

    private void startCloudflared(int port) {
        try {
            List<String> cmd = new ArrayList<String>();
            cmd.add(ensureBinary("cloudflared", CLOUDFLARED_VERSION).getAbsolutePath());
            cmd.add("tunnel");
            cmd.add("--no-autoupdate");
            String token = Config.tunnelToken(service);
            if (!token.isEmpty()) {
                cmd.add("run");
                cmd.add("--token");
                cmd.add(token);
                String publicUrl = Config.publicUrl(service);
                State.setTunnel("named", publicUrl);
                State.log("tunnel: starting named tunnel"
                        + (publicUrl.isEmpty() ? "" : " for " + publicUrl));
            } else {
                cmd.add("--url");
                cmd.add("http://127.0.0.1:" + port);
                State.setTunnel("starting", "");
                State.log("tunnel: starting quick tunnel");
            }
            process = launch(cmd);
            running = true;
            startPump(true);
        } catch (Exception e) {
            State.setTunnel("failed", "");
            State.log("tunnel: failed to start: " + e);
        }
    }

    /** ngrok refuses to start when --config points at a missing file, so write it first. */
    private File writeNgrokConfig(String token) throws Exception {
        File config = new File(service.getFilesDir(), "ngrok.yml");
        String body = "version: \"3\"\nagent:\n  authtoken: " + token + "\n";
        OutputStream out = new FileOutputStream(config);
        out.write(body.getBytes("UTF-8"));
        out.close();
        return config;
    }

    private Process launch(List<String> cmd) throws Exception {
        ProcessBuilder builder = new ProcessBuilder(cmd);
        builder.redirectErrorStream(true);
        Map<String, String> env = builder.environment();
        env.put("HOME", service.getFilesDir().getAbsolutePath());
        env.put("TMPDIR", service.getCacheDir().getAbsolutePath());
        env.remove("LD_LIBRARY_PATH");
        return builder.start();
    }

    /** ngrok reports the real URL through its local API; ask it until it answers. */
    private void startNgrokProbe() {
        Thread probe = new Thread(new Runnable() {
            public void run() {
                for (int i = 0; i < 40 && running && State.tunnelUrl().isEmpty(); i++) {
                    String url = ngrokUrl();
                    if (url != null && !url.isEmpty()) {
                        State.setTunnel("up", url);
                        State.log("tunnel: " + url);
                        return;
                    }
                    sleep(500);
                }
            }
        }, "mcp-ngrok-probe");
        probe.start();
    }

    private String ngrokUrl() {
        try {
            HttpURLConnection conn = (HttpURLConnection) new URL(NGROK_API).openConnection();
            conn.setConnectTimeout(3000);
            conn.setReadTimeout(3000);
            if (conn.getResponseCode() != 200) {
                return null;
            }
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            InputStream in = conn.getInputStream();
            byte[] chunk = new byte[4096];
            int n;
            while ((n = in.read(chunk)) > 0) {
                buf.write(chunk, 0, n);
            }
            in.close();
            JSONArray tunnels = new JSONObject(buf.toString("UTF-8")).optJSONArray("tunnels");
            if (tunnels == null || tunnels.length() == 0) {
                return null;
            }
            for (int i = 0; i < tunnels.length(); i++) {
                String url = tunnels.getJSONObject(i).optString("public_url", "");
                if (url.startsWith("https://")) {
                    return url;
                }
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    private void startPump(final boolean cloudflared) {
        Thread reader = new Thread(new Runnable() {
            public void run() {
                pump(cloudflared);
            }
        }, "mcp-tunnel");
        reader.start();
    }

    private void pump(boolean cloudflared) {
        try {
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), "UTF-8"));
            String line;
            while ((line = reader.readLine()) != null) {
                if (cloudflared && State.tunnelUrl().isEmpty()) {
                    Matcher m = QUICK.matcher(line);
                    if (m.find()) {
                        String url = m.group();
                        State.setTunnel("up", url);
                        State.log("tunnel: " + url);
                        continue;
                    }
                }
                if (line.contains("Registered tunnel connection")) {
                    State.log("tunnel: connected");
                    continue;
                }
                if (line.contains("unable to check interfaces")
                        || line.contains("failed to check for update")) {
                    continue; // harmless on Android
                }
                if (line.contains("\"eror\"") || line.contains("\"error\"")
                        || line.contains("ERR") || line.contains("failed")) {
                    State.log("tunnel: " + shorten(line));
                }
            }
        } catch (Exception e) {
            if (running) {
                State.log("tunnel: reader stopped: " + e.getMessage());
            }
        }
        if (running) {
            running = false;
            process = null;
            State.setTunnel("down", "");
            State.log("tunnel: exited");
            if (!stopping && attempts < MAX_ATTEMPTS) {
                attempts++;
                State.log("tunnel: retrying in 3s (" + attempts + "/" + MAX_ATTEMPTS + ")");
                sleep(3000);
                if (!stopping && Config.tunnelEnabled(service)) {
                    start(Config.port(service));
                }
            }
        }
    }

    /**
     * Tunnel binaries run as children of this app; after a crash or reinstall they
     * can outlive it and keep the endpoint busy, so sweep /proc for them.
     */
    private void killStaleProcesses() {
        String needle = new File(service.getFilesDir(), "bin").getAbsolutePath();
        File[] entries = new File("/proc").listFiles();
        if (entries == null) {
            return;
        }
        for (File entry : entries) {
            String name = entry.getName();
            if (!name.matches("[0-9]+")) {
                continue;
            }
            int pid = Integer.parseInt(name);
            if (pid == android.os.Process.myPid()) {
                continue;
            }
            String cmdline = readCmdline(pid);
            if (cmdline != null && cmdline.contains(needle)) {
                State.log("tunnel: stopping stale process " + pid);
                try {
                    new ProcessBuilder("kill", "-9", String.valueOf(pid))
                            .start().waitFor();
                    sleep(500);
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static String readCmdline(int pid) {
        try {
            byte[] bytes = readAll(new java.io.FileInputStream("/proc/" + pid + "/cmdline"));
            return new String(bytes, "UTF-8").replace('\0', ' ').trim();
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int n;
        while ((n = in.read(chunk)) > 0) {
            buf.write(chunk, 0, n);
        }
        in.close();
        return buf.toByteArray();
    }

    void stop() {
        stopping = true;
        running = false;
        if (process != null) {
            process.destroy();
            process = null;
        }
        State.setTunnel("off", "");
    }



    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }

    private static String shorten(String line) {
        return line.length() > 160 ? line.substring(0, 160) + "…" : line;
    }

    private File ensureBinary(String name, String version) throws Exception {
        File dir = new File(service.getFilesDir(), "bin");
        if (!dir.exists() && !dir.mkdirs()) {
            throw new Exception("cannot create " + dir);
        }
        String markerKey = name + "_asset";
        String marker = Config.prefs(service).getString(markerKey, "");
        File binary = new File(dir, name);
        if (!binary.isFile() || !version.equals(marker)) {
            AssetManager assets = service.getAssets();
            InputStream in = assets.open(name);
            OutputStream out = new FileOutputStream(binary);
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            out.close();
            in.close();
            Config.prefs(service).edit().putString(markerKey, version).apply();
            State.log("tunnel: installed " + name + " asset");
        }
        if (!binary.setExecutable(true, true)) {
            throw new Exception("cannot make " + name + " executable");
        }
        return binary;
    }
}
