package dev.anurag.tuck;

import org.json.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;

/** Enough of Notion's API to sync against, following its documented rules. */
final class FakeNotion implements Notion.Transport {
    interface Fault { int code(String method,String path) throws IOException; }

    static final String PARENT="abcdef1234567890abcdef1234567890";
    final Map<String,JSONObject> all=new LinkedHashMap<>();
    final Map<String,List<String>> kids=new HashMap<>();
    final List<String> calls=new ArrayList<>();
    Fault fault=(m,p)->0;
    long now=System.currentTimeMillis()-3600_000;
    int next=1;

    FakeNotion() { kids.put(PARENT,new ArrayList<>()); }

    void later() { now+=300_000; }
    String minute() { return Instant.ofEpochMilli(now-now%60000).toString().replace("Z",".000Z"); }
    int writes() { return (int)calls.stream().filter(c->!c.startsWith("GET") && !c.equals("POST search")).count(); }

    private String id() { return String.format("%08x-0000-4000-8000-%012x",next,next++); }
    private static String key(String id) { return id.replace("-",""); }

    public Notion.Reply call(String method,String path,String token,byte[] body) throws IOException {
        calls.add(method+" "+path.replaceAll("[0-9a-f]{8}-?[0-9a-f]{4}-?[0-9a-f]{4}-?[0-9a-f]{4}-?[0-9a-f]{12}","ID").replaceAll("\\?.*",""));
        int code=fault.code(method,path);
        if (code!=0) return new Notion.Reply(code,"");
        try {
            JSONObject in=body==null?new JSONObject():new JSONObject(new String(body,StandardCharsets.UTF_8));
            String[] p=path.split("[/?]");
            if (p[0].equals("search")) return ok(new JSONObject().put("results",new JSONArray()));
            if (method.equals("POST")) {
                String page=add(key(in.getJSONObject("parent").getString("page_id")),new JSONObject().put("type","child_page")
                    .put("child_page",new JSONObject().put("title",title(in))),-1);
                put(page,in.optJSONArray("children"),-1);
                return ok(new JSONObject().put("object","page").put("id",all.get(page).getString("id")));
            }
            JSONObject o=all.get(key(p[1]));
            boolean list=p.length>2 && p[2].equals("children");
            if (o==null && !key(p[1]).equals(PARENT)) return new Notion.Reply(404,"");
            if (method.equals("GET") && !list) return ok(page(o));
            if (list && method.equals("GET")) {
                int from=0;
                for (String s:p) if (s.contains("start_cursor=")) from=Integer.parseInt(s.replaceAll(".*start_cursor=",""));
                List<String> ids=kids.getOrDefault(key(p[1]),List.of());
                JSONArray out=new JSONArray();
                int to=Math.min(ids.size(),from+100);
                for (String k:ids.subList(from,to)) if (!all.get(k).optBoolean("in_trash"))
                    out.put(new JSONObject(all.get(k).toString()).put("has_children",!kids.getOrDefault(k,List.of()).isEmpty()));
                return ok(new JSONObject().put("results",out).put("has_more",to<ids.size()).put("next_cursor",to<ids.size()?""+to:JSONObject.NULL));
            }
            if (o.optBoolean("in_trash") && !in.has("in_trash")) return new Notion.Reply(400,"");
            if (list) {
                JSONObject spot=in.optJSONObject("position");
                List<String> ids=kids.computeIfAbsent(key(p[1]),x->new ArrayList<>());
                int at=spot==null?-1:spot.getString("type").equals("start")?0
                    :ids.indexOf(key(spot.getJSONObject("after_block").getString("id")))+1;
                if (in.getJSONArray("children").length()>100) return new Notion.Reply(400,"");
                put(key(p[1]),in.getJSONArray("children"),at);
                touch(key(p[1]));
                return ok(new JSONObject());
            }
            if (method.equals("DELETE")) o.put("in_trash",true);
            else if (p[0].equals("pages")) {
                if (in.has("in_trash")) o.put("in_trash",in.getBoolean("in_trash"));
                if (in.has("properties")) o.getJSONObject("child_page").put("title",title(in));
            } else {
                String type=o.getString("type");
                JSONObject change=in.getJSONObject(type);
                for (Iterator<String> i=change.keys();i.hasNext();) { String f=i.next(); o.getJSONObject(type).put(f,change.get(f)); }
            }
            touch(key(p[1]));
            return ok(p[0].equals("pages")?page(o):o);
        } catch (JSONException e) { throw new IOException(e); }
    }

    private static Notion.Reply ok(JSONObject o) { return new Notion.Reply(200,o.toString()); }

    private static String title(JSONObject in) throws JSONException {
        return in.getJSONObject("properties").getJSONArray("title").getJSONObject(0).getJSONObject("text").getString("content");
    }

    private JSONObject page(JSONObject o) throws JSONException {
        String t=o.getJSONObject("child_page").getString("title");
        return new JSONObject().put("object","page").put("id",o.get("id")).put("in_trash",o.optBoolean("in_trash"))
            .put("last_edited_time",o.get("last_edited_time")).put("created_time",o.get("created_time"))
            .put("properties",new JSONObject().put("title",new JSONObject().put("type","title")
                .put("title",new JSONArray().put(new JSONObject().put("plain_text",t)))));
    }

    private String add(String parent,JSONObject b,int at) throws JSONException {
        String id=id(), k=key(id);
        all.put(k,b.put("id",id).put("last_edited_time",minute()).put("created_time",minute()).put("up",parent));
        List<String> list=kids.computeIfAbsent(parent,x->new ArrayList<>());
        list.add(at<0?list.size():at,k);
        return k;
    }

    private void put(String parent,JSONArray blocks,int at) throws JSONException {
        for (int i=0;blocks!=null && i<blocks.length();i++) {
            JSONObject b=new JSONObject(blocks.getJSONObject(i).toString()), in=b.getJSONObject(b.getString("type"));
            JSONArray inner=(JSONArray)in.remove("children");
            put(add(parent,b,at<0?-1:at+i),inner,-1);
        }
    }

    private void touch(String k) throws JSONException {
        for (JSONObject o;(o=all.get(k))!=null;k=o.getString("up")) o.put("last_edited_time",minute());
    }

    // What a person does in Notion

    String write(String title,String... blocks) throws JSONException {
        String page=add(PARENT,new JSONObject().put("type","child_page").put("child_page",new JSONObject().put("title",title)),-1);
        for (String b:blocks) block(page,b);
        return page;
    }

    String block(String page,String typed) throws JSONException {
        String[] t=typed.split(":",2);
        String k=add(page,new JSONObject().put("type",t[0]).put(t[0],new JSONObject().put("rich_text",
            t[1].isEmpty()?new JSONArray():new JSONArray().put(Notion.rich(t[1])))),-1);
        touch(k);
        return k;
    }

    void retype(String page,int at,String text) throws JSONException {
        String k=live(page).get(at);
        JSONObject o=all.get(k);
        o.getJSONObject(o.getString("type")).put("rich_text",new JSONArray().put(Notion.rich(text)));
        touch(k);
    }

    void rename(String page,String t) throws JSONException { all.get(page).getJSONObject("child_page").put("title",t); touch(page); }
    void trash(String page,boolean on) throws JSONException { all.get(page).put("in_trash",on); touch(page); }
    boolean trashed(String page) { return all.get(page).optBoolean("in_trash"); }
    String title(String page) throws JSONException { return all.get(page).getJSONObject("child_page").getString("title"); }

    List<String> live(String page) {
        List<String> out=new ArrayList<>();
        for (String k:kids.getOrDefault(page,List.of())) if (!all.get(k).optBoolean("in_trash")) out.add(k);
        return out;
    }

    String types(String page) throws JSONException {
        List<String> out=new ArrayList<>();
        for (String k:live(page)) out.add(all.get(k).getString("type"));
        return String.join("|",out);
    }

    String text(String page) throws JSONException {
        StringBuilder s=new StringBuilder();
        for (String k:live(page)) {
            JSONObject o=all.get(k), in=o.getJSONObject(o.getString("type"));
            s.append(s.length()==0?"":"|");
            JSONArray r=in.optJSONArray("rich_text");
            for (int i=0;r!=null && i<r.length();i++) s.append(r.getJSONObject(i).getJSONObject("text").getString("content"));
            if (in.optBoolean("checked")) s.append(" [x]");
            if (!live(k).isEmpty()) s.append("(").append(text(k)).append(")");
        }
        return s.toString();
    }
}
