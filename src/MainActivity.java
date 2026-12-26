package dev.anurag.tuck;

import android.app.*;
import android.os.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.UUID;
import static dev.anurag.tuck.Notes.*;

public final class MainActivity extends Activity {
    static final int BG=0xff080908, INK=0xfff2f4ee, LIME=0xffc2fb6b;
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
        LinearLayout root=new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        getWindow().setDecorFitsSystemWindows(false);
        root.setOnApplyWindowInsetsListener((v,w)->{
            Insets in=w.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime() | WindowInsets.Type.displayCutout());
            v.setPadding(in.left+dp(18),in.top+dp(8),in.right+dp(18),in.bottom+dp(12));
            return w;
        });
        LinearLayout header=row();
        status=new TextView(this);
        status.setTextColor(LIME);
        status.setTextSize(15);
        header.addView(status,new LinearLayout.LayoutParams(0,-2,1));
        header.addView(button("Notion",panels::settings));
        root.addView(header);
        editor=new EditText(this);
        editor.setHint("What’s on your mind?");
        editor.setTextSize(28);
        editor.setTextColor(INK);
        editor.setHintTextColor(0xff999d94);
        editor.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        editor.setBackground(null);
        GradientDrawable cursor=new GradientDrawable();
        cursor.setColor(LIME);
        cursor.setSize(dp(2),dp(32));
        editor.setTextCursorDrawable(cursor);
        editor.setHighlightColor(0x664da943);
        editor.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        editor.setFilters(new InputFilter[]{(source,start,end,dest,dstart,dend)->{
            if (dest.length()-(dend-dstart)+(end-start)<=60000) return null;
            message("Too long. Split this note into parts before adding more.");
            return dest.subSequence(dstart,dend);
        }});
        editor.setVerticalScrollBarEnabled(true);
        editor.setSaveEnabled(false);
        editor.setEnabled(false);
        root.addView(editor,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout footer=row();
        footer.addView(button("Notes",()->panels.history(0)));
        footer.addView(new Space(this),new LinearLayout.LayoutParams(0,1,1));
        save=button("Tuck away",this::submit);
        GradientDrawable pill=new GradientDrawable();
        pill.setColor(LIME);
        pill.setCornerRadius(dp(48));
        save.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33000000),pill,null));
        save.setPadding(dp(22),dp(8),dp(22),dp(8));
        save.setTextColor(BG);
        save.setEnabled(false);
        footer.addView(save);
        root.addView(footer);
        setContentView(root);
        editor.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            public void onTextChanged(CharSequence s,int start,int before,int count) {}
            public void afterTextChanged(Editable e) {
                if (loading || committing) return;
                revision++;
                status.setText("Saving…");
                save.setEnabled(e.length()>0);
                save.setAlpha(save.isEnabled()?1f:0.55f);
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
                        if (editor.isAttachedToWindow()) editor.getWindowInsetsController().show(WindowInsets.Type.ime());
                    });
                });
                if (notes.first(QUEUED)!=null) schedule();
            } catch (Exception ex) { message("Cannot open notes. Check device storage."); }
        });
    }

    void refresh() {
        if (loading) return;
        boolean connected=!notes.vault.page().isEmpty();
        save.setText(connected ? "Send to Notion" : "Tuck away");
        save.setEnabled(!committing && editor.length()>0);
        save.setAlpha(save.isEnabled()?1f:0.55f);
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
        save.setEnabled(false);
        disk.execute(()->{
            try {
                notes.save(key,title(body),body);
                if (!notes.transition(key,DRAFT,page.isEmpty()?LOCAL:QUEUED,page)) throw new IllegalStateException();
            } catch (Exception ex) {
                runOnUiThread(()->{
                    committing=false;
                    save.setEnabled(true);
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
        super.onPause();
    }
}
