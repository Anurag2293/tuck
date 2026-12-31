package dev.anurag.tuck;

import org.json.*;
import java.io.*;
import java.net.*;
import java.time.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import static dev.anurag.tuck.Notes.*;

/**
 * Keeps notes and the pages under the parent page the same. A note remembers a hash of the page as it was when both
 * sides last agreed (base). Whichever side differs from that has changed; if both do, both versions are kept.
 */
final class Sync {
    static final class Refused extends IOException {
        final int code;
        Refused(int code,String help) { super(help); this.code=code; }
        boolean later() { return code==409 || code==429 || code>=500; }
    }

    private static final class Halt extends ConnectException {}

    static final class Remote {
        String id, title, edited, hash, flat;
        long created;
        boolean trashed, partial, split;
        Doc body, doc;
        final List<Top> tops=new ArrayList<>();
    }

    static final class Top {
        String id, type;
        boolean kids, foreign;
        List<String> same;
    }

    final Notes notes;
    final Notion.Transport wire;
    final BooleanSupplier live;
    long gap=350;
    private String token, parent;

    Sync(Notes notes,Notion.Transport wire,BooleanSupplier live) { this.notes=notes; this.wire=wire; this.live=live; }

    /** Returns false when it should be tried again later. */
    boolean run() {
        synchronized (notes) {
            parent=notes.vault.page();
            if (parent.isEmpty()) return true;
            try { token=notes.vault.token(); }
            catch (Exception e) { notes.trouble("Enter the Notion token again."); return true; }
        }
        try {
            bins();
            boolean done=push();
            pull();
            // After a failed write, wait for the next run: a request whose reply was lost may still land.
            if (notes.queueAll(false) && done) done=push();
            notes.trouble("");
            return done;
        } catch (Refused e) {
            if (!e.later()) notes.trouble(e.getMessage());
            return !e.later();
        } catch (IOException | JSONException e) {
            return false;
        }
    }

    private JSONObject ask(String method,String path,JSONObject body) throws IOException, JSONException {
        if (!live.getAsBoolean()) throw new Halt();
        try { Thread.sleep(gap); } catch (InterruptedException e) { throw new Halt(); }
        Notion.Reply r=wire.call(method,path,token,body==null?null:Notion.bytes(body));
        if (r.code>=200 && r.code<300) return new JSONObject(r.body);
        String need=method.equals("GET")?"Read content":method.equals("POST")?"Insert content":"Update content";
        throw new Refused(r.code,r.code==401?"Notion didn’t accept the token. Enter it again."
            :r.code==403?"Turn on "+need+" for your Notion connection."
            :"Notion can’t open the parent page. Check that the connection has access to it.");
    }

    static String plain(String id) { return id.replace("-",""); }

    static long time(String iso) {
        try { return Instant.parse(iso).toEpochMilli(); } catch (RuntimeException e) { return 0; }
    }

    // Reading a page

    private Remote head(String id) throws IOException, JSONException {
        JSONObject p=ask("GET","pages/"+id,null);
        Remote r=new Remote();
        r.id=plain(p.getString("id"));
        r.edited=p.optString("last_edited_time");
        r.created=time(p.optString("created_time"));
        r.trashed=p.optBoolean("in_trash");
        StringBuilder title=new StringBuilder();
        JSONObject props=p.optJSONObject("properties");
        if (props!=null) for (Iterator<String> i=props.keys();i.hasNext();) {
            JSONArray t=props.getJSONObject(i.next()).optJSONArray("title");
            for (int k=0;t!=null && k<t.length();k++) title.append(t.getJSONObject(k).optString("plain_text"));
        }
        r.title=title.toString().replace('\n',' ').trim();
        return r;
    }

    private Remote fetch(String id) throws IOException, JSONException { return fill(head(id)); }

    private Remote fill(Remote r) throws IOException, JSONException {
        if (r.trashed) return r;
        r.body=new Doc("");
        boolean first=true;
        for (JSONObject b:children(r.id)) {
            Doc piece=new Doc("");
            boolean partial=r.partial;
            r.partial=false;
            read(b,0,piece,r,true);
            Top t=new Top();
            t.foreign=r.partial;
            r.partial|=partial;
            t.id=b.getString("id");
            t.type=b.optString("type");
            t.kids=b.optBoolean("has_children");
            t.same=new ArrayList<>();
            for (JSONObject o:Notion.tops(piece.length()==0?null:piece)) t.same.add(o.toString());
            r.tops.add(t);
            if (!first) r.body.splice(r.body.length(),0,new Doc("\n"));
            r.body.splice(r.body.length(),0,piece);
            first=false;
        }
        if (r.body.length()>Editor.LIMIT) {
            r.body=r.body.slice(0,Editor.LIMIT);
            r.partial=true;
        }
        r.doc=r.body;
        if (!r.title.isEmpty() && !r.title.equals("Untitled") && !r.title.equals(Doc.title(r.body.body()).trim())) {
            r.split=true;
            r.doc=Doc.styled(""+Doc.MARK,0,new Doc.Block(Doc.HEAD1,0,false));
            r.doc.splice(1,0,new Doc(r.title));
            if (!r.tops.isEmpty()) {
                r.doc.splice(r.doc.length(),0,new Doc("\n"));
                r.doc.splice(r.doc.length(),0,r.body);
            }
            if (r.doc.length()>Editor.LIMIT) {
                r.doc=r.doc.slice(0,Editor.LIMIT);
                r.partial=true;
            }
        }
        r.hash=hash(r,r.body);
        Doc flat=r.body.copy();
        for (int i=0;i<flat.length();i++)
            if (flat.marked(i) && ((Doc.Block)flat.extra[i]).type>=Doc.HEAD3) flat.extra[i]=new Doc.Block(Doc.HEAD2,0,false);
        r.flat=hash(r,flat);
        return r;
    }

    private static String hash(Remote r,Doc body) {
        return hash(r.title+"\0"+r.partial+"\0"+body.body()+"\0"+body.marks());
    }

    /** Tuck 0.4.1 and older read smaller headings as the second size. The page has not changed, only what Tuck can hold. */
    private static boolean flattened(Note n,Remote r) { return !r.flat.equals(r.hash) && r.flat.equals(n.base); }

    private boolean lift(Note n,Remote r) {
        Doc doc=n.doc();
        List<Doc.Line> mine=doc.lines();
        int next=0;
        for (Doc.Line l:r.doc.lines()) if (l.type()==Doc.HEAD2 || l.type()>=Doc.HEAD3) {
            String text=r.doc.text.substring(l.start,l.end);
            for (int i=next;i<mine.size();i++) {
                Doc.Line m=mine.get(i);
                if (m.type()!=Doc.HEAD2 || !doc.text.substring(m.start,m.end).equals(text)) continue;
                doc.extra[m.head()]=l.block;
                next=i+1;
                break;
            }
        }
        return notes.lift(n,doc,r.hash);
    }

    static String hash(String s) {
        try {
            byte[] d=java.security.MessageDigest.getInstance("SHA-256").digest(s.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return android.util.Base64.encodeToString(d,android.util.Base64.NO_WRAP);
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    private List<JSONObject> children(String id) throws IOException, JSONException {
        List<JSONObject> list=new ArrayList<>();
        String cursor="";
        do {
            JSONObject o=ask("GET","blocks/"+id+"/children?page_size=100"+(cursor.isEmpty()?"":"&start_cursor="+cursor),null);
            JSONArray a=o.getJSONArray("results");
            for (int i=0;i<a.length();i++) if (!a.getJSONObject(i).optBoolean("in_trash")) list.add(a.getJSONObject(i));
            cursor=o.optBoolean("has_more") && !o.isNull("next_cursor")?o.optString("next_cursor"):"";
        } while (!cursor.isEmpty());
        return list;
    }

    /** Adds a block, and the list items inside it, as lines. Anything Tuck cannot hold makes the page partial. */
    private void read(JSONObject b,int depth,Doc out,Remote r,boolean first) throws IOException, JSONException {
        String name=b.optString("type");
        int type=Arrays.asList(Notion.KINDS).indexOf(name);
        JSONObject in=b.optJSONObject(name);
        boolean kids=b.optBoolean("has_children"), list=type>=Doc.BULLET && type<=Doc.CHECK;
        if (type<0 || depth>Doc.DEEPEST || (depth>0 && !list) || (kids && (!list || depth==Doc.DEEPEST))) r.partial=true;
        if (!first) out.splice(out.length(),0,new Doc("\n"));
        Doc text=words(in==null?null:in.optJSONArray("rich_text"),r);
        if (type<0 && text.length()==0) text=new Doc("["+name.replace('_',' ')+"]");
        if (type>0) {
            Doc.Block block=new Doc.Block(type,list?Math.min(depth,Doc.DEEPEST):0,type==Doc.CHECK && in.optBoolean("checked"));
            boolean lines=type==Doc.QUOTE || type==Doc.PRE;
            for (int i=text.length()-1;i>=0;i--) if (text.text.charAt(i)=='\n') {
                if (lines) text.splice(i+1,0,Doc.styled(""+Doc.MARK,0,block));
                else text.splice(i,1,new Doc(" "));
            }
            text.splice(0,0,Doc.styled(""+Doc.MARK,0,block));
        }
        out.splice(out.length(),0,text);
        if (kids && depth<4 && !name.startsWith("child_")) for (JSONObject c:children(b.getString("id"))) read(c,depth+1,out,r,false);
    }

    private static Doc words(JSONArray rich,Remote r) throws JSONException {
        Doc d=new Doc("");
        for (int i=0;rich!=null && i<rich.length();i++) {
            JSONObject o=rich.getJSONObject(i), a=o.optJSONObject("annotations"), t=o.optJSONObject("text");
            if (!o.optString("type","text").equals("text")) r.partial=true;
            JSONObject link=t==null?null:t.optJSONObject("link");
            String s=(t==null?o.optString("plain_text"):t.optString("content")).replace(""+Doc.MARK,"").replace("\r","");
            int flags=a==null?0:(a.optBoolean("bold")?Doc.BOLD:0)|(a.optBoolean("italic")?Doc.ITALIC:0)
                |(a.optBoolean("strikethrough")?Doc.STRIKE:0)|(a.optBoolean("code")?Doc.CODE:0);
            Doc one=Doc.styled(s,flags,link==null?null:link.optString("url"));
            for (int k=0;k<s.length();k++) if (s.charAt(k)=='\n') { one.flags[k]=0; one.extra[k]=null; }
            d.splice(d.length(),0,one);
        }
        return d;
    }

    // Phone to Notion

    private boolean push() throws IOException {
        for (Note n;(n=notes.next())!=null;) {
            if (!notes.transition(n.id,QUEUED,SENDING,parent)) continue;
            String state;
            try {
                if (n.remote.isEmpty()) create(n); else update(n);
                continue;
            } catch (Refused e) {
                boolean known=!notes.get(n.id).remote.isEmpty();
                if (e.code==401 || e.code==403) notes.trouble(e.getMessage());
                state=e.code==409 || e.code==429 || e.code==529?QUEUED:e.code==401 || e.code==403 || e.code==404?AUTH
                    :e.code==400 || e.code==413?FAILED:known?QUEUED:CHECK;
            } catch (UnknownHostException | ConnectException e) {
                state=QUEUED;
            } catch (IOException | JSONException e) {
                state=notes.get(n.id).remote.isEmpty()?CHECK:QUEUED;
            }
            notes.failed(n,state);
            if (state.equals(QUEUED)) return false;
        }
        return true;
    }

    // A write is a fixed list of requests that stops at the first one without a good reply. Before it starts, the note gets
    // a trail: every block it touches, the number of the request that changes it, and how many requests are confirmed.
    // So an unfinished write leaves one of two pages: what is confirmed, or that and one request more whose reply was
    // lost. Anything else about the page came from Notion.

    private static String mark(Collection<String> block) { return hash(String.join("\n",block)).substring(0,16); }

    private static String heading(String title) {
        String s=title.trim();
        return s.isEmpty()?"Untitled":s.substring(0,Math.min(1900,s.length())).trim();
    }

    private static List<String> made(Top t) throws JSONException {
        return t.same.isEmpty()?List.of(Notion.tops(new Doc("")).get(0).toString()):t.same;
    }

    /** What is on the page, or "" for nothing, until request number turn makes it next. A new block has no id yet. */
    private static JSONArray step(String id,String was,int turn,String next) {
        return new JSONArray().put(plain(id)).put(was).put(turn).put(next);
    }

    private static JSONObject trail(JSONArray title,JSONArray steps) throws JSONException {
        return new JSONObject().put("title",title).put("steps",steps).put("done",0);
    }

    /** Whether the page is what a write of this note left behind when it did not finish. */
    private static boolean unfinished(Note n,Remote r) {
        if (n.trail.isEmpty()) return false;
        try {
            JSONObject trail=new JSONObject(n.trail);
            int done=trail.getInt("done");
            return left(trail,done,r) || left(trail,done+1,r);
        } catch (JSONException e) { return false; }
    }

    /** Whether the page is as it was after this many requests of the write. */
    private static boolean left(JSONObject trail,int done,Remote r) throws JSONException {
        JSONArray steps=trail.getJSONArray("steps");
        if (!r.title.equals(after(trail.getJSONArray("title"),done))) return false;
        Set<String> known=new HashSet<>();
        for (int i=0;i<steps.length();i++) known.add(steps.getJSONArray(i).getString(0));
        int at=0;
        for (int i=0;i<steps.length();i++) {
            String id=steps.getJSONArray(i).getString(0), mark=after(steps.getJSONArray(i),done);
            if (mark.isEmpty()) continue;
            if (at==r.tops.size()) return false;
            Top t=r.tops.get(at++);
            // A block Tuck cannot hold was never written by it, whatever its text says.
            if (t.foreign || !mark.equals(mark(made(t)))) return false;
            if (id.isEmpty()?known.contains(plain(t.id)):!id.equals(plain(t.id))) return false;
        }
        return at==r.tops.size();
    }

    private static String after(JSONArray step,int done) throws JSONException { return step.getString(done<step.getInt(2)?1:3); }

    /** Sends the requests of a write in order, and notes each one that is confirmed. */
    private void send(Note n,JSONObject trail,List<Object[]> todo) throws IOException, JSONException {
        for (int i=0;i<todo.size();i++) {
            Object[] o=todo.get(i);
            ask((String)o[0],(String)o[1],(JSONObject)o[2]);
            notes.trail(n.id,trail.put("done",i+1).toString());
        }
    }

    private void create(Note n) throws IOException, JSONException {
        List<JSONArray> parts=Notion.group(Notion.tops(n.doc()));
        String id=plain(ask("POST","pages",Notion.create(parent,n.title,parts.get(0))).getString("id"));
        JSONArray steps=new JSONArray();
        List<Object[]> todo=new ArrayList<>();
        for (int i=0;i<parts.size();i++) {
            for (int k=0;k<parts.get(i).length();k++) steps.put(step("","",i,mark(List.of(parts.get(i).get(k).toString()))));
            if (i>0) todo.add(new Object[]{"PATCH","blocks/"+id+"/children",new JSONObject().put("children",parts.get(i))});
        }
        JSONObject trail=trail(step("","",0,heading(n.title)),steps);
        notes.link(n.id,id,trail.toString());
        send(n,trail,todo);
        agree(n,id);
    }

    /** Reads the page back so later changes on either side can be told apart. */
    private void agree(Note n,String id) throws IOException, JSONException {
        try { notes.agree(n,fetch(id)); }
        catch (Refused e) {
            if (e.code!=403) throw e;
            notes.agree(n,null);
            notes.trouble(e.getMessage());
        }
    }

    private void update(Note n) throws IOException, JSONException {
        Remote r=fetch(n.remote);
        if (r.trashed) { notes.unlink(n.id); return; }
        if (flattened(n,r)) {
            if (!lift(n,r)) { notes.transition(n.id,SENDING,QUEUED,null); return; }
            n=notes.get(n.id);
        }
        boolean moved=n.base.isEmpty()?!same(n,r):!n.base.equals(r.hash);
        if (n.trail.isEmpty()?moved || r.partial:!unfinished(n,r)) { meet(n,r); return; }
        Doc doc=n.doc(), body=doc;
        String title=n.title.trim();
        if (n.split) {
            int end=doc.lineEnd(0);
            title=doc.slice(0,end).body().trim();
            body=end==doc.length()?null:doc.slice(end+1,doc.length());
        }
        if (title.isEmpty()) title="Untitled";
        List<JSONObject> now=Notion.tops(body==null || body.length()==0?null:body);
        List<Object[]> todo=new ArrayList<>();
        JSONArray name=step("",r.title,0,r.title);
        if (!title.equals(r.title)) {
            todo.add(new Object[]{"PATCH","pages/"+n.remote,Notion.titled(title)});
            name=step("",r.title,1,heading(title));
        }
        JSONObject trail=trail(name,blocks(n.remote,r.tops,now,todo));
        notes.trail(n.id,trail.toString());
        send(n,trail,todo);
        agree(n,n.remote);
    }

    /** Changes only the blocks between the matching start and end of the page, reusing them where it can. */
    private static JSONArray blocks(String page,List<Top> old,List<JSONObject> now,List<Object[]> todo) throws JSONException {
        JSONArray steps=new JSONArray();
        int[] p=plan(old,now);
        int a=p[0], x=p[1], b=p[2], y=p[3];
        for (int i=0;i<a;i++) steps.put(stays(old.get(i)));
        for (int k=p[4];k>0;k--,a++,x++) {
            Top t=old.get(a);
            JSONObject o=now.get(x), in=o.getJSONObject(t.type);
            if (t.same.equals(List.of(o.toString()))) { steps.put(stays(t)); continue; }
            JSONObject patch=new JSONObject().put("rich_text",in.getJSONArray("rich_text"));
            if (in.has("checked")) patch.put("checked",in.getBoolean("checked"));
            todo.add(new Object[]{"PATCH","blocks/"+t.id,new JSONObject().put(t.type,patch)});
            steps.put(step(t.id,mark(made(t)),todo.size(),mark(List.of(o.toString()))));
        }
        JSONObject spot=a==0?new JSONObject().put("type","start")
            :new JSONObject().put("type","after_block").put("after_block",new JSONObject().put("id",old.get(a-1).id));
        List<JSONArray> parts=x<y?Notion.group(now.subList(x,y)):List.of();
        // Every part goes to the same spot, so the last one is sent first.
        int sent=todo.size()+parts.size();
        for (int i=0;i<parts.size();i++) for (int k=0;k<parts.get(i).length();k++)
            steps.put(step("","",sent-i,mark(List.of(parts.get(i).get(k).toString()))));
        for (int i=parts.size()-1;i>=0;i--)
            todo.add(new Object[]{"PATCH","blocks/"+page+"/children",new JSONObject().put("children",parts.get(i)).put("position",spot)});
        for (;a<b;a++) {
            todo.add(new Object[]{"DELETE","blocks/"+old.get(a).id,null});
            steps.put(step(old.get(a).id,mark(made(old.get(a))),todo.size(),""));
        }
        for (;a<old.size();a++) steps.put(stays(old.get(a)));
        return steps;
    }

    private static JSONArray stays(Top t) throws JSONException { return step(t.id,mark(made(t)),0,mark(made(t))); }

    /** old[0] to old[2] becomes now[1] to now[3]. The first [4] of these blocks are reused, and the other old ones deleted. */
    private static int[] plan(List<Top> old,List<JSONObject> now) throws JSONException {
        List<String> want=new ArrayList<>();
        for (JSONObject o:now) want.add(o.toString());
        int a=0, x=0, b=old.size(), y=want.size(), reuse=0;
        while (a<b && fits(old.get(a),want,x,y)) x+=old.get(a++).same.size();
        while (b>a && fits(old.get(b-1),want,y-old.get(b-1).same.size(),y) && y-old.get(b-1).same.size()>=x) y-=old.get(--b).same.size();
        for (;a+reuse<b && x+reuse<y;reuse++) {
            Top t=old.get(a+reuse);
            JSONObject o=now.get(x+reuse);
            if (t.kids || !t.type.equals(o.getString("type")) || o.getJSONObject(t.type).has("children")) break;
        }
        return new int[]{a,x,b,y,reuse};
    }

    private static boolean fits(Top t,List<String> want,int at,int end) {
        return !t.same.isEmpty() && at>=0 && at+t.same.size()<=end && want.subList(at,at+t.same.size()).equals(t.same);
    }

    /** Whether a page holds, block for block, what sending the note would have made. */
    static boolean sends(Note n,Remote page) throws JSONException {
        if (!heading(n.title).equals(page.title)) return false;
        List<String> want=new ArrayList<>(), have=new ArrayList<>();
        for (JSONObject o:Notion.tops(n.doc())) want.add(o.toString());
        for (Top t:page.tops) {
            if (made(t).size()!=1) return false;
            have.addAll(made(t));
        }
        return want.equals(have);
    }

    private static boolean same(Note n,Remote r) {
        return !r.partial && n.body.equals(r.doc.body()) && n.doc().marks().equals(r.doc.marks());
    }

    // Notion to phone

    /** The page differs from what both sides last agreed on. */
    private void meet(Note n,Remote r) {
        if (same(n,r)) notes.agree(n,r);
        else notes.take(n,r,n.rev!=n.sent || n.state.equals(FAILED) || !n.trail.isEmpty());
    }

    private void look(Note n,Remote r) {
        if (flattened(n,r)) {
            if (!lift(n,r)) return;
            n=notes.get(n.id);
        }
        if (r.hash.equals(n.base) || unfinished(n,r)) notes.checked(n.id,r.edited);
        else meet(n,r);
    }

    /** Notion rounds edit times to the minute, so a page read within that minute is read once more later. */
    private static boolean settled(Note n,String edited) {
        return edited.equals(n.seen) && n.checked>time(edited)+90_000;
    }

    private void pull() throws IOException, JSONException {
        Map<String,String> pages=new LinkedHashMap<>(), recent=recent();
        for (JSONObject b:children(parent)) if (b.optString("type").equals("child_page")) {
            String id=plain(b.getString("id")), edited=b.optString("last_edited_time"), other=recent.get(id);
            pages.put(id,other!=null && time(other)>time(edited)?other:edited);
        }
        Set<String> buried=notes.buried();
        for (Map.Entry<String,String> e:pages.entrySet()) {
            String id=e.getKey();
            if (buried.contains(id)) continue;
            Note n=notes.at(id);
            if (n==null) {
                Remote r=fetch(id);
                if (!r.trashed) notes.adopt(r);
                continue;
            }
            if (n.deleted>0) {
                if (n.gone!=1 || n.deleted>System.currentTimeMillis()-120_000) continue;
                notes.revive(n.id);
                n=notes.at(id);
            }
            if (notes.held(n.id) || settled(n,e.getValue())) continue;
            Remote r=fetch(id);
            if (!r.trashed) look(n,r);
        }
        for (Note n:notes.linked()) {
            if (pages.containsKey(n.remote) || notes.held(n.id) || n.seen.equals("missing")) continue;
            try {
                Remote r=head(n.remote);
                if (r.trashed) {
                    if (n.rev!=n.sent) notes.unlink(n.id); else notes.binned(n.id);
                } else if (!settled(n,r.edited)) look(n,fill(r));
            } catch (Refused e) {
                if (e.code!=404) throw e;
                notes.checked(n.id,"missing");
            }
        }
        notes.recheck();
        notes.stamp();
    }

    private Map<String,String> recent() throws IOException, JSONException {
        Map<String,String> map=new HashMap<>();
        try {
            JSONArray a=ask("POST","search",new JSONObject().put("page_size",100)
                .put("filter",new JSONObject().put("property","object").put("value","page"))
                .put("sort",new JSONObject().put("timestamp","last_edited_time").put("direction","descending"))).getJSONArray("results");
            for (int i=0;i<a.length();i++) map.put(plain(a.getJSONObject(i).getString("id")),a.getJSONObject(i).optString("last_edited_time"));
        } catch (Refused e) { if (e.later()) throw e; }
        return map;
    }

    // Trash, both directions

    private void bins() throws IOException, JSONException {
        for (Note n:notes.toBin()) {
            boolean out=n.deleted==0;
            try { bin(n.remote,!out); }
            catch (Refused e) {
                if (e.code!=404 && e.code!=400) throw e;
                if (out) { notes.unlink(n.id); continue; }
            }
            notes.gone(n.id,out?0:1);
        }
        for (String id:notes.toBury()) {
            try { bin(id,true); } catch (Refused e) { if (e.code!=404 && e.code!=400) throw e; }
            notes.bury(id,true);
        }
    }

    private void bin(String id,boolean on) throws IOException, JSONException {
        ask("PATCH","pages/"+id,new JSONObject().put("in_trash",on));
    }
}
