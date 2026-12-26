package dev.anurag.tuck;

import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.regex.*;
import javax.net.ssl.HttpsURLConnection;

final class Notion {
    interface Transport {
        int post(String token, byte[] body) throws IOException;
    }

    static String pageId(String input) {
        String path = input.trim().split("[?#]", 2)[0].replaceFirst("/+$", "");
        Matcher m = Pattern.compile("(?i)(?:^|[-/])([0-9a-f]{8}-?[0-9a-f]{4}-?[0-9a-f]{4}-?[0-9a-f]{4}-?[0-9a-f]{12})$").matcher(path);
        return m.find() ? m.group(1).replace("-", "").toLowerCase(java.util.Locale.ROOT) : "";
    }

    static JSONObject rich(String value) throws JSONException {
        return new JSONObject().put("type", "text").put("text", new JSONObject().put("content", value));
    }

    static byte[] payload(String page, String title, String body) throws JSONException {
        JSONArray blocks = new JSONArray();
        JSONArray pieces = new JSONArray();
        for (int i = 0; i < body.length();) {
            int end = Math.min(i + 1900, body.length());
            if (Character.isHighSurrogate(body.charAt(end - 1)) && end < body.length()) end--;
            pieces.put(rich(body.substring(i, end)));
            i = end;
        }
        if (pieces.length() > 0) {
            blocks.put(new JSONObject().put("object","block").put("type","paragraph")
                .put("paragraph", new JSONObject().put("rich_text", pieces)));
        }
        return new JSONObject().put("parent", new JSONObject().put("type","page_id").put("page_id",page))
            .put("properties", new JSONObject().put("title", new JSONArray().put(rich(title.trim().isEmpty() ? "Untitled" : title))))
            .put("children", blocks).toString().getBytes(StandardCharsets.UTF_8);
    }

    static int post(String token, byte[] body) throws IOException {
        HttpsURLConnection c = (HttpsURLConnection) new URL("https://api.notion.com/v1/pages").openConnection();
        try {
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(10000);
            c.setReadTimeout(15000);
            c.setRequestMethod("POST");
            c.setRequestProperty("Authorization", "Bearer " + token);
            c.setRequestProperty("Notion-Version", "2026-12-01");
            c.setRequestProperty("Content-Type", "application/json");
            c.setDoOutput(true);
            c.setFixedLengthStreamingMode(body.length);
            try (OutputStream stream = c.getOutputStream()) { stream.write(body); }
            return c.getResponseCode();
        } finally { c.disconnect(); }
    }
}
