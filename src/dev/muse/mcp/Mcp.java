package dev.muse.mcp;

import org.json.JSONArray;
import org.json.JSONObject;

/** JSON-RPC 2.0 / MCP message handling, one request at a time. */
public final class Mcp {
    private static final String PROTOCOL = "2025-03-26";

    private Mcp() {}

    /** Returns the reply object, or null for notifications. */
    public static JSONObject handle(McpService service, JSONObject msg) {
        Object id = msg.opt("id");
        String method = msg.optString("method", "");
        try {
            if ("initialize".equals(method)) {
                return reply(id, new JSONObject()
                        .put("protocolVersion", PROTOCOL)
                        .put("capabilities", new JSONObject().put("tools", new JSONObject()))
                        .put("serverInfo", new JSONObject()
                                .put("name", "gmail-filters")
                                .put("version", "1.0.0")));
            }
            if ("tools/list".equals(method)) {
                return reply(id, new JSONObject().put("tools", Tools.definitions()));
            }
            if ("tools/call".equals(method)) {
                JSONObject params = msg.optJSONObject("params");
                String name = params == null ? "" : params.optString("name", "");
                JSONObject args = params == null ? new JSONObject()
                        : params.optJSONObject("arguments");
                if (args == null) {
                    args = new JSONObject();
                }
                State.log("tool " + name);
                JSONObject result = Tools.call(service, name, args);
                JSONArray content = new JSONArray().put(new JSONObject()
                        .put("type", "text")
                        .put("text", resultToText(result)));
                return reply(id, new JSONObject().put("content", content));
            }
            if ("ping".equals(method)) {
                return reply(id, new JSONObject());
            }
            if (method.startsWith("notifications/")) {
                return null;
            }
            return errorReply(id, -32601, "method not found: " + method);
        } catch (Exception e) {
            if ("tools/call".equals(method)) {
                String message = e.getMessage() == null ? e.toString() : e.getMessage();
                State.log("tool error: " + message);
                try {
                    JSONArray content = new JSONArray().put(new JSONObject()
                            .put("type", "text")
                            .put("text", "ERROR: " + message));
                    return reply(id, new JSONObject()
                            .put("content", content)
                            .put("isError", true));
                } catch (Exception ignored) {
                    return errorReply(id, -32603, message);
                }
            }
            return errorReply(id, -32603, String.valueOf(e.getMessage()));
        }
    }

    /** Mirrors the old server: lists of entries are serialised bare, wrappers unwrapped. */
    private static String resultToText(JSONObject result) throws Exception {
        if (result.length() == 1 && result.has("result")) {
            Object inner = result.get("result");
            if (inner instanceof JSONArray) {
                return ((JSONArray) inner).toString(2);
            }
        }
        return result.toString(2);
    }

    private static JSONObject reply(Object id, JSONObject result) {
        try {
            return new JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", result);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static JSONObject errorReply(Object id, int code, String message) {
        try {
            return new JSONObject().put("jsonrpc", "2.0").put("id", id)
                    .put("error", new JSONObject().put("code", code).put("message", message));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
