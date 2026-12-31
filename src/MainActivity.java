package dev.anurag.tuck;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import static dev.anurag.tuck.Doc.*;
import static dev.anurag.tuck.Notes.*;

public final class MainActivity extends Activity implements Editor.Host {
    Skin skin;
    Notes notes;
    Panels panels;
    Shelf shelf;
    Editor editor;
    FrameLayout root;
    LinearLayout page, top, plainBar, formatBar;
    TextView status, tuck;
    ImageButton nav, undo, redo;
    View findBar;
    Lift bottom;
    EditText findText, withText;
    TextView findCount;
    final Map<Integer,View> marks=new HashMap<>(), blocks=new HashMap<>();
    View linkButton;

    String draft=UUID.randomUUID().toString();
    Note open;
    boolean loading=true, scheduled, dirty;
    private String known;
    private long rev;
    int revision;

    int dp(float v) { return skin.dp(v); }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        skin=new Skin(this);
        notes=Notes.get(this);
        panels=new Panels(this);
        root=new FrameLayout(this);
        root.setBackgroundColor(skin.bg);
        root.setFocusableInTouchMode(true);
        getWindow().setDecorFitsSystemWindows(false);
        root.setOnApplyWindowInsetsListener((v,w)->{
            Insets in=w.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.ime()|WindowInsets.Type.displayCutout());
            v.setPadding(in.left,in.top,in.right,in.bottom);
            boolean tight=w.isVisible(WindowInsets.Type.ime())
                && getResources().getConfiguration().orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE;
            top.setVisibility(tight?View.GONE:View.VISIBLE);
            editor.setPadding(dp(24),dp(tight?2:8),dp(24),dp(tight?2:24));
            return w;
        });
        build();
        setContentView(root);
        String wanted=state==null?null:state.getString("open");
        boolean shelved=state!=null && state.getBoolean("shelf");
        disk.execute(()->{
            try {
                notes.purge();
                Note d=notes.first(DRAFT), n=wanted==null?null:notes.get(wanted);
                know(n);
                runOnUiThread(()->{
                    if (isDestroyed()) return;
                    if (d!=null) draft=d.id;
                    loading=false;
                    editor.setEnabled(true);
                    if (n!=null) show(n);
                    else {
                        Doc doc=d==null?new Doc(""):d.doc();
                        editor.load(doc,doc.length());
                        dress();
                        if (shelved) openShelf(); else write();
                    }
                });
            } catch (Exception e) { message("Cannot open notes. Check device storage."); }
        });
    }

    // Layout

    private void build() {
        page=skin.column();
        root.addView(page);
        top=skin.row();
        top.setPadding(dp(8),0,dp(8),0);
        nav=skin.icon(R.drawable.ic_list,"All notes",skin.dim,()->{ if (open==null) openShelf(); else closeNote(); });
        top.addView(nav);
        status=skin.oneLine("",14,skin.dim);
        top.addView(status,new LinearLayout.LayoutParams(0,-2,1));
        top.addView(skin.icon(R.drawable.ic_more,"More",skin.dim,()->{ if (!loading) panels.page(); }));
        page.addView(top,new LinearLayout.LayoutParams(-1,dp(48)));

        editor=new Editor(this,skin,this);
        editor.setHint("What’s on your mind?");
        editor.setPadding(dp(24),dp(8),dp(24),dp(24));
        editor.setEnabled(false);
        Paper paper=new Paper();
        paper.addView(editor,new FrameLayout.LayoutParams(-1,-1));
        page.addView(paper,new LinearLayout.LayoutParams(-1,0,1));

        findBar=findBar();
        findBar.setVisibility(View.GONE);
        page.addView(findBar);

        bottom=new Lift();
        bottom.addView(plainBar=plainBar(),new FrameLayout.LayoutParams(-1,-1));
        bottom.addView(formatBar=formatBar(),new FrameLayout.LayoutParams(-1,-1));
        formatBar.setVisibility(View.GONE);
        page.addView(bottom,new LinearLayout.LayoutParams(-1,dp(60)));

        shelf=new Shelf(this);
        shelf.setVisibility(View.GONE);
        root.addView(shelf);
    }

    private LinearLayout plainBar() {
        LinearLayout bar=skin.row();
        bar.setPadding(dp(8),0,dp(16),0);
        TextView aa=glyph("Aa","Formatting",()->format(true));
        aa.setTypeface(Skin.bold());
        bar.addView(aa,new LinearLayout.LayoutParams(dp(52),dp(48)));
        undo=skin.icon(R.drawable.ic_undo,"Undo",skin.ink,()->editor.undo());
        redo=skin.icon(R.drawable.ic_redo,"Redo",skin.ink,()->editor.redo());
        bar.addView(undo);
        bar.addView(redo);
        bar.addView(new Space(this),new LinearLayout.LayoutParams(0,1,1));
        tuck=skin.pill("Tuck",R.drawable.ic_down,this::submit);
        bar.addView(tuck,new LinearLayout.LayoutParams(-2,dp(44)));
        return bar;
    }

    private TextView glyph(String s,String name,Runnable tap) {
        TextView v=skin.label(s,18,skin.ink);
        v.setGravity(Gravity.CENTER);
        v.setContentDescription(name);
        v.setTooltipText(name);
        v.setBackground(skin.press(null,10));
        v.setOnClickListener(x->tap.run());
        v.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View h,android.view.accessibility.AccessibilityNodeInfo i) {
                super.onInitializeAccessibilityNodeInfo(h,i);
                i.setClassName(Button.class.getName());
            }
        });
        return v;
    }

    private LinearLayout formatBar() {
        LinearLayout tools=skin.row();
        tools.setPadding(dp(10),0,dp(6),0);
        TextView b=glyph("B","Bold",()->editor.inline(BOLD)), i=glyph("I","Italic",()->editor.inline(ITALIC));
        TextView s=glyph("S","Strikethrough",()->editor.inline(STRIKE));
        b.setTypeface(Skin.bold());
        i.setTypeface(Typeface.create(Skin.text,400,true));
        s.setPaintFlags(s.getPaintFlags()|Paint.STRIKE_THRU_TEXT_FLAG);
        marks.put(BOLD,b);
        marks.put(ITALIC,i);
        marks.put(STRIKE,s);
        for (TextView v:List.of(b,i,s)) tools.addView(v);
        tool(tools,R.drawable.ic_bullet,"Bullet list",BULLET,()->editor.block(BULLET));
        tool(tools,R.drawable.ic_check,"Checklist",Doc.CHECK,()->editor.block(Doc.CHECK));
        int[] heads={HEAD1,HEAD2,HEAD3,HEAD4};
        for (int k=0;k<heads.length;k++) {
            int type=heads[k];
            TextView h=glyph("H"+(k+1),"Heading "+(k+1),()->editor.block(type));
            h.setTypeface(Skin.bold());
            h.setTextSize(16);
            blocks.put(type,h);
            tools.addView(h);
        }
        tool(tools,R.drawable.ic_code,"Code",PRE,()->editor.code());
        linkButton=tool(tools,R.drawable.ic_link,"Link",0,panels::link);
        tool(tools,R.drawable.ic_number,"Numbered list",NUMBER,()->editor.block(NUMBER));
        tool(tools,R.drawable.ic_quote,"Quote",QUOTE,()->editor.block(QUOTE));
        tool(tools,R.drawable.ic_outdent,"Outdent",0,()->editor.indent(-1));
        tool(tools,R.drawable.ic_indent,"Indent",0,()->editor.indent(1));
        for (int k=0;k<tools.getChildCount();k++) {
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(38),dp(38));
            lp.setMargins(dp(1),0,dp(1),0);
            tools.getChildAt(k).setLayoutParams(lp);
        }
        HorizontalScrollView scroll=new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setHorizontalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(dp(24));
        scroll.setFillViewport(true);
        scroll.addView(tools);
        LinearLayout bar=skin.row();
        bar.addView(scroll,new LinearLayout.LayoutParams(0,-1,1));
        bar.addView(skin.icon(R.drawable.ic_close,"Close formatting",skin.dim,()->format(false)));
        return bar;
    }

    private View tool(LinearLayout tools,int res,String name,int block,Runnable tap) {
        ImageButton b=skin.icon(res,name,skin.ink,tap);
        if (block!=0) blocks.put(block,b);
        tools.addView(b);
        return b;
    }

    private void light(View v,boolean on) {
        if (v.isSelected()==on && v.getTag()!=null) return;
        v.setTag(true);
        v.setSelected(on);
        v.setBackground(skin.press(on?skin.round(skin.ink,10):null,10));
        int color=on?skin.bg:skin.ink;
        if (v instanceof TextView t) t.setTextColor(color);
        else ((ImageButton)v).setImageTintList(android.content.res.ColorStateList.valueOf(color));
    }

    void format(boolean on) {
        formatBar.setVisibility(on?View.VISIBLE:View.GONE);
        plainBar.setVisibility(on?View.GONE:View.VISIBLE);
        if (on) { hideFind(); write(); }
    }

    private View findBar() {
        LinearLayout all=skin.column();
        all.setPadding(dp(24),dp(4),dp(8),dp(4));
        LinearLayout one=skin.row(), two=skin.row();
        findText=skin.field("Find");
        withText=skin.field("Replace with");
        findCount=skin.label("",14,skin.dim);
        one.addView(findText,new LinearLayout.LayoutParams(0,dp(48),1));
        one.addView(findCount);
        one.addView(skin.icon(R.drawable.ic_up,"Previous match",skin.ink,()->{ editor.step(-1,findText.length()); counted(); }));
        one.addView(skin.icon(R.drawable.ic_next,"Next match",skin.ink,()->{ editor.step(1,findText.length()); counted(); }));
        one.addView(skin.icon(R.drawable.ic_close,"Close find",skin.dim,this::hideFind));
        two.addView(withText,new LinearLayout.LayoutParams(0,dp(48),1));
        for (boolean every:new boolean[]{false,true}) {
            TextView v=glyph(every?"All":"Replace",every?"Replace all":"Replace this match",()->{
                int at=editor.hits.isEmpty()?0:editor.hits.get(editor.hit)+withText.length();
                editor.replace(findText.length(),withText.getText().toString(),every);
                editor.find(findText.getText().toString(),at);
                counted();
            });
            v.setTextSize(15);
            v.setTypeface(Skin.bold());
            v.setPadding(dp(12),0,dp(12),0);
            two.addView(v,new LinearLayout.LayoutParams(-2,dp(48)));
        }
        all.addView(one);
        all.addView(two);
        findText.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s,int a,int b,int c) {}
            public void onTextChanged(CharSequence s,int a,int b,int c) {}
            public void afterTextChanged(Editable e) { editor.find(e.toString(),editor.from()); counted(); }
        });
        return all;
    }

    private void counted() {
        findCount.setText(findText.length()==0?"":editor.hits.isEmpty()?"None":(editor.hit+1)+" of "+editor.hits.size());
    }

    void showFind() {
        format(false);
        findBar.setVisibility(View.VISIBLE);
        bottom.setVisibility(View.GONE);
        editor.find(findText.getText().toString(),editor.from());
        counted();
        findText.selectAll();
        root.postDelayed(()->keyboard(findText,true),120);
    }

    void hideFind() {
        if (findBar.getVisibility()!=View.VISIBLE) return;
        editor.find("",0);
        findBar.setVisibility(View.GONE);
        bottom.setVisibility(open!=null && open.partial?View.GONE:View.VISIBLE);
        editor.requestFocus();
    }

    /** Pulling the page down from its top tucks the draft away. */
    private final class Paper extends FrameLayout {
        float x, y;
        boolean eligible;
        Paper() { super(MainActivity.this); }
        @Override public boolean onInterceptTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    x=e.getX(); y=e.getY();
                    eligible=open==null && editor.length()>0 && editor.getScrollY()<=0 && !editor.hasSelection();
                    break;
                case MotionEvent.ACTION_POINTER_DOWN: eligible=false; break;
                case MotionEvent.ACTION_MOVE:
                    float dy=e.getY()-y;
                    if (dy<-dp(8) || Math.abs(e.getX()-x)>dp(24) || editor.getScrollY()>0
                        || e.getEventTime()-e.getDownTime()>ViewConfiguration.getLongPressTimeout()) eligible=false;
                    if (eligible && dy>dp(14) && dy>Math.abs(e.getX()-x)*1.5f) return true;
            }
            return false;
        }
        @Override public boolean onTouchEvent(MotionEvent e) {
            int act=e.getActionMasked();
            if (act==MotionEvent.ACTION_DOWN) onInterceptTouchEvent(e);
            float dy=e.getY()-y;
            if (act==MotionEvent.ACTION_MOVE && eligible) {
                editor.setTranslationY(Math.min(dp(110),Math.max(0,dy*.65f)));
                tuck.setAlpha(dy>=dp(110)?.6f:1);
            }
            if (act==MotionEvent.ACTION_POINTER_DOWN) eligible=false;
            if (act==MotionEvent.ACTION_UP || act==MotionEvent.ACTION_CANCEL) {
                boolean go=eligible && act==MotionEvent.ACTION_UP && dy>=dp(110) && dy>Math.abs(e.getX()-x)*1.5f;
                eligible=false;
                tuck.setAlpha(1);
                if (go) submit();
                else editor.animate().translationY(0).setDuration(160).start();
            }
            return true;
        }
    }

    /** Swiping up on the bottom bar opens the notes. */
    private final class Lift extends FrameLayout {
        float x, y;
        Lift() { super(MainActivity.this); }
        @Override public boolean onInterceptTouchEvent(MotionEvent e) {
            if (e.getActionMasked()==MotionEvent.ACTION_DOWN) { x=e.getX(); y=e.getY(); }
            return e.getActionMasked()==MotionEvent.ACTION_MOVE && y-e.getY()>dp(24) && y-e.getY()>Math.abs(x-e.getX())*1.5f;
        }
        @Override public boolean onTouchEvent(MotionEvent e) {
            if (e.getActionMasked()==MotionEvent.ACTION_UP && y-e.getY()>dp(40)) {
                if (open==null) openShelf(); else closeNote();
            }
            return true;
        }
    }

    // Moving between the draft, a note and the list

    void keyboard(View v,boolean on) {
        if (on) v.requestFocus();
        WindowInsetsController c=v.getWindowInsetsController();
        if (c==null) return;
        if (on) c.show(WindowInsets.Type.ime()); else c.hide(WindowInsets.Type.ime());
    }

    void write() {
        editor.requestFocus();
        editor.post(()->{ if (page.isShown()) keyboard(editor,true); });
    }

    private void dress() {
        boolean old=open!=null;
        nav.setImageResource(old?R.drawable.ic_back:R.drawable.ic_list);
        nav.setContentDescription(old?"Back to notes":"All notes");
        tuck.setVisibility(old?View.GONE:View.VISIBLE);
        status.setText(!old?"":open.partial?"View only. Has content Tuck can’t edit."
            :open.twin?"The phone’s version of a note changed in both places":edited(open.updated));
    }

    static String edited(long at) {
        ZonedDateTime t=Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault());
        return "Edited "+Shelf.name(t.toLocalDate()).replace("Today","today").replace("Yesterday","yesterday")
            +", "+t.format(DateTimeFormatter.ofPattern("h:mm a"));
    }

    void openShelf() {
        if (loading) return;
        flush();
        hideFind();
        format(false);
        keyboard(editor,false);
        root.requestFocus();
        page.setVisibility(View.GONE);
        shelf.setVisibility(View.VISIBLE);
        shelf.load();
        disk.execute(()->sync(20_000));
    }

    void closeShelf() {
        keyboard(shelf.search,false);
        shelf.setVisibility(View.GONE);
        page.setVisibility(View.VISIBLE);
        shelf.show(false);
        write();
    }

    void openNote(String id) {
        disk.execute(()->{
            Note n=notes.get(id);
            know(n);
            runOnUiThread(()->{ if (n!=null && !isDestroyed()) show(n); });
            if (n!=null && n.twin) notes.met(id);
        });
    }

    private void know(Note n) {
        known=n==null?null:n.id;
        rev=n==null?0:n.rev;
    }

    private void show(Note n) {
        open=n;
        dirty=false;
        keyboard(shelf.search,false);
        shelf.setVisibility(View.GONE);
        page.setVisibility(View.VISIBLE);
        root.requestFocus();
        load(n.doc(),0);
        editor.lock(n.partial);
        bottom.setVisibility(n.partial?View.GONE:View.VISIBLE);
        dress();
    }

    private void load(Doc d,int at) {
        loading=true;
        editor.lock(false);
        bottom.setVisibility(View.VISIBLE);
        editor.load(d,at);
        loading=false;
        revision++;
    }

    /** Leaves the open note: saves it, queues its Notion update and brings the draft back. */
    void closeNote() {
        if (open==null) return;
        flush();
        String id=open.id;
        boolean blank=editor.doc.blank();
        open=null;
        disk.execute(()->{
            String shown=known==null?id:known;
            notes.hold(null);
            know(null);
            if (blank) {
                notes.trash(Set.of(shown),true);
                say("Empty note moved to Trash",null,null);
            }
            settle();
        });
        leave();
    }

    private void leave() {
        openShelfOver();
        disk.execute(()->{
            Note d=notes.first(DRAFT);
            runOnUiThread(()->{
                if (open!=null || isDestroyed()) return;
                if (d!=null) draft=d.id;
                Doc doc=d==null?new Doc(""):d.doc();
                load(doc,doc.length());
                dress();
            });
        });
    }

    private void openShelfOver() {
        editor.removeCallbacks(save);
        scheduled=false;
        loading=true;
        hideFind();
        format(false);
        keyboard(editor,false);
        root.requestFocus();
        page.setVisibility(View.GONE);
        shelf.setVisibility(View.VISIBLE);
        shelf.load();
    }

    void deletePage() {
        flush();
        String id=open==null?draft:open.id;
        boolean wasDraft=open==null;
        disk.execute(()->{
            notes.hold(null);
            know(null);
            notes.trash(Set.of(id),true);
            settle();
        });
        if (wasDraft) {
            draft=UUID.randomUUID().toString();
            load(new Doc(""),0);
            dress();
        } else {
            open=null;
            leave();
        }
        say("Note deleted","Undo",()->disk.execute(()->{
            notes.trash(Set.of(id),false);
            settle();
        }));
    }

    @Override public void onBackPressed() {
        if (shelf.getVisibility()==View.VISIBLE) { if (!shelf.back()) closeShelf(); }
        else if (findBar.getVisibility()==View.VISIBLE) hideFind();
        else if (formatBar.getVisibility()==View.VISIBLE) format(false);
        else if (open!=null) closeNote();
        else super.onBackPressed();
    }

    // Saving

    @Override public void edited() {
        if (loading) return;
        revision++;
        if (open!=null && !dirty) {
            dirty=true;
            notes.hold(open.id);
        }
        if (open!=null) status.setText("Edited just now");
        else if (editor.length()>0) status.setText("");
        if (!scheduled) {
            scheduled=true;
            editor.postDelayed(save,80);
        }
        if (findBar!=null && findBar.getVisibility()==View.VISIBLE) {
            editor.find(findText.getText().toString(),editor.from());
            counted();
        }
    }

    @Override public void moved() {
        if (undo==null || formatBar==null || shelf==null) return;
        undo.setEnabled(editor.canUndo());
        undo.setImageAlpha(editor.canUndo()?255:90);
        redo.setVisibility(editor.canRedo()?View.VISIBLE:View.GONE);
        int flags=editor.flagsNow(), block=editor.blockNow();
        marks.forEach((k,v)->light(v,(flags&k)!=0));
        blocks.forEach((k,v)->light(v,k==block || k==PRE && (flags&CODE)!=0));
        light(linkButton,editor.linkNow()!=null);
    }

    @Override public void full() { message("That’s the limit for one note. Split it to add more."); }

    @Override public void open(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url))); }
        catch (ActivityNotFoundException e) { message("No app can open this link"); }
    }

    final Runnable save=this::flush;

    void flush() {
        editor.removeCallbacks(save);
        boolean due=scheduled;
        scheduled=false;
        if (loading || !due) return;
        Doc doc=editor.doc.copy();
        String id=open==null?draft:open.id;
        boolean old=open!=null;
        disk.execute(()->{
            try {
                String body=doc.body();
                if (old) keep(id,title(body),body,doc.marks());
                else notes.save(id,title(body),body,doc.marks());
            } catch (Exception e) { runOnUiThread(()->status.setText("Not saved. Check storage.")); }
        });
    }

    /** Saves the open note. If sync replaced it in the moment before typing began, the typing becomes its own note. */
    private void keep(String id,String title,String body,String marks) {
        Note n=notes.get(id.equals(from)?known:id);
        if (n==null) return;
        if (n.id.equals(known) && n.rev!=rev) {
            from=id;
            n=notes.fork(n,title,body,marks);
            know(n);
            notes.hold(n.id);
            Note now=n;
            runOnUiThread(()->{ if (open!=null && open.id.equals(id)) { open=now; dress(); } });
            return;
        }
        notes.edit(n.id,title,body,marks);
        rev=notes.get(n.id).rev;
    }

    private String from;

    void submit() {
        if (loading || open!=null) return;
        if (editor.doc.blank()) { editor.setTranslationY(0); message("Type a note first"); return; }
        Doc doc=editor.doc.copy();
        String id=draft, parent=notes.vault.page();
        editor.removeCallbacks(save);
        scheduled=false;
        slide();
        draft=UUID.randomUUID().toString();
        load(new Doc(""),0);
        if (formatBar.getVisibility()==View.VISIBLE) format(false);
        status.setText(parent.isEmpty()?"Tucked":"Tucked, sending to Notion");
        status.announceForAccessibility(status.getText());
        disk.execute(()->{
            try {
                String body=doc.body();
                notes.save(id,title(body),body,doc.marks());
                if (!notes.tuck(id,parent)) throw new IllegalStateException();
                if (!parent.isEmpty()) schedule();
            } catch (Exception e) {
                runOnUiThread(()->{
                    if (editor.length()==0) { draft=id; load(doc,doc.length()); }
                    status.setText("Not saved. Check storage.");
                });
            }
        });
    }

    /** The one flourish: the note slides down out of sight. */
    private void slide() {
        FrameLayout paper=(FrameLayout)editor.getParent();
        float from=editor.getTranslationY();
        editor.setTranslationY(0);
        if (editor.getWidth()==0 || editor.getHeight()==0) return;
        Bitmap shot=Bitmap.createBitmap(editor.getWidth(),editor.getHeight(),Bitmap.Config.ARGB_8888);
        editor.setCursorVisible(false);
        Canvas c=new Canvas(shot);
        c.translate(-editor.getScrollX(),-editor.getScrollY());
        editor.draw(c);
        editor.setCursorVisible(true);
        ImageView ghost=new ImageView(this);
        ghost.setImageBitmap(shot);
        ghost.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        ghost.setTranslationY(from);
        paper.addView(ghost,new FrameLayout.LayoutParams(-1,-1));
        ghost.animate().translationY(from+dp(220)).alpha(0).setDuration(240)
            .setInterpolator(new android.view.animation.AccelerateInterpolator())
            .withEndAction(()->paper.removeView(ghost)).start();
    }

    /** Runs on the disk thread. */
    void settle() {
        if (notes.queueAll(false)) schedule();
        runOnUiThread(shelf::load);
    }

    void schedule() {
        try { SyncJob.schedule(this); }
        catch (Exception e) { message("Saved here. Reopen Tuck to resume sending."); }
    }

    // Messages

    private View snack;

    void say(String text,String action,Runnable tap) {
        runOnUiThread(()->{
            if (isDestroyed()) return;
            if (snack!=null) root.removeView(snack);
            LinearLayout s=skin.row();
            s.setBackground(skin.round(skin.ink,14));
            s.setPadding(dp(18),0,dp(action==null?18:6),0);
            s.setMinimumHeight(dp(48));
            s.addView(skin.label(text,15,skin.bg));
            if (action!=null) {
                TextView b=skin.label(action,15,skin.bg);
                b.setTypeface(Skin.bold());
                b.setGravity(Gravity.CENTER);
                b.setPadding(dp(14),0,dp(14),0);
                b.setBackground(skin.press(null,12));
                b.setOnClickListener(v->{ root.removeView(s); tap.run(); });
                s.addView(b,new LinearLayout.LayoutParams(-2,dp(48)));
            }
            FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
            lp.bottomMargin=dp(80);
            root.addView(s,lp);
            s.setAlpha(0);
            s.animate().alpha(1).setDuration(120).start();
            s.announceForAccessibility(text);
            snack=s;
            s.postDelayed(()->root.removeView(s),action==null?2000:6000);
        });
    }

    void message(String text) { runOnUiThread(()->Toast.makeText(this,text,Toast.LENGTH_LONG).show()); }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (open!=null) out.putString("open",open.id);
        out.putBoolean("shelf",shelf.getVisibility()==View.VISIBLE);
    }

    @Override protected void onPause() {
        flush();
        dirty=false;
        disk.execute(()->{
            notes.hold(null);
            settle();
        });
        super.onPause();
    }

    @Override protected void onStart() {
        super.onStart();
        notes.changed=()->{
            runOnUiThread(shelf::load);
            disk.execute(this::refresh);
        };
    }

    @Override protected void onStop() {
        notes.changed=null;
        super.onStop();
    }

    @Override protected void onResume() {
        super.onResume();
        disk.execute(()->{
            refresh();
            notes.queueAll(true);
            sync(0);
        });
    }

    /** Runs on the disk thread. Shows what sync changed in the open note, unless it is being edited. */
    private void refresh() {
        Note n=known==null?null:notes.get(known);
        if (n==null || n.rev==rev && n.deleted==0 || notes.held(n.id)) return;
        runOnUiThread(()->{
            if (open==null || !open.id.equals(n.id) || dirty || isDestroyed()) return;
            if (n.deleted>0) { open=null; leave(); return; }
            open=n;
            int at=Math.max(0,editor.getSelectionEnd()), y=editor.getScrollY();
            load(n.doc(),at);
            editor.lock(n.partial);
            bottom.setVisibility(n.partial?View.GONE:View.VISIBLE);
            editor.post(()->editor.scrollTo(0,Math.min(y,Math.max(0,editor.getLayout()==null?0:editor.getLayout().getHeight()-editor.getHeight()))));
            dress();
            disk.execute(()->rev=n.rev);
        });
    }

    /** Runs on the disk thread. Syncs if connected and the last one is older than age milliseconds. */
    void sync(long age) {
        if (!notes.vault.page().isEmpty() && System.currentTimeMillis()-notes.last()>age) schedule();
    }
}
