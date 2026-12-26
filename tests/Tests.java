package dev.anurag.tuck;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.io.IOException;
import static dev.anurag.tuck.Notes.*;

public class Tests extends Activity {
    int count;
    void check(boolean result) {
        if (!result) throw new AssertionError("Check " + (count+1));
        count++;
    }

    public void onCreate(Bundle state) {
        super.onCreate(state);
        new Thread(() -> {
            try {
                run();
                Log.i("TuckTests",getIntent().getStringExtra("run")+" PASS " + count);
            } catch (Throwable t) { Log.e("TuckTests","FAIL",t); }
            finish();
        }).start();
    }

    void run() throws Exception {
        String page="abcdef1234567890abcdef1234567890";
        check(Notion.pageId("https://www.notion.so/Inbox-"+page+"?pvs=4#x").equals(page));
        check(Notion.pageId("abcdef12-3456-7890-abcd-ef1234567890").equals(page));
        check(Notion.pageId("oops").isEmpty());
        check(MainActivity.title("  Hi\nmore").equals("Hi"));
        check(MainActivity.title(new String(new char[79]).replace('\0','x')+"🌊!").endsWith("🌊"));
        String body=new String(new char[1899]).replace('\0','x')+"🌊\n日本語";
        JSONObject obj=new JSONObject(new String(Notion.payload(page,"",body),StandardCharsets.UTF_8));
        check(obj.getJSONObject("parent").getString("page_id").equals(page));
        check(obj.getJSONObject("properties").getJSONArray("title").getJSONObject(0)
            .getJSONObject("text").getString("content").equals("Untitled"));
        var parts=obj.getJSONArray("children").getJSONObject(0).getJSONObject("paragraph").getJSONArray("rich_text");
        check(parts.length()==2);
        check((parts.getJSONObject(0).getJSONObject("text").getString("content")+
            parts.getJSONObject(1).getJSONObject("text").getString("content")).equals(body));
        Notes db=Notes.get(this);
        db.configure(page,"dummy");
        check(db.vault.token().equals("dummy"));
        check(!getSharedPreferences("connection",0).getAll().toString().contains("dummy"));
        db.save("1","original","a");
        db.save("1","edit",body);
        db.close();
        check(db.first(DRAFT).body.equals(body));
        check(db.transition("1",DRAFT,QUEUED,page));
        db.save("1","late","overwrite");
        db.save("2","next","typing");
        check(!db.sendOne((t,b)->429));
        check(db.first(QUEUED).title.equals("edit"));
        check(db.sendOne((t,b)->{
            check(t.equals("dummy"));
            db.save("2","next","still typing");
            return 200;
        }));
        check(db.first(SENT).body.equals(body));
        check(db.first(DRAFT).body.equals("still typing"));
        check(!db.sendOne((t,b)->{ throw new AssertionError(); }));
        db.transition("2",DRAFT,QUEUED,page);
        db.sendOne((t,b)->{throw new IOException();});
        check(db.first(CHECK)!=null);
        db.transition("2",CHECK,SENDING,null);
        db.close();
        check(db.first(CHECK)!=null);
        db.transition("2",CHECK,QUEUED,null);
        db.sendOne((t,b)->401);
        check(db.first(AUTH)!=null);
        db.transition("2",AUTH,QUEUED,"different");
        db.sendOne((t,b)->{throw new AssertionError();});
        check(db.first(AUTH)!=null);
        db.configure("","");
        check(db.vault.page().isEmpty());
        check(db.todayCount()==2);
        check(db.history(java.time.LocalDate.now()).size()==2);
        check(db.history(java.time.LocalDate.now().minusDays(1)).isEmpty());
        db.save("3","a","");
        db.save("3","","");
        check(db.first(DRAFT)==null);
    }
}
