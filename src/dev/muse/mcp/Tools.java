package dev.muse.mcp;

import org.json.JSONArray;
import org.json.JSONObject;

/** The three Gmail tools, same behaviour as the old Node server. */
public final class Tools {
    private Tools() {}

    public static JSONArray definitions() {
        try {
            JSONArray tools = new JSONArray();

            JSONObject from = new JSONObject().put("type", "string")
                    .put("description", "Only return filters matching this from address");

            tools.put(new JSONObject()
                    .put("name", "gmail_list_filters")
                    .put("description", "List Gmail filters on the connected account. "
                            + "Optionally filter by from-address.")
                    .put("inputSchema", new JSONObject()
                            .put("type", "object")
                            .put("properties", new JSONObject().put("from", from))));

            tools.put(new JSONObject()
                    .put("name", "gmail_create_filter")
                    .put("description", "Create a Gmail filter that labels messages and "
                            + "optionally skips the inbox. Match on a sender, a Gmail search "
                            + "query, or both; at least one is required.")
                    .put("inputSchema", new JSONObject()
                            .put("type", "object")
                            .put("properties", new JSONObject()
                                    .put("from", new JSONObject().put("type", "string")
                                            .put("description", "Sender address to match"))
                                    .put("query", new JSONObject().put("type", "string")
                                            .put("description", "Gmail search query, e.g. "
                                                    + "list:(notifications.github.com) or "
                                                    + "to:me+freebuff@example.com"))
                                    .put("label", new JSONObject().put("type", "string")
                                            .put("description", "Label to apply (created if missing)"))
                                    .put("archive", new JSONObject().put("type", "boolean")
                                            .put("description", "Remove from inbox (default true)")))
                            .put("required", new JSONArray().put("label"))));

            tools.put(new JSONObject()
                    .put("name", "gmail_delete_filter")
                    .put("description", "Delete a Gmail filter by id. Ids come from "
                            + "gmail_list_filters.")
                    .put("inputSchema", new JSONObject()
                            .put("type", "object")
                            .put("properties", new JSONObject()
                                    .put("id", new JSONObject().put("type", "string")
                                            .put("description", "Filter id to delete")))
                            .put("required", new JSONArray().put("id"))));

            tools.put(new JSONObject()
                    .put("name", "gmail_delete_label")
                    .put("description", "Delete a Gmail label by name (case-insensitive). "
                            + "Messages stay in the mailbox; only the label goes away.")
                    .put("inputSchema", new JSONObject()
                            .put("type", "object")
                            .put("properties", new JSONObject()
                                    .put("name", new JSONObject().put("type", "string")
                                            .put("description", "Label name to delete")))
                            .put("required", new JSONArray().put("name"))));

            tools.put(new JSONObject()
                    .put("name", "gmail_list_labels")
                    .put("description", "List Gmail labels on the connected account.")
                    .put("inputSchema", new JSONObject()
                            .put("type", "object")
                            .put("properties", new JSONObject())));

            return tools;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    public static JSONObject call(McpService service, String name, JSONObject args)
            throws Exception {
        if ("gmail_delete_filter".equals(name)) {
            String id = args.optString("id", "").trim();
            if (id.isEmpty()) {
                throw new Exception("id is required");
            }
            Gmail.delete(service, "/gmail/v1/users/me/settings/filters/"
                    + java.net.URLEncoder.encode(id, "UTF-8"));
            return new JSONObject().put("deleted", true).put("id", id);
        }

        if ("gmail_delete_label".equals(name)) {
            String labelName = args.optString("name", "").trim();
            if (labelName.isEmpty()) {
                throw new Exception("name is required");
            }
            JSONArray labels = Gmail.get(service, "/gmail/v1/users/me/labels")
                    .optJSONArray("labels");
            JSONObject found = null;
            if (labels != null) {
                for (int i = 0; i < labels.length(); i++) {
                    JSONObject l = labels.getJSONObject(i);
                    if (labelName.equalsIgnoreCase(l.optString("name"))) {
                        found = l;
                        break;
                    }
                }
            }
            if (found == null) {
                throw new Exception("label not found: " + labelName);
            }
            Gmail.delete(service, "/gmail/v1/users/me/labels/"
                    + java.net.URLEncoder.encode(found.optString("id"), "UTF-8"));
            return new JSONObject()
                    .put("deleted", true)
                    .put("name", found.optString("name"))
                    .put("id", found.optString("id"));
        }

        if ("gmail_list_labels".equals(name)) {
            JSONArray labels = Gmail.get(service, "/gmail/v1/users/me/labels")
                    .optJSONArray("labels");
            JSONArray out = new JSONArray();
            if (labels != null) {
                for (int i = 0; i < labels.length(); i++) {
                    JSONObject l = labels.getJSONObject(i);
                    out.put(new JSONObject()
                            .put("id", l.optString("id"))
                            .put("name", l.optString("name"))
                            .put("type", l.optString("type")));
                }
            }
            return new JSONObject().put("result", out);
        }

        if ("gmail_list_filters".equals(name)) {
            JSONArray filters = Gmail.get(service, "/gmail/v1/users/me/settings/filters")
                    .optJSONArray("filter");
            JSONArray out = new JSONArray();
            String want = args.optString("from", "").toLowerCase();
            if (filters != null) {
                for (int i = 0; i < filters.length(); i++) {
                    JSONObject f = filters.getJSONObject(i);
                    String got = f.optJSONObject("criteria") != null
                            ? f.optJSONObject("criteria").optString("from", "").toLowerCase()
                            : "";
                    if (want.isEmpty() || want.equals(got)) {
                        out.put(f);
                    }
                }
            }
            return new JSONObject().put("result", out);
        }

        if ("gmail_create_filter".equals(name)) {
            String from = args.optString("from", "").trim();
            String query = args.optString("query", "").trim();
            String labelName = args.optString("label", "").trim();
            if (from.isEmpty() && query.isEmpty()) {
                throw new Exception("from or query is required");
            }
            if (labelName.isEmpty()) {
                throw new Exception("label is required");
            }
            boolean archive = args.optBoolean("archive", true);

            JSONObject label = ensureLabel(service, labelName);
            JSONObject labels = new JSONObject().put("id", label.optString("id"))
                    .put("name", label.optString("name"));

            JSONArray filters = Gmail.get(service, "/gmail/v1/users/me/settings/filters")
                    .optJSONArray("filter");
            if (filters != null) {
                for (int i = 0; i < filters.length(); i++) {
                    JSONObject f = filters.getJSONObject(i);
                    JSONObject criteria = f.optJSONObject("criteria");
                    String gotFrom = criteria == null ? "" : criteria.optString("from", "");
                    String gotQuery = criteria == null ? "" : criteria.optString("query", "");
                    if (!gotFrom.equalsIgnoreCase(from) || !gotQuery.equals(query)) {
                        continue;
                    }
                    JSONArray added = f.optJSONObject("action") == null ? null
                            : f.optJSONObject("action").optJSONArray("addLabelIds");
                    if (added == null) {
                        continue;
                    }
                    for (int j = 0; j < added.length(); j++) {
                        if (label.optString("id").equals(added.optString(j))) {
                            return new JSONObject()
                                    .put("created", false)
                                    .put("existing", f)
                                    .put("label", labels);
                        }
                    }
                }
            }

            JSONObject criteria = new JSONObject();
            if (!from.isEmpty()) {
                criteria.put("from", from);
            }
            if (!query.isEmpty()) {
                criteria.put("query", query);
            }
            JSONObject payload = new JSONObject()
                    .put("criteria", criteria)
                    .put("action", new JSONObject()
                            .put("addLabelIds", new JSONArray().put(label.optString("id")))
                            .put("removeLabelIds", archive
                                    ? new JSONArray().put("INBOX") : new JSONArray()));
            JSONObject created = Gmail.post(service, "/gmail/v1/users/me/settings/filters",
                    payload);
            return new JSONObject()
                    .put("created", true)
                    .put("filter", created)
                    .put("label", labels);
        }

        throw new Exception("unknown tool: " + name);
    }

    private static JSONObject ensureLabel(McpService service, String name) throws Exception {
        JSONArray labels = Gmail.get(service, "/gmail/v1/users/me/labels")
                .optJSONArray("labels");
        if (labels != null) {
            for (int i = 0; i < labels.length(); i++) {
                JSONObject l = labels.getJSONObject(i);
                if (name.equalsIgnoreCase(l.optString("name"))) {
                    return l;
                }
            }
        }
        return Gmail.post(service, "/gmail/v1/users/me/labels", new JSONObject()
                .put("name", name)
                .put("labelListVisibility", "labelShow")
                .put("messageListVisibility", "show"));
    }
}
