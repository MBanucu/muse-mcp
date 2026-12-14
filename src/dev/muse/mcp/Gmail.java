package dev.muse.mcp;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;

/** Access-token refresh plus the two Gmail endpoints the tools need. */
public final class Gmail {
    private static final String TOKEN_URL = "https://oauth2.googleapis.com/token";
    private static final String API = "https://gmail.googleapis.com";

    private Gmail() {}

    public static synchronized String accessToken(McpService service) throws Exception {
        String current = Config.accessToken(service);
        long expiry = Config.expiry(service);
        if (!current.isEmpty() && expiry > System.currentTimeMillis() + 60_000L) {
            return current;
        }
        String body = "client_id=" + enc(Config.clientId(service))
                + "&client_secret=" + enc(Config.clientSecret(service))
                + "&refresh_token=" + enc(Config.refreshToken(service))
                + "&grant_type=refresh_token";
        JSONObject data = request("POST", TOKEN_URL, body,
                "application/x-www-form-urlencoded", null);
        String token = data.optString("access_token", "");
        if (token.isEmpty()) {
            throw new Exception("refresh returned no access_token");
        }
        long expiresIn = data.optLong("expires_in", 3600L);
        Config.saveAccessToken(service, token, System.currentTimeMillis() + expiresIn * 1000L);
        State.log("gmail: refreshed access token (valid " + expiresIn + "s)");
        return token;
    }

    public static JSONObject get(McpService service, String path) throws Exception {
        return request("GET", API + path, null, null, accessToken(service));
    }

    public static JSONObject post(McpService service, String path, JSONObject payload)
            throws Exception {
        return request("POST", API + path, payload.toString(), "application/json",
                accessToken(service));
    }

    public static void delete(McpService service, String path) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(API + path).openConnection();
        conn.setRequestMethod("DELETE");
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setRequestProperty("Authorization", "Bearer " + accessToken(service));
        int code = conn.getResponseCode();
        if (code >= 400) {
            InputStream stream = conn.getErrorStream();
            String text = stream == null ? "" : read(stream);
            throw new Exception("gmail " + code + ": "
                    + text.substring(0, Math.min(400, text.length())));
        }
    }

    private static JSONObject request(String method, String url, String body,
                                      String contentType, String bearer) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        if (bearer != null) {
            conn.setRequestProperty("Authorization", "Bearer " + bearer);
        }
        if (body != null) {
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", contentType);
            OutputStream out = conn.getOutputStream();
            out.write(body.getBytes("UTF-8"));
            out.close();
        }
        int code = conn.getResponseCode();
        InputStream stream = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
        String text = stream == null ? "" : read(stream);
        if (code >= 400) {
            throw new Exception("gmail " + code + ": "
                    + text.substring(0, Math.min(400, text.length())));
        }
        return new JSONObject(text);
    }

    private static String read(InputStream in) throws Exception {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int n;
        while ((n = in.read(chunk)) > 0) {
            buf.write(chunk, 0, n);
        }
        in.close();
        return buf.toString("UTF-8");
    }

    private static String enc(String value) throws Exception {
        return URLEncoder.encode(value == null ? "" : value, "UTF-8");
    }
}
