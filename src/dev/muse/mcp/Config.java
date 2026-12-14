package dev.muse.mcp;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

/** All settings and credentials live in private SharedPreferences. */
public final class Config {
    private static final String FILE = "muse_mcp";

    private Config() {}

    public static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static boolean isConfigured(Context c) {
        SharedPreferences p = prefs(c);
        return !p.getString("token", "").isEmpty()
                && !p.getString("client_id", "").isEmpty()
                && !p.getString("refresh_token", "").isEmpty();
    }

    public static boolean hasGmail(Context c) {
        return !prefs(c).getString("refresh_token", "").isEmpty();
    }

    public static String token(Context c) {
        return prefs(c).getString("token", "");
    }

    public static int port(Context c) {
        return prefs(c).getInt("port", 8787);
    }

    public static void setPort(Context c, int port) {
        prefs(c).edit().putInt("port", port).apply();
    }

    public static String clientId(Context c) {
        return prefs(c).getString("client_id", "");
    }

    public static String clientSecret(Context c) {
        return prefs(c).getString("client_secret", "");
    }

    public static String refreshToken(Context c) {
        return prefs(c).getString("refresh_token", "");
    }

    public static String accessToken(Context c) {
        return prefs(c).getString("access_token", "");
    }

    public static long expiry(Context c) {
        return prefs(c).getLong("expiry", 0L);
    }

    public static void saveAccessToken(Context c, String token, long expiryMs) {
        prefs(c).edit().putString("access_token", token).putLong("expiry", expiryMs).apply();
    }

    public static boolean tunnelEnabled(Context c) {
        return prefs(c).getBoolean("tunnel", true);
    }

    public static void setTunnelEnabled(Context c, boolean enabled) {
        prefs(c).edit().putBoolean("tunnel", enabled).apply();
    }

    /** Optional named-tunnel token; when set the tunnel gets a stable hostname. */
    public static String tunnelToken(Context c) {
        return prefs(c).getString("tunnel_token", "");
    }

    public static void setTunnelToken(Context c, String token) {
        prefs(c).edit().putString("tunnel_token", token == null ? "" : token.trim()).apply();
    }

    /** ngrok authtoken; when set the tunnel runs through ngrok with a fixed domain. */
    public static String ngrokToken(Context c) {
        return prefs(c).getString("ngrok_authtoken", "");
    }

    public static void setNgrokToken(Context c, String token) {
        prefs(c).edit().putString("ngrok_authtoken", token == null ? "" : token.trim())
                .apply();
    }

    /** Public hostname shown in the app for a named tunnel. */
    public static String publicUrl(Context c) {
        return prefs(c).getString("public_url", "");
    }

    public static void setPublicUrl(Context c, String url) {
        prefs(c).edit().putString("public_url", url == null ? "" : url.trim()).apply();
    }

    public static boolean autostart(Context c) {
        return prefs(c).getBoolean("autostart", true);
    }

    /**
     * Applies the setup JSON, which is the old Termux files merged into one object:
     * { "token", "port", "tunnel", "tunnel_token", "installed": {...}, "tokens": {...} }
     */
    public static void applyJson(Context c, JSONObject json) throws Exception {
        JSONObject installed = json.optJSONObject("installed");
        JSONObject tokens = json.optJSONObject("tokens");

        SharedPreferences.Editor e = prefs(c).edit();
        if (json.has("token")) {
            e.putString("token", json.optString("token", "").trim());
        }
        if (json.has("port")) {
            e.putInt("port", json.optInt("port", 8787));
        }
        if (json.has("tunnel")) {
            e.putBoolean("tunnel", json.optBoolean("tunnel", true));
        }
        if (json.has("tunnel_token")) {
            e.putString("tunnel_token", json.optString("tunnel_token", "").trim());
        }
        if (json.has("public_url")) {
            e.putString("public_url", json.optString("public_url", "").trim());
        }
        if (json.has("ngrok_authtoken")) {
            e.putString("ngrok_authtoken", json.optString("ngrok_authtoken", "").trim());
        }
        if (installed != null) {
            e.putString("client_id", installed.optString("client_id", "").trim());
            e.putString("client_secret", installed.optString("client_secret", "").trim());
        }
        if (tokens != null) {
            String refresh = tokens.optString("refresh_token", "").trim();
            if (!refresh.isEmpty()) {
                e.putString("refresh_token", refresh);
            }
            String access = tokens.optString("access_token", "").trim();
            long expiresIn = tokens.optLong("expires_in", 0L);
            long expiry = tokens.optLong("expiry_date", 0L);
            if (expiresIn > 0 && expiry <= 0) {
                expiry = System.currentTimeMillis() + expiresIn * 1000L;
            }
            if (!access.isEmpty()) {
                e.putString("access_token", access);
                e.putLong("expiry", expiry);
            }
        }
        e.apply();
    }

    /** Serialises the settings back out; credentials included only when asked. */
    public static JSONObject toJson(Context c, boolean withSecrets) throws Exception {
        SharedPreferences p = prefs(c);
        JSONObject out = new JSONObject();
        out.put("port", port(c));
        out.put("tunnel", tunnelEnabled(c));
        if (withSecrets) {
            out.put("token", p.getString("token", ""));
            out.put("tunnel_token", p.getString("tunnel_token", ""));
            out.put("public_url", p.getString("public_url", ""));
            out.put("ngrok_authtoken", p.getString("ngrok_authtoken", ""));
            JSONObject installed = new JSONObject();
            installed.put("client_id", p.getString("client_id", ""));
            installed.put("client_secret", p.getString("client_secret", ""));
            out.put("installed", installed);
            JSONObject tokens = new JSONObject();
            tokens.put("refresh_token", p.getString("refresh_token", ""));
            tokens.put("access_token", p.getString("access_token", ""));
            tokens.put("expiry_date", p.getLong("expiry", 0L));
            out.put("tokens", tokens);
        }
        return out;
    }
}
