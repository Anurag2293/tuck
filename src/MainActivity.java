package dev.anurag.tuck;

import android.app.*;
import android.os.*;
import static dev.anurag.tuck.Pocket.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.UUID;
import static dev.anurag.tuck.Notes.*;

public final class MainActivity extends Activity {
    Pocket pocket;
    FrameLayout root;
    Daybook book;
    TextView label(String text,int size,int color) {
        TextView v=new TextView(this);
        v.setText(text);
        v.setTextSize(size);
        v.setTextColor(color);
        return v;
    }

    void openBook() {
        if (loading || committing || book!=null) return;
        editor.getWindowInsetsController().hide(WindowInsets.Type.ime());
        book=new Daybook(this);
        pocket.layout.setVisibility(View.GONE);
        root.addView(book);
        book.setTranslationY(dp(80));
        book.animate().translationY(0).setDuration(180).start();
    }

    void closeBook() {
        root.removeView(book);
        book=null;
        pocket.layout.setVisibility(View.VISIBLE);
        editor.requestFocus();
        editor.getWindowInsetsController().show(WindowInsets.Type.ime());
    }

    @Override public void onBackPressed() {
        if (book!=null) closeBook();
        else super.onBackPressed();
    }

    void updateCount() {
        pocket.stamp();
        disk.execute(()->{
            int n=notes.todayCount();
            runOnUiThread(()->{
                pocket.count.setText(n+" today");
                pocket.count.setContentDescription(n+" today, open Daybook");
            });
        });
    }

    final Runnable tick=new Runnable() {
        public void run() {
            updateCount();
            root.postDelayed(this,60000-System.currentTimeMillis()%60000);
        }
    };

    @Override protected void onResume() {
        super.onResume();
        tick.run();
    }
    Notes notes;
    Panels panels;
    EditText editor;
    TextView status;
    Button save;
    String id=UUID.randomUUID().toString();
    boolean loading=true, committing;
    int revision;
    boolean scheduled;

    int dp(int value) {
        return Math.round(getResources().getDisplayMetrics().density*value);
    }

    Button button(String label,Runnable action) {
        Button b=new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTextColor(INK);
        b.setMinHeight(dp(48));
        b.setMinWidth(dp(48));
        b.setBackgroundResource(android.R.drawable.list_selector_background);
        b.setOnClickListener(v->action.run());
        return b;
    }

    LinearLayout row() {
        LinearLayout row=new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        notes=Notes.get(this);
        panels=new Panels(this);
        root=new FrameLayout(this);
        root.setBackgroundColor(SKY);
        getWindow().setDecorFitsSystemWindows(false);
        root.setOnApplyWindowInsetsListener((v,w)->{
            Insets in=w.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime() | WindowInsets.Type.displayCutout());
            v.setPadding(in.left,in.top,in.right,in.bottom);
            return w;
        });
        status=label("",13,INK);
        status.setGravity(Gravity.CENTER);
        editor=new EditText(this);
        editor.setHint("What’s on your mind?");
        editor.setTextSize(22);
        editor.setPadding(0,dp(12),0,0);
        editor.setTextColor(INK);
        editor.setHintTextColor(MUTED);
        editor.setGravity(Gravity.START|Gravity.TOP);
        editor.setBackground(null);
        GradientDrawable cursor=new GradientDrawable();
        cursor.setColor(0xffc4660c);
        cursor.setSize(dp(2),dp(32));
        editor.setTextCursorDrawable(cursor);
        editor.setHighlightColor(0x665280bc);
        editor.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        editor.setFilters(new InputFilter[]{(source,start,end,dest,dstart,dend)->{
            if (dest.length()-(dend-dstart)+(end-start)<=60000) return null;
            message("Too long. Split this note into parts before adding more.");
            return dest.subSequence(dstart,dend);
        }});
        editor.setVerticalScrollBarEnabled(true);
        editor.setSaveEnabled(false);
        editor.setEnabled(false);
        pocket=new Pocket(this);
        root.addView(pocket.layout);
        setContentView(root);
        editor.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            public void onTextChanged(CharSequence s,int start,int before,int count) {}
            public void afterTextChanged(Editable e) {
                if (loading || committing) return;
                revision++;
                status.setText("Saving…");

                if (!scheduled) {
                    scheduled=true;
                    editor.postDelayed(write,80);
                }
            }
        });
        disk.execute(()->{
            try {
                Note draft=notes.first(DRAFT);
                notes.vault.page();
                runOnUiThread(()->{
                    if (isDestroyed()) return;
                    if (draft!=null) {
                        id=draft.id;
                        editor.setText(draft.body);
                        editor.setSelection(editor.length());
                    }
                    loading=false;
                    refresh();
                    editor.setEnabled(true);
                    editor.requestFocus();
                    editor.post(()->{
                        if (book==null && editor.isAttachedToWindow()) editor.getWindowInsetsController().show(WindowInsets.Type.ime());
                    });
                });
                if (notes.first(QUEUED)!=null) schedule();
            } catch (Exception ex) { message("Cannot open notes. Check device storage."); }
        });
    }

    void refresh() {
        if (loading) return;
        boolean connected=!notes.vault.page().isEmpty();
        save.setContentDescription(connected?"Tuck away and send to Notion":"Tuck away");
        status.setText(editor.length()==0 ? (connected?"Notion set up":"On device") : "Draft saved");
    }

    static String title(String body) {
        String first=body.trim().split("\\n",2)[0];
        return first.substring(0,first.offsetByCodePoints(0,Math.min(80,first.codePointCount(0,first.length()))));
    }

    final Runnable write=()->{
        scheduled=false;
        String key=id, body=editor.getText().toString();
        int current=revision;
        disk.execute(()->{
            try {
                notes.save(key,title(body),body);
                runOnUiThread(()->{
                    if (revision==current && !committing) refresh();
                });
            } catch (Exception ex) {
                runOnUiThread(()->status.setText("Not saved. Check storage."));
            }
        });
    };

    void submit() {
        if (loading || committing) return;
        String body=editor.getText().toString(), key=id, page=notes.vault.page();
        if (body.trim().isEmpty()) { message("Type a note first"); return; }
        committing=true;
        editor.removeCallbacks(write);
        scheduled=false;

        disk.execute(()->{
            try {
                notes.save(key,title(body),body);
                if (!notes.transition(key,DRAFT,page.isEmpty()?LOCAL:QUEUED,page)) throw new IllegalStateException();
            } catch (Exception ex) {
                runOnUiThread(()->{
                    committing=false;

                    status.setText("Save failed. Try again.");
                });
                return;
            }
            runOnUiThread(()->{
                committing=false;
                revision++;
                id=UUID.randomUUID().toString();
                loading=true;
                String latest=editor.getText().toString();
                String next=latest.startsWith(body) ? latest.substring(body.length()) : latest;
                editor.setText(next);
                editor.setSelection(next.length());
                loading=false;
                if (!next.isEmpty()) write.run();
                refresh();
                status.setText(page.isEmpty()?"Saved on device":"Queued for Notion");
                updateCount();
                status.announceForAccessibility(status.getText());
            });
            if (!page.isEmpty()) schedule();
        });
    }

    void schedule() {
        try { SyncJob.schedule(this); }
        catch (Exception e) { message("Queued locally. Reopen Tuck to resume sync."); }
    }

    void message(String text) {
        runOnUiThread(()->Toast.makeText(this,text,Toast.LENGTH_LONG).show());
    }

    @Override protected void onPause() {
        if (!loading && !committing) {
            editor.removeCallbacks(write);
            write.run();
        }
        root.removeCallbacks(tick);
        super.onPause();
    }
}
