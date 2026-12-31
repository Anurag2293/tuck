package dev.anurag.tuck;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.view.*;
import android.view.inspector.WindowInspector;
import android.widget.TextView;
import java.io.*;
import org.json.*;

/** Test build only: prints what is on screen, quickly, for tests/capture.py. */
public final class Probe extends ContentProvider {
    @Override public void dump(FileDescriptor fd,PrintWriter out,String[] args) {
        try {
            if (args!=null && args.length>0) { out.println("TREE"+web(args)); return; }
            JSONArray all=new JSONArray();
            for (View v:WindowInspector.getGlobalWindowViews()) walk(v,all);
            out.println("TREE"+all);
        } catch (JSONException e) { out.println("ERROR "+e); }
    }

    private static FakeNotion web;
    private static String page, photo;

    /** Lets the script act as the person using Notion. */
    private JSONArray web(String[] a) throws JSONException {
        switch (a[0]) {
            case "connect" -> {
                web=new FakeNotion();
                page=web.write("Groceries","to_do:Milk","to_do:Eggs");
                photo=web.write("Photos","paragraph:From the trip","image:");
                SyncJob.wire=web;
                try { Notes.get(getContext()).configure(FakeNotion.PARENT,"dummy"); } catch (Exception e) { throw new JSONException(""+e); }
            }
            case "retype" -> { web.later(); web.retype(page,Integer.parseInt(a[1]),a[2]); }
            case "trash" -> { web.later(); web.trash(page,true); }
            case "refuse" -> web.fault=(m,p)->m.equals("GET")?403:0;
        }
        return new JSONArray().put(web.title(page)+"|"+web.text(page)).put(web.trashed(photo));
    }

    private void walk(View v,JSONArray all) throws JSONException {
        if (v.getVisibility()!=View.VISIBLE) return;
        android.graphics.Rect seen=new android.graphics.Rect();
        if (v.getGlobalVisibleRect(seen)) {
            int[] at=new int[2], in=new int[2];
            v.getLocationOnScreen(at);
            v.getLocationInWindow(in);
            seen.offset(at[0]-in[0],at[1]-in[1]);
            String text=v instanceof TextView t?t.length()==0 && t.getHint()!=null?""+t.getHint():""+t.getText():"";
            boolean secret=v instanceof TextView t && t.getTransformationMethod() instanceof android.text.method.PasswordTransformationMethod;
            if (!text.isEmpty() || v.getContentDescription()!=null) all.put(new JSONObject().put("text",text)
                .put("name",v.getContentDescription()==null?"":""+v.getContentDescription())
                .put("box",new JSONArray().put(seen.left).put(seen.top).put(seen.right).put(seen.bottom))
                .put("focused",v.isFocused()).put("password",secret));
        }
        if (v instanceof ViewGroup g) for (int i=0;i<g.getChildCount();i++) walk(g.getChildAt(i),all);
    }

    public boolean onCreate() { return true; }
    public Cursor query(Uri u,String[] a,String b,String[] c,String d) { return null; }
    public String getType(Uri u) { return null; }
    public Uri insert(Uri u,ContentValues v) { return null; }
    public int delete(Uri u,String a,String[] b) { return 0; }
    public int update(Uri u,ContentValues v,String a,String[] b) { return 0; }
}
