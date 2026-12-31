package dev.anurag.tuck;

import android.app.Activity;
import android.content.*;
import android.database.sqlite.SQLiteDatabase;
import android.os.Bundle;
import android.util.Log;
import org.json.*;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import static dev.anurag.tuck.Doc.*;
import static dev.anurag.tuck.Notes.*;

public class Tests extends Activity {
    int count;
    void check(boolean result) {
        if (!result) throw new AssertionError("Check " + (count+1));
        count++;
    }
    void same(Object got,Object want) {
        if (!Objects.equals(got,want)) throw new AssertionError("Check " + (count+1) + "\n got: " + got + "\nwant: " + want);
        count++;
    }

    public void onCreate(Bundle state) {
        super.onCreate(state);
        new Thread(() -> {
            try {
                migration();
                document();
                notion();
                storage();
                sync();
                storms(300);
                FutureTask<Void> ui=new FutureTask<>(()->{ editor(); return null; });
                runOnUiThread(ui);
                ui.get();
                Log.i("TuckTests",getIntent().getStringExtra("run")+" PASS " + count);
            } catch (Throwable t) { Log.e("TuckTests",getIntent().getStringExtra("run")+" FAIL",t); }
            finish();
        }).start();
    }

    void migration() {
        SQLiteDatabase old=openOrCreateDatabase("notes.db",0,null);
        old.execSQL("CREATE TABLE notes(id TEXT PRIMARY KEY,title TEXT,body TEXT,state TEXT,page TEXT,updated INTEGER)");
        old.execSQL("INSERT INTO notes VALUES('a','2*3*4','2*3*4\n- kept as typed','Sent','p',1000)");
        old.execSQL("INSERT INTO notes VALUES('b','draft','draft','Draft','',2000)");
        old.setVersion(1);
        old.close();
        Notes db=Notes.get(this);
        Note a=db.get("a");
        same(a.body,"2*3*4\n- kept as typed");
        same(a.doc().body(),a.body);
        same(a.created,1000L);
        same(a.state,SENT);
        check(!a.pinned && a.deleted==0 && a.remote.isEmpty() && !a.stale());
        same(db.first(DRAFT).body,"draft");
        db.edit("a","new","new","");
        check(db.get("a").stale());
        check(!db.queueAll(false));
        db.erase(List.of("a","b"));
    }

    Doc sample() {
        Doc d=new Doc("Trip\nboots\ngloves\nsee site now\nx=1\ny=2");
        for (int i=0;i<4;i++) d.flags[i]=(byte)BOLD;
        int site=d.text.indexOf("site");
        for (int i=site;i<site+4;i++) { d.flags[i]=(byte)(BOLD|ITALIC); d.extra[i]="https://a.b/c"; }
        int[] types={HEAD1,Doc.CHECK,Doc.CHECK,0,PRE,PRE};
        List<Line> lines=d.lines();
        for (int i=5;i>=0;i--) if (types[i]!=0)
            d.splice(lines.get(i).start,0,styled(""+MARK,0,new Block(types[i],i==2?1:0,i==1)));
        return d;
    }

    void document() throws Exception {
        same(Doc.title("  Hi\nmore"),"Hi");
        check(Doc.title("x".repeat(79)+"🌊!").endsWith("🌊"));
        Doc d=sample(), back=Doc.from(d.body(),d.marks());
        same(d.body(),"Trip\nboots\ngloves\nsee site now\nx=1\ny=2");
        same(back.text.toString(),d.text.toString());
        check(Arrays.equals(back.flags,d.flags) && Arrays.equals(back.extra,d.extra));
        same(d.plain(),"Trip\n[x] boots\n  [ ] gloves\nsee site now\nx=1\ny=2");
        same(d.markdown(),"# **Trip**\n- [x] boots\n  - [ ] gloves\nsee [***site***](https://a.b/c) now\n```\nx=1\ny=2\n```");
        same(d.preview(),"1 of 2 done");
        Doc heads=new Doc("");
        int[] sizes={HEAD1,HEAD2,HEAD3,HEAD4};
        for (int i=0;i<4;i++) {
            if (i>0) heads.splice(heads.length(),0,new Doc("\n"));
            heads.splice(heads.length(),0,styled(""+MARK,0,new Block(sizes[i],0,false)));
            heads.splice(heads.length(),0,new Doc("h"+(i+1)));
        }
        same(heads.markdown(),"# h1\n## h2\n### h3\n#### h4");
        same(Doc.from(heads.body(),heads.marks()).markdown(),heads.markdown());
        JSONArray sent=Notion.parts(heads).get(0);
        for (int i=0;i<4;i++) same(sent.getJSONObject(i).getString("type"),"heading_"+(i+1));
        same(new Doc("").marks(),"");
        same(Doc.from("ab","{bad").body(),"ab");
        same(Doc.from("ab","{\"b\":[[9,3,0,0]],\"s\":[[0,99,1]]}").body(),"ab");
        same(new Doc("a*b [c]").markdown(),"a\\*b \\[c\\]");
        same(new Doc("one two\n three").words(),3);
    }

    void notion() throws Exception {
        String page="abcdef1234567890abcdef1234567890";
        same(Notion.pageId("https://www.notion.so/Inbox-"+page+"?pvs=4#x"),page);
        same(Notion.pageId("abcdef12-3456-7890-abcd-ef1234567890"),page);
        check(Notion.pageId("oops").isEmpty());
        JSONArray b=Notion.parts(sample()).get(0);
        same(b.length(),4);
        same(b.getJSONObject(0).getString("type"),"heading_1");
        JSONObject todo=b.getJSONObject(1).getJSONObject("to_do");
        check(todo.getBoolean("checked"));
        check(!todo.getJSONArray("children").getJSONObject(0).getJSONObject("to_do").getBoolean("checked"));
        JSONObject link=b.getJSONObject(2).getJSONObject("paragraph").getJSONArray("rich_text").getJSONObject(1);
        same(link.getJSONObject("text").getJSONObject("link").getString("url"),"https://a.b/c");
        check(link.getJSONObject("annotations").getBoolean("italic"));
        same(b.getJSONObject(3).getJSONObject("code").getJSONArray("rich_text").length(),3);
        String body="x".repeat(1899)+"🌊日本語";
        JSONArray text=Notion.parts(new Doc(body)).get(0).getJSONObject(0).getJSONObject("paragraph").getJSONArray("rich_text");
        same(text.length(),2);
        same(text.getJSONObject(0).getJSONObject("text").getString("content")
            +text.getJSONObject(1).getJSONObject("text").getString("content"),body);
        List<JSONArray> many=Notion.parts(new Doc("l\n".repeat(249)+"l"));
        same(many.size(),3);
        same(many.get(0).length()+many.get(1).length()+many.get(2).length(),250);
        Doc deep=new Doc("");
        for (int i=0;i<250;i++) {
            if (i>0) deep.splice(deep.length(),0,new Doc("\n"));
            deep.splice(deep.length(),0,styled(""+MARK,0,new Block(BULLET,i==0?0:1,false)));
            deep.splice(deep.length(),0,new Doc("k"+i));
        }
        int blocks=0;
        for (JSONArray part:Notion.parts(deep)) for (int i=0;i<part.length();i++) {
            JSONArray kids=part.getJSONObject(i).getJSONObject("bulleted_list_item").optJSONArray("children");
            check(kids==null || kids.length()<=100);
            blocks+=1+(kids==null?0:kids.length());
        }
        same(blocks,250);
        same(Notion.parts(new Doc("")).size(),1);
        check(!Notion.linkable("javascript:x") && !Notion.linkable("http://") && Notion.linkable("mailto:a@b.c"));
        JSONObject made=Notion.create(page,"",new JSONArray());
        same(made.getJSONObject("parent").getString("page_id"),page);
        same(made.getJSONObject("properties").getJSONArray("title").getJSONObject(0)
            .getJSONObject("text").getString("content"),"Untitled");
        for (String m:List.of("PATCH","DELETE")) {
            var c=(javax.net.ssl.HttpsURLConnection)new java.net.URL("https://api.notion.com").openConnection();
            c.setRequestMethod(m);
            same(c.getRequestMethod(),m);
        }
    }

    Notes db;
    FakeNotion web;

    boolean go() {
        db.queueAll(false);
        Sync y=new Sync(db,web,()->true);
        y.gap=0;
        web.calls.clear();
        return y.run();
    }

    String note(String body) {
        String id=UUID.randomUUID().toString();
        db.save(id,Doc.title(body),body,"");
        db.tuck(id,db.vault.page());
        return id;
    }

    void edit(String id,String body) { db.edit(id,Doc.title(body),body,db.get(id).marks); }

    Note having(String body) {
        List<Note> l=db.list("",false,false).stream().filter(n->n.body.equals(body)).toList();
        same(l.size(),1);
        return l.get(0);
    }

    void storage() throws Exception {
        db=Notes.get(this);
        db.save("1","one","one","");
        db.save("1","edit","body","");
        db.close();
        same(db.first(DRAFT).body,"body");
        check(db.tuck("1",""));
        db.save("1","late","overwrite","");
        same(db.get("1").title,"edit");
        check(!db.queueAll(true));
        same(db.get("1").state,LOCAL);
        db.save("2","two","two","");
        db.tuck("2","");
        same(db.list("",false,false).size(),2);
        same(db.list("%",false,false).size(),0);
        same(db.list("TWO",false,false).size(),1);
        db.pin(List.of("1"),true);
        same(db.list("",false,true).get(0).id,"1");
        db.trash(List.of("1","2"),true);
        same(db.list("",false,false).size(),0);
        same(db.list("",true,false).size(),2);
        db.trash(List.of("2"),false);
        same(db.get("2").state,LOCAL);
        db.getWritableDatabase().execSQL("UPDATE notes SET deleted=1000 WHERE id='1'");
        db.purge();
        check(db.get("1")==null && db.get("2")!=null);
        db.duplicate("2");
        same(db.list("two",false,false).size(),2);
        db.save("3","a","","");
        db.save("3","","","");
        check(db.first(DRAFT)==null);
        db.erase(db.list("",false,false).stream().map(n->n.id).toList());
        db.configure(FakeNotion.PARENT,"dummy");
        same(db.vault.token(),"dummy");
        check(!getSharedPreferences("connection",0).getAll().toString().contains("dummy"));
    }

    void sync() throws Exception {
        web=new FakeNotion();
        String id=note("Trip\nboots\ncoat");
        check(go());
        String page=db.get(id).remote;
        same(web.title(page),"Trip");
        same(web.text(page),"Trip|boots|coat");
        same(db.get(id).state,SENT);
        web.later();
        go();
        same(web.writes(),0);
        same(db.list("",false,false).size(),1);

        // Phone edits touch only the changed block
        edit(id,"Trip\nboots\nred coat");
        go();
        same(web.calls.stream().filter(c->!c.startsWith("GET") && !c.contains("search")).toList(),List.of("PATCH blocks/ID"));
        same(web.text(page),"Trip|boots|red coat");
        String keep=web.live(page).get(2);
        edit(id,"Trip\nsocks\nhat\nboots\nred coat");
        go();
        same(web.text(page),"Trip|socks|hat|boots|red coat");
        same(web.live(page).get(4),keep);
        edit(id,"Trip\nred coat");
        go();
        same(web.text(page),"Trip|red coat");
        edit(id,"Big trip\nred coat");
        go();
        same(web.title(page),"Big trip");
        same(web.text(page),"Big trip|red coat");

        // Notion edits come back, including one in the same minute as Tuck's own write
        web.later();
        web.retype(page,1,"blue coat");
        web.block(page,"to_do:gloves");
        go();
        same(db.get(id).doc().plain(),"Big trip\nblue coat\n[ ] gloves");
        same(web.writes(),0);
        web.now=System.currentTimeMillis();
        web.retype(page,1,"green coat");
        go();
        web.retype(page,1,"gold coat");
        go();
        same(db.get(id).doc().plain(),"Big trip\ngold coat\n[ ] gloves");
        web.now-=3600_000;

        // A rename in Notion renames the first line on both sides
        web.rename(page,"Huge trip");
        go();
        same(db.get(id).title,"Huge trip");
        go();
        same(web.text(page),"Huge trip|gold coat|gloves");
        same(web.title(page),"Huge trip");

        // Both sides changed: both survive
        web.later();
        web.retype(page,1,"silver coat");
        edit(id,"Huge trip\ncopper coat");
        go();
        same(db.get(id).body,"Huge trip\nsilver coat\ngloves");
        Note twin=having("Huge trip\ncopper coat");
        check(twin.twin && !twin.remote.isEmpty() && !twin.remote.equals(page));
        same(web.text(page),"Huge trip|silver coat|gloves");
        same(web.text(twin.remote),"Huge trip|copper coat");
        same(db.list("",false,false).size(),2);
        go(); go();
        same(web.writes(),0);

        // The same change on both sides is not a conflict
        web.later();
        web.retype(twin.remote,1,"tin coat");
        edit(twin.id,"Huge trip\ntin coat");
        go();
        same(db.list("",false,false).size(),2);

        // A page made in Notion arrives with its title as the first line, and edits go back to the right place
        web.later();
        String made=web.write("Groceries","bulleted_list_item:milk","bulleted_list_item:eggs");
        go();
        Note g=having("Groceries\nmilk\neggs");
        check(g.split && g.doc().lines().get(1).type()==BULLET);
        Doc d=g.doc();
        d.splice(d.length(),0,new Doc(" x6"));
        db.edit(g.id,g.title,d.body(),d.marks());
        go();
        same(web.text(made),"milk|eggs x6");
        same(web.title(made),"Groceries");
        g=db.get(g.id);
        db.edit(g.id,"Shopping","Shopping\nmilk\neggs x6",g.marks);
        go();
        same(web.title(made),"Shopping");
        same(web.text(made),"milk|eggs x6");

        // All heading sizes arrive, and an edit beside them leaves them alone
        web.later();
        String sized=web.write("Sizes","heading_1:one","heading_2:two","heading_3:three","heading_4:four","paragraph:end");
        go();
        Note h=having("Sizes\none\ntwo\nthree\nfour\nend");
        same(h.doc().markdown(),"# Sizes\n# one\n## two\n### three\n#### four\nend");
        edit(h.id,"Sizes\none\ntwo\nthree\nfour\nend!");
        go();
        same(web.writes(),1);
        same(web.types(sized),"heading_1|heading_2|heading_3|heading_4|paragraph");
        Doc small=db.get(h.id).doc();
        small.extra[small.lines().get(2).head()]=new Block(HEAD4,0,false);
        db.edit(h.id,h.title,small.body(),small.marks());
        go();
        same(web.types(sized),"heading_1|heading_4|heading_3|heading_4|paragraph");
        same(web.text(sized),"one|two|three|four|end!");

        // A note synced before small headings were kept gets them back, edited or not, without a conflict
        for (boolean edited:new boolean[]{false,true}) {
            web.later();
            String name=edited?"Old edited":"Old";
            String page3=web.write(name,"heading_2:same","heading_3:same","heading_4:tiny","paragraph:end");
            go();
            Note o=having(name+"\nsame\nsame\ntiny\nend");
            String real=o.doc().markdown();
            Doc flat=o.doc();
            for (Line l:flat.lines()) if (heading(l.type()) && l.type()!=HEAD1) flat.extra[l.head()]=new Block(HEAD2,0,false);
            Doc part=flat.slice(flat.lineEnd(0)+1,flat.length());
            db.getWritableDatabase().execSQL("UPDATE notes SET marks=?,base=?,checked=? WHERE id=?",new Object[]{flat.marks(),
                Sync.hash(name+"\0false\0"+part.body()+"\0"+part.marks()),System.currentTimeMillis()+600_000,o.id});
            db.onUpgrade(db.getWritableDatabase(),3,4);
            same(db.get(o.id).seen,"");
            int notes=db.list("",false,false).size();
            if (edited) edit(o.id,o.body+"!");
            go();
            same(db.get(o.id).doc().markdown(),real+(edited?"!":""));
            same(web.writes(),edited?1:0);
            same(web.types(page3),"heading_2|heading_3|heading_4|paragraph");
            same(web.text(page3),"same|same|tiny|end"+(edited?"!":""));
            same(db.list("",false,false).size(),notes);
            go();
            same(web.writes(),0);
        }

        // Nested lists survive the round trip
        Doc tree=new Doc("");
        for (int i=0;i<4;i++) {
            if (i>0) tree.splice(tree.length(),0,new Doc("\n"));
            tree.splice(tree.length(),0,styled(""+MARK,0,new Block(Doc.CHECK,i%3,i==1)));
            tree.splice(tree.length(),0,styled("i"+i,i==2?BOLD:0,null));
        }
        String nest=UUID.randomUUID().toString();
        db.save(nest,"i0",tree.body(),tree.marks());
        db.tuck(nest,FakeNotion.PARENT);
        go();
        same(web.text(db.get(nest).remote),"i0(i1 [x](i2))|i3");
        web.later();
        web.block(db.get(nest).remote,"paragraph:end");
        go();
        same(db.get(nest).doc().plain(),"[ ] i0\n  [x] i1\n    [ ] i2\n[ ] i3\nend");
        check(db.get(nest).marks.contains("[4,6,1]")||db.get(nest).doc().markdown().contains("**i2**"));

        // Content Tuck cannot hold makes a note view only
        web.later();
        String pic=web.write("Photos","paragraph:look","image:");
        go();
        Note v=having("Photos\nlook\n[image]");
        check(v.partial);
        edit(v.id,"ruined");
        same(db.get(v.id).body,"Photos\nlook\n[image]");
        check(!db.queueAll(true));

        // Deleting, on either side, and bringing back
        db.trash(List.of(v.id),true);
        go();
        check(web.trashed(pic));
        go();
        same(db.list("photos",false,false).size(),0);
        db.trash(List.of(v.id),false);
        go();
        check(!web.trashed(pic));
        web.trash(pic,true);
        go();
        same(db.list("photos",true,false).size(),1);
        db.getWritableDatabase().execSQL("UPDATE notes SET deleted=deleted-200000 WHERE id=?",new Object[]{v.id});
        web.trash(pic,false);
        go();
        same(db.list("photos",false,false).size(),1);
        db.trash(List.of(v.id),true);
        db.erase(List.of(v.id));
        go();
        check(web.trashed(pic));
        web.trash(pic,false);
        go();
        same(db.list("photos",false,false).size()+db.list("photos",true,false).size(),0);

        // An edit on the phone beats a deletion in Notion
        web.later();
        web.trash(made,true);
        edit(g.id,"Shopping\nmilk\neggs\nrice");
        go(); go();
        check(!db.get(g.id).remote.equals(made) && db.get(g.id).deleted==0);
        same(web.text(db.get(g.id).remote),"Shopping|milk|eggs|rice");

        // An open note is left alone until it is closed
        web.later();
        web.retype(page,1,"open coat");
        db.hold(id);
        go();
        same(db.get(id).body,"Huge trip\nsilver coat\ngloves");
        db.hold(null);
        go();
        same(db.get(id).body,"Huge trip\nopen coat\ngloves");

        // Typing while the page is being read is never overwritten
        web.later();
        web.retype(page,1,"late coat");
        web.fault=(m,p)->{ if (m.equals("GET") && p.contains(page+"/children")) edit(id,"Huge trip\ntyped"); return 0; };
        go();
        web.fault=(m,p)->0;
        having("Huge trip\ntyped");
        go(); go();
        having("Huge trip\ntyped");
        having("Huge trip\nlate coat\ngloves");

        // Failures
        int before=db.list("",false,false).size();
        String lost=note("Lost reply");
        web.fault=(m,p)->{ if (m.equals("POST") && p.equals("pages")) throw new IOException(); return 0; };
        go();
        same(db.get(lost).state,Notes.CHECK);
        web.fault=(m,p)->0;
        go();
        same(db.get(lost).state,Notes.CHECK);
        db.getWritableDatabase().execSQL("UPDATE notes SET checked=0 WHERE id=?",new Object[]{lost});
        go();
        same(db.get(lost).state,SENT);
        String landed=note("Landed anyway");
        web.fault=(m,p)->{
            if (m.equals("POST") && p.equals("pages")) {
                try { web.write("Landed anyway","paragraph:Landed anyway"); } catch (JSONException e) { throw new IOException(e); }
                throw new IOException();
            }
            return 0;
        };
        go();
        web.fault=(m,p)->0;
        go();
        same(db.get(landed).state,SENT);
        same(db.list("",false,false).size(),before+2);

        web.fault=(m,p)->429;
        String busy=note("Busy");
        check(!go());
        same(db.get(busy).state,QUEUED);
        web.fault=(m,p)->m.equals("GET")?403:0;
        check(go());
        check(db.trouble().contains("Read content"));
        same(db.get(busy).state,SENT);
        web.fault=(m,p)->0;
        go();
        same(db.trouble(),"");
        check(!db.get(busy).base.isEmpty());
        same(db.list("Busy",false,false).size(),1);

        // A write that stops halfway finishes next time without a false conflict
        String halfPage=db.get(busy).remote;
        edit(busy,"Busy\na\nb");
        web.fault=(m,p)->m.equals("PATCH") && p.contains("children")?502:0;
        check(!go());
        edit(busy,"Busier\na\nb");
        web.later();
        web.fault=(m,p)->m.equals("PATCH") && p.contains("children")?502:0;
        check(!go());
        web.fault=(m,p)->0;
        check(go());
        same(web.text(halfPage),"Busier|a|b");
        same(db.list("Bus",false,false).size(),1);

        // The same when Notion refuses the rest for good: the phone's text stays
        edit(busy,"Busiest\na\nb\nc");
        web.later();
        web.fault=(m,p)->m.equals("PATCH") && p.contains("children")?400:0;
        go();
        web.fault=(m,p)->0;
        same(db.get(busy).body,"Busiest\na\nb\nc");
        edit(busy,"Busiest\na\nb\nc!");
        go();
        same(web.text(halfPage),"Busiest|a|b|c!");
        same(db.list("Bus",false,false).size(),1);

        // A refused edit is kept when the page changes in Notion
        edit(busy,"Busiest\na\nb\nphone");
        web.fault=(m,p)->m.equals("PATCH")?400:0;
        go();
        same(db.get(busy).state,FAILED);
        web.fault=(m,p)->0;
        web.later();
        web.retype(halfPage,3,"notion");
        go();
        same(db.get(busy).body,"Busiest\na\nb\nnotion");
        having("Busiest\na\nb\nphone");

        // The same when the refused edit is sent again by hand
        String again=note("Again\nold");
        go();
        edit(again,"Again\nphone");
        web.fault=(m,p)->m.equals("PATCH")?400:0;
        go();
        web.fault=(m,p)->0;
        web.later();
        web.retype(db.get(again).remote,1,"notion");
        check(db.queue(again,FakeNotion.PARENT,false));
        go();
        same(db.get(again).body,"Again\nnotion");
        having("Again\nphone");

        // An edit made in Notion after a write stopped halfway is kept too, whether or not the write is tried again
        for (int code:new int[]{400,502}) {
            String name="Part "+code;
            String part=note(name+"\nold");
            go();
            edit(part,name+"!\nold\nphone");
            web.later();
            web.fault=(m,p)->m.equals("PATCH") && p.contains("children")?code:0;
            go();
            web.fault=(m,p)->0;
            same(web.title(db.get(part).remote),name+"!");
            same(db.get(part).body,name+"!\nold\nphone");
            web.later();
            web.retype(db.get(part).remote,1,"notion");
            go();
            having(name+"!\nnotion");
            having(name+"!\nold\nphone");
            same(db.list(name,false,false).size(),2);
        }

        // A long page that is over the limit halfway through a write is finished, not taken for a change in Notion
        String wide="Wide"+("\n"+"w".repeat(1800)).repeat(20);
        String wideId=note(wide);
        go();
        Doc ticks=db.get(wideId).doc();
        for (int i=20;i>0;i--) ticks.splice(ticks.lines().get(i).start,0,styled(""+MARK,0,new Block(Doc.CHECK,0,false)));
        db.edit(wideId,"Wide",ticks.body(),ticks.marks());
        web.later();
        web.fault=(m,p)->m.equals("DELETE")?429:0;
        check(!go());
        web.fault=(m,p)->0;
        check(go());
        check(!db.get(wideId).partial);
        same(db.get(wideId).doc().marks(),ticks.marks());
        same(web.live(db.get(wideId).remote).size(),21);
        same(db.list("Wide",false,false).size(),1);

        // Text added in Notion to that same page before the write is tried again is kept
        String broad=wide.replace("Wide","Broad");
        String broadId=note(broad);
        go();
        ticks=db.get(broadId).doc();
        for (int i=20;i>0;i--) ticks.splice(ticks.lines().get(i).start,0,styled(""+MARK,0,new Block(Doc.CHECK,0,false)));
        db.edit(broadId,"Broad",ticks.body(),ticks.marks());
        web.later();
        web.fault=(m,p)->m.equals("DELETE")?429:0;
        check(!go());
        web.later();
        web.block(db.get(broadId).remote,"paragraph:added in Notion");
        web.fault=(m,p)->0;
        go();
        check(web.text(db.get(broadId).remote).endsWith("|added in Notion"));
        same(having(broad).marks,ticks.marks());

        // A write that lands after its reply was lost is still Tuck's own
        String late=note("Tardy\nMilk");
        go();
        Doc milk=db.get(late).doc();
        milk.splice(milk.lines().get(1).start,0,styled(""+MARK,0,new Block(Doc.CHECK,0,false)));
        db.edit(late,"Tardy",milk.body(),milk.marks());
        FakeNotion slow=web;
        List<Object[]> waiting=new ArrayList<>();
        Sync lossy=new Sync(db,(m,p,t,b)->{
            if (!m.equals("PATCH")) return slow.call(m,p,t,b);
            waiting.add(new Object[]{m,p,t,b});
            throw new IOException();
        },()->true);
        lossy.gap=0;
        db.queueAll(false);
        check(!lossy.run());
        web.later();
        Object[] w=waiting.get(0);
        web.call((String)w[0],(String)w[1],(String)w[2],(byte[])w[3]);
        check(go());
        same(web.types(db.get(late).remote),"paragraph|to_do");
        same(db.list("Tardy",false,false).size(),1);

        // Moving or deleting a block in Notion while a write waits is an edit too
        for (boolean move:new boolean[]{true,false}) {
            String name=move?"Packed":"Unpacked";
            String pack=note(name+"\nmilk\neggs");
            go();
            String packed=db.get(pack).remote;
            edit(pack,name+"\noat milk\neggs");
            web.fault=(m,p)->m.equals("PATCH")?429:0;
            check(!go());
            web.fault=(m,p)->0;
            web.later();
            String egg=web.live(packed).get(2);
            if (move) { web.kids.get(packed).remove(egg); web.kids.get(packed).add(1,egg); }
            else web.call("DELETE","blocks/"+egg,"",null);
            web.retype(packed,0,name);
            go();
            same(web.text(packed),name+(move?"|eggs|milk":"|milk"));
            having(name+"\noat milk\neggs");
        }

        // So is turning it into something Tuck cannot hold, with the same words
        String plainNote=note("Turned\nmilk\neggs");
        go();
        String turned=db.get(plainNote).remote;
        edit(plainNote,"Turned\noat milk\neggs");
        web.fault=(m,p)->m.equals("PATCH")?429:0;
        check(!go());
        web.fault=(m,p)->0;
        web.later();
        JSONObject box=web.all.get(web.live(turned).get(1));
        box.put("type","callout").put("callout",box.remove("paragraph"));
        web.retype(turned,0,"Turned");
        go();
        same(web.types(turned),"paragraph|callout|paragraph");
        having("Turned\noat milk\neggs");

        // And moving a block that the unfinished write added
        String queue=note("Queue\nmilk");
        go();
        String queued=db.get(queue).remote;
        Doc boxes=new Doc("Queue\nmilk\neggs");
        for (int at:new int[]{11,6}) boxes.splice(at,0,styled(""+MARK,0,new Block(Doc.CHECK,0,false)));
        db.edit(queue,"Queue",boxes.body(),boxes.marks());
        web.fault=(m,p)->m.equals("DELETE")?429:0;
        check(!go());
        web.fault=(m,p)->0;
        same(web.text(queued),"Queue|milk|eggs|milk");
        web.later();
        String eggs=web.live(queued).get(2);
        web.kids.get(queued).remove(eggs);
        web.kids.get(queued).add(1,eggs);
        web.retype(queued,0,"Queue");
        go();
        same(web.text(queued),"Queue|eggs|milk|milk");
        having("Queue\nmilk\neggs");

        // Deleting one of two blocks that arrived together is an edit too, and so is deleting one that arrived alone
        for (String[] add:new String[][]{{"Pair","milk","eggs"},{"Alone","milk"}}) {
            String few=note(add[0]+"\nmilk");
            go();
            String at=db.get(few).remote;
            Doc boxed=new Doc(add[0]);
            for (int i=1;i<add.length;i++) {
                boxed.splice(boxed.length(),0,new Doc("\n"));
                boxed.splice(boxed.length(),0,styled(""+MARK,0,new Block(Doc.CHECK,0,false)));
                boxed.splice(boxed.length(),0,new Doc(add[i]));
            }
            db.edit(few,add[0],boxed.body(),boxed.marks());
            web.fault=(m,p)->m.equals("DELETE")?429:0;
            check(!go());
            web.fault=(m,p)->0;
            web.later();
            web.call("DELETE","blocks/"+web.live(at).get(add.length-1),"",null);
            String kept=web.text(at);
            go(); go();
            same(web.text(at),kept);
            check(db.list("",false,false).stream().anyMatch(n->n.body.equals(boxed.body()) && !n.remote.equals(at)));
        }

        // A title cleared in Notion before a new page was read back stays cleared
        String cleared=note("Cleared\nmilk");
        boolean[] posted={false};
        web.fault=(m,p)->{ if (m.equals("POST") && p.equals("pages")) posted[0]=true; return posted[0] && m.equals("GET")?429:0; };
        check(!go());
        web.fault=(m,p)->0;
        String blank=db.get(cleared).remote;
        check(!blank.isEmpty());
        web.later();
        web.rename(blank,"");
        go();
        same(web.title(blank),"");

        // A long note stays readable while its write is unfinished: Android reads at most 2 MB of a row
        String[] rows=new String[27000];
        for (int i=0;i<rows.length;i++) rows[i]="paragraph:"+i%10;
        String column=web.write("Column",rows);
        go();
        Note tall=db.at(column);
        check(tall.doc().lines().size()>=rows.length);
        edit(tall.id,tall.body+"!");
        web.fault=(m,p)->m.equals("PATCH")?429:0;
        check(!go());
        web.fault=(m,p)->0;
        check(db.get(tall.id).trail.length()<200);
        check(db.list("",false,false).stream().anyMatch(n->n.id.equals(tall.id)));
        go();
        check(web.text(column).endsWith("!"));
        db.erase(List.of(tall.id));
        web.call("DELETE","blocks/"+column,"",null);

        // A write left unfinished by 0.6.0, which kept no trail, leaves both versions
        String older=note("Older\nrice");
        go();
        edit(older,"Older\nbrown rice");
        web.fault=(m,p)->m.equals("PATCH")?429:0;
        check(!go());
        web.fault=(m,p)->0;
        db.getWritableDatabase().execSQL("UPDATE notes SET trail='',mine=1 WHERE id=?",new Object[]{older});
        web.later();
        web.block(db.get(older).remote,"callout:receipts");
        go();
        same(web.text(db.get(older).remote),"Older|rice|receipts");
        having("Older\nbrown rice");

        // Two writes colliding in Notion is not a problem with the connection
        String clash=note("Clash");
        web.fault=(m,p)->m.equals("POST") && p.equals("pages")?409:0;
        check(!go());
        same(db.get(clash).state,QUEUED);
        same(db.trouble(),"");
        web.fault=(m,p)->0;
        check(go());
        same(db.get(clash).state,SENT);

        // A write Notion turned away is not a write: an edit made there in the meantime is kept
        String calm=note("Calm\nold");
        go();
        String calmPage=db.get(calm).remote;
        edit(calm,"Calm\nphone");
        web.fault=(m,p)->m.equals("PATCH")?429:0;
        check(!go());
        web.fault=(m,p)->0;
        web.later();
        web.retype(calmPage,1,"notion");
        go();
        same(db.get(calm).body,"Calm\nnotion");
        same(web.text(calmPage),"Calm|notion");
        having("Calm\nphone");

        // A page with the same words but other formatting is not the note that went missing
        String twinPage=web.write("Alike","to_do:Alike");
        String alike=note("Alike");
        web.fault=(m,p)->{ if (m.equals("POST") && p.equals("pages")) throw new IOException(); return 0; };
        go();
        web.fault=(m,p)->0;
        go();
        same(db.get(alike).state,Notes.CHECK);
        same(db.list("Alike",false,false).size(),2);
        db.getWritableDatabase().execSQL("UPDATE notes SET checked=0 WHERE id=?",new Object[]{alike});
        go();
        check(db.get(alike).state.equals(SENT) && !db.get(alike).remote.equals(twinPage));

        // Nor is a page whose title only looks like the heading of the note
        String listed=web.write("Shopping list","paragraph:Milk");
        Doc headed=new Doc("Shopping list\nMilk");
        headed.splice(0,0,styled(""+MARK,0,new Block(HEAD1,0,false)));
        String heading=UUID.randomUUID().toString();
        db.save(heading,"Shopping list",headed.body(),headed.marks());
        db.tuck(heading,FakeNotion.PARENT);
        web.fault=(m,p)->{ if (m.equals("POST") && p.equals("pages")) throw new IOException(); return 0; };
        go();
        web.fault=(m,p)->0;
        go();
        same(db.get(heading).state,Notes.CHECK);
        same(db.at(listed).body,"Shopping list\nMilk");

        // Nor is a page with two code blocks a note with one
        String coded=web.write("one","code:one","code:two");
        Doc code=new Doc("one\ntwo");
        for (int at:new int[]{4,0}) code.splice(at,0,styled(""+MARK,0,new Block(PRE,0,false)));
        String snippet=UUID.randomUUID().toString();
        db.save(snippet,"one",code.body(),code.marks());
        db.tuck(snippet,FakeNotion.PARENT);
        web.fault=(m,p)->{ if (m.equals("POST") && p.equals("pages")) throw new IOException(); return 0; };
        go();
        web.fault=(m,p)->0;
        go();
        same(db.get(snippet).state,Notes.CHECK);
        same(db.at(coded).body,"one\ntwo");

        // Nor is a page with a two-line quote a note with two quotes
        String quoted=web.write("Said","quote:Said\nTwice");
        Doc quotes=new Doc("Said\nTwice");
        for (int at:new int[]{5,0}) quotes.splice(at,0,styled(""+MARK,0,new Block(QUOTE,0,false)));
        String said=UUID.randomUUID().toString();
        db.save(said,"Said",quotes.body(),quotes.marks());
        db.tuck(said,FakeNotion.PARENT);
        web.fault=(m,p)->{ if (m.equals("POST") && p.equals("pages")) throw new IOException(); return 0; };
        go();
        web.fault=(m,p)->0;
        go();
        same(db.get(said).state,Notes.CHECK);
        same(db.at(quoted).body,"Said\nTwice");

        // Nor is an untitled page
        String bare=web.write("","paragraph:Bare");
        String bareNote=note("Bare");
        web.fault=(m,p)->{ if (m.equals("POST") && p.equals("pages")) throw new IOException(); return 0; };
        go();
        web.fault=(m,p)->0;
        go();
        same(db.get(bareNote).state,Notes.CHECK);
        same(db.at(bare).body,"Bare");
        String unnamed=web.write("","paragraph:Untitled");
        String literal=note("Untitled");
        web.fault=(m,p)->{ if (m.equals("POST") && p.equals("pages")) throw new IOException(); return 0; };
        go();
        web.fault=(m,p)->0;
        go();
        same(db.get(literal).state,Notes.CHECK);
        same(db.at(unnamed).body,"Untitled");

        // A note that did arrive is still recognized, blank lines, code and lists included
        Doc rich=new Doc("Arrived\n\none\ntwo\nitem\ninner\n\nend");
        int[][] styles={{5,BULLET,1},{4,BULLET,0},{3,PRE,0},{2,PRE,0}};
        for (int[] s:styles) rich.splice(rich.lines().get(s[0]).start,0,styled(""+MARK,0,new Block(s[1],s[2],false)));
        String arrived=UUID.randomUUID().toString();
        db.save(arrived,"Arrived",rich.body(),rich.marks());
        db.tuck(arrived,FakeNotion.PARENT);
        FakeNotion real=web;
        Sync cut=new Sync(db,(m,p,t,b)->{
            Notion.Reply r=real.call(m,p,t,b);
            if (m.equals("POST") && p.equals("pages")) throw new IOException();
            return r;
        },()->true);
        cut.gap=0;
        cut.run();
        same(db.get(arrived).state,SENT);
        same(db.list("Arrived",false,false).size(),1);
        go();
        same(db.list("Arrived",false,false).size(),1);

        // Renaming a page keeps all of a first line that was too long for the title
        String line="Long "+"x".repeat(90)+" https://example.com/end";
        String wordy=note(line+"\nrest");
        go();
        web.later();
        web.rename(db.get(wordy).remote,"Short");
        go(); go();
        same(db.get(wordy).body,"Short\n"+line+"\nrest");
        same(web.title(db.get(wordy).remote),"Short");
        same(web.text(db.get(wordy).remote),line+"|rest");

        // A note close to the limit stays whole and editable
        String full="Full\n"+"y".repeat(Editor.LIMIT-10);
        String vast=note(full);
        go();
        check(!db.get(vast).partial);
        edit(vast,full+"z");
        go(); go();
        same(having(full+"z").id,vast);
        same(web.text(db.get(vast).remote),(full+"z").replace('\n','|'));
        same(db.list("yyyy",false,false).size(),1);

        // Long notes and long lists
        String big=note("l\n".repeat(249)+"l");
        for (int i=0;i<110;i++) web.write("n"+i,"paragraph:n"+i);
        go();
        same(web.live(db.get(big).remote).size(),250);
        same(db.list("n1",false,false).size(),21);
        go();
        same(web.writes(),0);

        // Losing access to the parent never deletes notes
        int all=db.list("",false,false).size();
        web.fault=(m,p)->404;
        check(go());
        same(db.list("",false,false).size(),all);
        check(!db.trouble().isEmpty());
        db.configure("","");
        check(go());
        same(web.calls.size(),0);
        same(db.trouble(),"");
        db.erase(db.list("",false,false).stream().map(n->n.id).toList());
    }

    private Doc lines(Random z,String title,List<String> words) {
        int[] kinds={0,0,0,Doc.CHECK,HEAD2,QUOTE};
        Doc d=new Doc(title);
        for (String w:words) {
            int kind=kinds[z.nextInt(kinds.length)];
            d.splice(d.length(),0,new Doc("\n"));
            if (kind!=0) d.splice(d.length(),0,styled(""+MARK,0,new Block(kind,0,false)));
            d.splice(d.length(),0,new Doc(w));
        }
        return d;
    }

    /** Stops writes at random points, edits the page in Notion or not, and tries again. Nothing may be lost or doubled. */
    void storms(int runs) throws Exception {
        db.configure(FakeNotion.PARENT,"dummy");
        String[] some={"milk","eggs","rice","","tea"};
        for (int seed=0;seed<runs;seed++) {
            Random z=new Random(seed);
            db.erase(db.list("",false,false).stream().map(n->n.id).collect(java.util.stream.Collectors.toList()));
            web=new FakeNotion();
            web.next=1000*(seed+100);
            List<String> words=new ArrayList<>();
            for (int i=z.nextInt(6);i>=0;i--) words.add(some[z.nextInt(some.length)]);
            Doc before=lines(z,"Storm",words);
            String id=UUID.randomUUID().toString();
            db.save(id,"Storm",before.body(),before.marks());
            db.tuck(id,FakeNotion.PARENT);
            check(go());
            String page=db.get(id).remote;
            for (int i=z.nextInt(3);i>=0;i--) {
                if (z.nextBoolean() && words.size()>1) words.remove(z.nextInt(words.size()));
                else words.add(z.nextInt(words.size()+1),z.nextBoolean()?"new"+i:some[z.nextInt(some.length)]);
            }
            Doc after=lines(z,z.nextInt(4)==0?"Storm two":"Storm",words);
            db.edit(id,Doc.title(after.body()),after.body(),after.marks());
            // The write numbered stop is refused, lost on the way there or lost on the way back
            int stop=z.nextInt(6), how=z.nextInt(4);
            int[] writes={0};
            FakeNotion there=web;
            String[] sure={whole(web,page),""};
            db.queueAll(false);
            Sync cut=new Sync(db,(m,p,t,b)->{
                if (m.equals("GET") || p.equals("search")) return there.call(m,p,t,b);
                int k=writes[0]++;
                if (k<stop) {
                    Notion.Reply r=there.call(m,p,t,b);
                    sure[0]=whole(there,page);
                    return r;
                }
                if (k==stop) sure[1]=m+" "+Sync.plain(p);
                if (k>stop) return new Notion.Reply(429,"");
                if (how==0) return new Notion.Reply(429,"");
                if (how==1) return new Notion.Reply(400,"");
                if (how==2) there.call(m,p,t,b);
                throw new IOException();
            },()->true);
            cut.gap=0;
            cut.run();
            web.later();
            boolean done=db.get(id).state.equals(SENT);
            int change=z.nextInt(6);
            String[] names={"Renamed","","Storm"};
            List<String> live=web.live(page), all=web.kids.get(page);
            String pick=live.get(z.nextInt(live.size())), was=web.types(page)+web.text(page);
            if (change==1) { String k=web.block(page,"paragraph:from Notion"); all.remove(k); all.add(z.nextInt(all.size()+1),k); }
            if (change==2) web.call("DELETE","blocks/"+pick,"",null);
            if (change==3) { all.remove(pick); all.add(z.nextInt(all.size()+1),pick); web.retype(page,web.live(page).indexOf(pick),web.text(page).isEmpty()?"":one(pick)); }
            if (change==4) web.retype(page,live.indexOf(pick),"from Notion");
            if (change==5) web.rename(page,names[z.nextInt(3)]);
            String then=web.types(page)+web.text(page), title=web.title(page);
            if (z.nextBoolean()) db.queue(id,FakeNotion.PARENT,false);
            go(); go();
            String at="storm "+seed+" stop="+stop+" how="+how+" change="+change+" done="+done+" sure="+sure[0]+" next="+sure[1]+"\nbefore "+before.markdown()+"\nafter "+after.markdown()
                +"\nwas "+was+"\nthen "+then+"\nnow "+web.types(page)+web.text(page);
            List<Note> notes=db.list("",false,false);
            boolean kept=notes.stream().anyMatch(n->n.body.equals(after.body()) && n.doc().marks().equals(after.marks()));
            // Once the write had arrived whole, a later edit in Notion simply replaces it on the phone
            if (!done && !kept) throw new AssertionError("phone text lost: "+at);
            // An edit that puts the page back to what was confirmed, or does what the next request would, looks like the write
            boolean alike=(title+"|"+then).equals(sure[0]) || change==2 && sure[1].equals("DELETE blocks/"+pick);
            if (change>0 && change<5 && !then.equals(was) && !alike && !then.equals(web.types(page)+web.text(page)))
                throw new AssertionError("Notion edit lost: "+at);
            if (change==5 && !alike && !web.title(page).equals(title)) throw new AssertionError("Notion title lost: "+at);
            if (change==0 && notes.size()!=1) throw new AssertionError("doubled: "+at);
        }
        count++;
        db.configure("","");
        db.erase(db.list("",false,false).stream().map(n->n.id).collect(java.util.stream.Collectors.toList()));
    }

    private static String whole(FakeNotion web,String page) {
        try { return web.title(page)+"|"+web.types(page)+web.text(page); } catch (JSONException e) { throw new AssertionError(e); }
    }

    private String one(String block) throws JSONException {
        JSONObject o=web.all.get(block);
        JSONArray r=o.getJSONObject(o.getString("type")).getJSONArray("rich_text");
        return r.length()==0?"":r.getJSONObject(0).getJSONObject("text").getString("content");
    }

    Editor e;
    int full;

    void type(String s) { for (char c:s.toCharArray()) e.getText().replace(e.from(),e.to(),""+c); }
    void back() { int p=e.to(); if (p>0) e.getText().delete(p-1,p); }

    void fresh(String s) {
        e.load(new Doc(s),s.length());
    }

    void editor() {
        e=new Editor(this,new Skin(this),new Editor.Host() {
            public void edited() {}
            public void moved() {}
            public void full() { full++; }
            public void open(String url) {}
        });
        type("- milk\neggs");
        same(e.doc.plain(),"- milk\n- eggs");
        type("\n\nend");
        same(e.doc.plain(),"- milk\n- eggs\nend");
        same(e.getText().toString(),e.doc.text.toString());

        fresh("");
        type("1. a\nb");
        e.indent(1);
        type("\nc\n\nd");
        same(e.doc.plain(),"1. a\n  1. b\n  2. c\n2. d");
        back(); back();
        same(e.doc.plain(),"1. a\n  1. b\n  2. c\n");
        back();
        same(e.doc.plain(),"1. a\n  1. b\n  2. c");

        fresh("");
        type("[] pack");
        same(e.doc.lines().get(0).type(),Doc.CHECK);
        e.setSelection(0);
        same(e.from(),1);
        e.setSelection(1,3);
        e.inline(BOLD);
        same(e.doc.markdown(),"- [ ] **pa**ck");
        e.inline(BOLD);
        same(e.doc.markdown(),"- [ ] pack");
        e.block(Doc.CHECK);
        same(e.doc.plain(),"pack");
        for (int size:new int[]{HEAD1,HEAD2,HEAD3,HEAD4}) {
            e.block(size);
            same(e.doc.lines().get(0).type(),size);
        }
        e.block(HEAD4);
        same(e.doc.lines().get(0).type(),0);

        fresh("");
        type("# a\n## b\n### c\n#### d\ne");
        same(e.doc.markdown(),"# a\n## b\n### c\n#### d\ne");
        same(e.doc.lines().get(4).type(),0);
        e.setSelection(e.length());
        type("\n##### f");
        same(e.doc.lines().get(5).type(),0);

        fresh("");
        type("a ");
        e.inline(BOLD);
        type("bc");
        e.inline(BOLD);
        type(" d");
        same(e.doc.markdown(),"a **bc** d");
        e.getText().replace(2,4,"bcd");
        same(e.doc.markdown(),"a **bcd** d");

        fresh("one");
        type("\n");
        type("two");
        String full2=e.doc.body();
        e.undo();
        check(e.doc.length()<full2.length());
        while (e.canUndo()) e.undo();
        same(e.doc.body(),"one");
        while (e.canRedo()) e.redo();
        same(e.doc.body(),"one\ntwo");
        same(e.getText().toString(),e.doc.text.toString());

        fresh("one\ntwo\nthree");
        e.setSelection(0,e.length());
        e.block(BULLET);
        same(e.doc.plain(),"- one\n- two\n- three");
        e.undo();
        same(e.doc.plain(),"one\ntwo\nthree");
        e.redo();
        e.setSelection(0,e.length());
        type("x");
        same(e.doc.plain(),"x");

        fresh("a\nb");
        e.block(QUOTE);
        e.getText().delete(1,2);
        same(e.doc.text.toString(),"ab");
        same(e.getText().toString(),"ab");

        fresh("");
        type("see https://x.io/a. ok");
        same(e.doc.markdown(),"see [https://x.io/a](https://x.io/a). ok");
        fresh("go here");
        e.setSelection(3,7);
        e.link("https://x.io");
        same(e.doc.markdown(),"go [here](https://x.io)");
        e.setSelection(5);
        same(e.linkNow(),"https://x.io");
        e.link(null);
        same(e.doc.markdown(),"go here");

        fresh("Cat cat dog CAT");
        e.find("cat",0);
        same(e.hits,List.of(0,4,12));
        e.step(-1,3);
        same(e.hit,2);
        e.replace(3,"cow",false);
        same(e.doc.body(),"Cat cat dog cow");
        e.find("cat",0);
        e.replace(3,"",true);
        same(e.doc.body(),"  dog cow");
        e.undo();
        same(e.doc.body(),"Cat cat dog cow");

        fresh("x".repeat(Editor.LIMIT));
        type("y");
        same(full,1);
        same(e.length(),Editor.LIMIT);

        ClipboardManager board=getSystemService(ClipboardManager.class);
        fresh("");
        type("- one\ntwo");
        e.setSelection(0,e.length());
        e.onTextContextMenuItem(android.R.id.copy);
        same(board.getPrimaryClip().getItemAt(0).getText().toString(),"- one\n- two");
        fresh("");
        e.onTextContextMenuItem(android.R.id.paste);
        same(e.doc.plain(),"- one\n- two");
        same(e.doc.lines().get(1).type(),BULLET);
        android.text.SpannableString rich=new android.text.SpannableString("big red");
        rich.setSpan(new android.text.style.StyleSpan(1),4,7,0);
        rich.setSpan(new android.text.style.ForegroundColorSpan(0xffff0000),0,7,0);
        board.setPrimaryClip(ClipData.newPlainText("",rich));
        fresh("");
        e.onTextContextMenuItem(android.R.id.paste);
        same(e.doc.markdown(),"big **red**");
        same(e.getText().getSpans(0,7,android.text.style.ForegroundColorSpan.class).length,0);
    }
}
