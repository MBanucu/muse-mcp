package dev.muse.mcp;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Minimal HTTP/1.1 server: GET /health and POST /mcp, bearer-token protected. */
final class HttpServer implements Runnable {
    private final McpService service;
    private final int port;
    private ServerSocket serverSocket;
    private volatile boolean running;

    HttpServer(McpService service, int port) {
        this.service = service;
        this.port = port;
    }

    void start() throws IOException {
        serverSocket = new ServerSocket();
        serverSocket.setReuseAddress(true);
        serverSocket.bind(new InetSocketAddress(port));
        running = true;
        Thread t = new Thread(this, "mcp-accept");
        t.start();
    }

    void stop() {
        running = false;
        try {
            if (serverSocket != null) {
                serverSocket.close();
            }
        } catch (IOException ignored) {
        }
    }

    public void run() {
        while (running) {
            final Socket client;
            try {
                client = serverSocket.accept();
            } catch (IOException e) {
                if (running) {
                    State.log("http: accept failed: " + e.getMessage());
                }
                continue;
            }
            Thread worker = new Thread(new Runnable() {
                public void run() {
                    handle(client);
                }
            }, "mcp-conn");
            worker.start();
        }
    }

    private void handle(Socket client) {
        try {
            client.setSoTimeout(20000);
            InputStream in = new BufferedInputStream(client.getInputStream());
            String requestLine = readLine(in);
            if (requestLine == null || requestLine.isEmpty()) {
                return;
            }
            String[] parts = requestLine.split(" ");
            String method = parts.length > 0 ? parts[0] : "";
            String target = parts.length > 1 ? parts[1] : "/";
            Map<String, String> headers = new HashMap<String, String>();
            String line;
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                int colon = line.indexOf(':');
                if (colon > 0) {
                    headers.put(line.substring(0, colon).trim().toLowerCase(Locale.US),
                            line.substring(colon + 1).trim());
                }
            }
            String path = target.contains("?") ? target.substring(0, target.indexOf('?')) : target;
            String query = target.contains("?") ? target.substring(target.indexOf('?') + 1) : "";
            int length = 0;
            try {
                length = Integer.parseInt(headers.containsKey("content-length")
                        ? headers.get("content-length") : "0");
            } catch (NumberFormatException ignored) {
            }
            byte[] raw = new byte[length];
            int read = 0;
            while (read < length) {
                int n = in.read(raw, read, length - read);
                if (n < 0) {
                    break;
                }
                read += n;
            }

            String auth = headers.containsKey("authorization") ? headers.get("authorization") : "";
            String bearer = auth.startsWith("Bearer ") ? auth.substring(7) : "";
            State.log(method + " " + path + (auth.isEmpty() ? " noauth" : " auth"));

            if ("/health".equals(path)) {
                respond(client, 200, "application/json", new JSONObject()
                        .put("ok", true)
                        .put("port", port)
                        .put("tunnel", State.tunnelState())
                        .put("url", State.tunnelUrl())
                        .toString());
                return;
            }
            if (!"/mcp".equals(path)) {
                respond(client, 404, "text/plain", "not found");
                return;
            }
            boolean authorised = Config.token(service).equals(bearer)
                    || Config.token(service).equals(param(query, "key"));
            if (!authorised) {
                respond(client, 401, "application/json", "{\"error\":\"unauthorized\"}");
                return;
            }
            if (!"POST".equals(method)) {
                respond(client, 405, "text/plain", "", "Allow: POST");
                return;
            }

            String body = new String(raw, 0, read, "UTF-8");
            boolean isBatch = body.trim().startsWith("[");
            JSONObject parsed = null;
            JSONArray messages = null;
            try {
                if (isBatch) {
                    messages = new JSONArray(body);
                } else {
                    parsed = new JSONObject(body);
                }
            } catch (Exception e) {
                respond(client, 400, "text/plain", "bad json");
                return;
            }

            if (isBatch) {
                JSONArray outArray = new JSONArray();
                int produced = 0;
                State.log("rpc batch of " + messages.length());
                for (int i = 0; i < messages.length(); i++) {
                    JSONObject reply = Mcp.handle(service, messages.getJSONObject(i));
                    if (reply != null) {
                        outArray.put(reply);
                        produced++;
                    }
                }
                if (produced == 0) {
                    respond(client, 202, "text/plain", "");
                } else {
                    respond(client, 200, "application/json", outArray.toString());
                }
                return;
            }

            JSONObject reply = Mcp.handle(service, parsed);
            if (reply == null) {
                respond(client, 202, "text/plain", "");
            } else {
                respond(client, 200, "application/json", reply.toString());
            }
        } catch (Exception e) {
            State.log("http: " + e);
            try {
                respond(client, 500, "text/plain", "error");
            } catch (Exception ignored) {
            }
        } finally {
            try {
                client.close();
            } catch (IOException ignored) {
            }
        }
    }

    private void respond(Socket client, int status, String contentType, String body)
            throws IOException {
        respond(client, status, contentType, body, null);
    }

    private void respond(Socket client, int status, String contentType, String body,
                         String extraHeader) throws IOException {
        byte[] bytes = body.getBytes("UTF-8");
        StringBuilder head = new StringBuilder();
        head.append("HTTP/1.1 ").append(status).append(' ')
                .append(status == 200 ? "OK" : status == 202 ? "Accepted"
                        : status == 400 ? "Bad Request" : status == 401 ? "Unauthorized"
                        : status == 404 ? "Not Found" : status == 405 ? "Method Not Allowed"
                        : "Error").append("\r\n");
        head.append("Content-Type: ").append(contentType).append("\r\n");
        head.append("Content-Length: ").append(bytes.length).append("\r\n");
        head.append("Connection: close\r\n");
        if (extraHeader != null) {
            head.append(extraHeader).append("\r\n");
        }
        head.append("\r\n");
        OutputStream out = client.getOutputStream();
        out.write(head.toString().getBytes("UTF-8"));
        out.write(bytes);
        out.flush();
    }

    private static String param(String query, String name) {
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0 && pair.substring(0, eq).equals(name)) {
                return pair.substring(eq + 1);
            }
        }
        return "";
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) >= 0) {
            if (c == '\n') {
                break;
            }
            if (c != '\r') {
                buf.write(c);
            }
        }
        if (c < 0 && buf.size() == 0) {
            return null;
        }
        return buf.toString("UTF-8");
    }
}
