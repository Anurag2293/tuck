package dev.anurag.tuck;

import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;
import static dev.anurag.tuck.Doc.*;
import javax.net.ssl.HttpsURLConnection;

final class Notion {
    interface Transport {
        Reply call(String method, String path, String token, byte[] body) throws IOException;
    }

    static final class Reply {
        final int code;
        final String body;
        Reply(int code, String body) { this.code = code; this.body = body; }
    }

    static String pageId(String input) {
        String path = input.trim().split("[?#]", 2)[0].replaceFirst("/+$", "");
        Matcher m = Pattern.compile("(?i)(?:^|[-/])([0-9a-f]{8}-?[0-9a-f]{4}-?[0-9a-f]{4}-?[0-9a-f]{4}-?[0-9a-f]{12})$").matcher(path);
        return m.find() ? m.group(1).replace("-", "").toLowerCase(java.util.Locale.ROOT) : "";
    }

    static JSONObject rich(String value) throws JSONException {
        return new JSONObject().put("type", "text").put("text", new JSONObject().put("content", value));
    }

    static boolean linkable(String url) {
        return url != null && url.length() < 2000 && url.matches("(?i)(https?://[^\\s/]+\\S*|mailto:\\S+@\\S+)");
    }

    private static List<JSONObject> rich(Doc d, int from, int to) throws JSONException {
        List<JSONObject> out = new ArrayList<>();
        for (Run r : d.runs(from,to)) for (int i = r.start; i < r.end;) {
            int end = Math.min(i + 1900, r.end);
            if (Character.isHighSurrogate(d.text.charAt(end - 1)) && end < r.end) end--;
            JSONObject one = rich(d.text.substring(i,end));
            if (linkable(r.link)) one.getJSONObject("text").put("link",new JSONObject().put("url",r.link));
            if (r.flags != 0) one.put("annotations",new JSONObject().put("bold",(r.flags & BOLD) != 0)
                .put("italic",(r.flags & ITALIC) != 0).put("strikethrough",(r.flags & STRIKE) != 0)
                .put("code",(r.flags & CODE) != 0));
            out.add(one);
            i = end;
        }
        return out;
    }

    static final String[] KINDS = {"paragraph","heading_1","heading_2","bulleted_list_item",
        "numbered_list_item","to_do","quote","code","heading_3","heading_4"};

    static List<JSONArray> parts(Doc d) throws JSONException { return group(tops(d)); }

    static List<JSONObject> tops(Doc d) throws JSONException {
        List<JSONObject> top = new ArrayList<>();
        if (d == null) return top;
        List<Integer> sizes = new ArrayList<>();
        JSONObject[] parents = new JSONObject[DEEPEST + 1];
        List<Line> lines = d.lines();
        for (int i = 0; i < lines.size(); i++) {
            Line l = lines.get(i);
            int end = l.end, type = l.type();
            List<JSONObject> text = new ArrayList<>(rich(d,l.start,end));
            while (type == PRE && i + 1 < lines.size() && lines.get(i + 1).type() == type) {
                Line more = lines.get(++i);
                text.add(rich("\n"));
                text.addAll(rich(d,more.start,more.end));
            }
            for (int k = 0; k == 0 || k < text.size(); k += 100) {
                JSONObject inner = new JSONObject().put("rich_text",new JSONArray(text.subList(k,Math.min(k + 100,text.size()))));
                if (type == CHECK) inner.put("checked",l.block.done);
                if (type == PRE) inner.put("language","plain text");
                JSONObject block = new JSONObject().put("object","block").put("type",KINDS[type]).put(KINDS[type],inner);
                int depth = l.block != null && l.block.list() ? l.block.indent : 0;
                JSONObject parent = null;
                for (int up = depth - 1; up >= 0 && parent == null; up--) parent = parents[up];
                JSONArray kids = parent == null ? null : parent.optJSONArray("children");
                if (parent != null && kids == null) parent.put("children",kids = new JSONArray());
                if (kids == null || kids.length() == 100 || sizes.get(sizes.size() - 1) >= 900) {
                    top.add(block);
                    sizes.add(1);
                    depth = 0;
                } else {
                    kids.put(block);
                    sizes.set(sizes.size() - 1,sizes.get(sizes.size() - 1) + 1);
                }
                Arrays.fill(parents,depth,parents.length,null);
                if (l.block != null && l.block.list()) parents[depth] = inner;
            }
        }
        return top;
    }

    private static int size(JSONObject block) throws JSONException {
        JSONArray kids = block.getJSONObject(block.getString("type")).optJSONArray("children");
        int n = 1;
        for (int i = 0; kids != null && i < kids.length(); i++) n += size(kids.getJSONObject(i));
        return n;
    }

    /** Blocks in groups small enough for one request each. Always at least one group. */
    static List<JSONArray> group(List<JSONObject> top) throws JSONException {
        List<JSONArray> out = new ArrayList<>();
        JSONArray group = new JSONArray();
        int count = 0;
        for (int i = 0; i < top.size(); i++) {
            int size = size(top.get(i));
            if (group.length() == 100 || (count > 0 && count + size > 950)) {
                out.add(group);
                group = new JSONArray();
                count = 0;
            }
            group.put(top.get(i));
            count += size;
        }
        out.add(group);
        return out;
    }

    static JSONObject titled(String title) throws JSONException {
        return new JSONObject().put("properties",new JSONObject()
            .put("title",new JSONArray().put(rich(title.trim().isEmpty() ? "Untitled" : title.substring(0,Math.min(1900,title.length()))))));
    }

    static byte[] bytes(JSONObject o) { return o.toString().getBytes(StandardCharsets.UTF_8); }

    static JSONObject create(String page, String title, JSONArray blocks) throws JSONException {
        return titled(title).put("parent",new JSONObject().put("type","page_id").put("page_id",page)).put("children",blocks);
    }

    static Reply call(String method, String path, String token, byte[] body) throws IOException {
        HttpsURLConnection c = (HttpsURLConnection) new URL("https://api.notion.com/v1/" + path).openConnection();
        try {
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(10000);
            c.setReadTimeout(20000);
            c.setRequestMethod(method);
            c.setRequestProperty("Authorization", "Bearer " + token);
            c.setRequestProperty("Notion-Version", "2026-12-01");
            if (body != null) {
                c.setRequestProperty("Content-Type", "application/json");
                c.setDoOutput(true);
                c.setFixedLengthStreamingMode(body.length);
                try (OutputStream stream = c.getOutputStream()) { stream.write(body); }
            }
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) return new Reply(code,"");
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream all = new ByteArrayOutputStream();
                byte[] part = new byte[8192];
                for (int n; (n = in.read(part)) > 0;) all.write(part,0,n);
                return new Reply(code,new String(all.toByteArray(),StandardCharsets.UTF_8));
            }
        } finally { c.disconnect(); }
    }
}
