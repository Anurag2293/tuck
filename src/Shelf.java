package dev.anurag.tuck;

import android.app.DatePickerDialog;
import android.text.*;
import android.text.style.BackgroundColorSpan;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;
import static dev.anurag.tuck.Notes.*;

/** Every note by day, with search, selection and trash. */
final class Shelf extends LinearLayout {
    final MainActivity app;
    final Skin skin;
    final LinearLayout top;
    final ListView list;
    final EditText search;
    final TextView empty, notice;
    final ImageButton clear, add;
    final Rows rows=new Rows();
    final Set<String> picked=new LinkedHashSet<>();
    List<Note> notes=List.of();
    List<Object> items=List.of();
    boolean trash;

    Shelf(MainActivity a) {
        super(a);
        app=a;
        skin=a.skin;
        setOrientation(VERTICAL);
        setBackgroundColor(skin.bg);
        setAccessibilityPaneTitle("Notes");
        top=skin.row();
        top.setPadding(skin.dp(8),0,skin.dp(8),0);
        addView(top,new LayoutParams(-1,skin.dp(48)));
        notice=skin.label("",14,skin.accent);
        notice.setPadding(skin.dp(24),skin.dp(4),skin.dp(24),skin.dp(8));
        notice.setOnClickListener(v->app.panels.settings());
        notice.setVisibility(GONE);
        addView(notice);
        FrameLayout middle=new FrameLayout(a);
        addView(middle,new LayoutParams(-1,0,1));
        list=new ListView(a);
        list.setDivider(null);
        list.setSelector(android.R.color.transparent);
        list.setClipToPadding(false);
        list.setPadding(0,0,0,skin.dp(12));
        list.setVerticalScrollBarEnabled(false);
        list.setAdapter(rows);
        list.setOnItemClickListener((p,v,i,id)->{
            if (!(items.get(i) instanceof Note n)) return;
            if (!picked.isEmpty()) pick(n);
            else if (trash) deleted(n);
            else app.openNote(n.id);
        });
        list.setOnItemLongClickListener((p,v,i,id)->{
            if (!(items.get(i) instanceof Note n)) return false;
            pick(n);
            return true;
        });
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            public void onScroll(AbsListView v,int first,int seen,int all) {}
            public void onScrollStateChanged(AbsListView v,int state) {
                if (state==SCROLL_STATE_TOUCH_SCROLL) app.keyboard(search,false);
            }
        });
        middle.addView(list);
        empty=skin.label("",16,skin.dim);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(skin.dp(32),0,skin.dp(32),0);
        middle.addView(empty,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout bottom=skin.row();
        bottom.setPadding(skin.dp(20),skin.dp(8),skin.dp(16),skin.dp(12));
        LinearLayout box=skin.row();
        box.setBackground(skin.round(skin.line,24));
        ImageButton lens=skin.icon(R.drawable.ic_search,"Search",skin.dim,()->app.keyboard(search(),true));
        lens.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        box.addView(lens);
        search=skin.field("Search notes");
        search.setInputType(InputType.TYPE_CLASS_TEXT);
        search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        search.setOnEditorActionListener((v,i,e)->{ app.keyboard(search,false); return true; });
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s,int a,int b,int c) {}
            public void onTextChanged(CharSequence s,int a,int b,int c) {}
            public void afterTextChanged(Editable e) { clear.setVisibility(e.length()==0?GONE:VISIBLE); load(); }
        });
        box.addView(search,new LayoutParams(0,skin.dp(48),1));
        clear=skin.icon(R.drawable.ic_close,"Clear search",skin.dim,()->search.setText(""));
        clear.setVisibility(GONE);
        box.addView(clear);
        bottom.addView(box,new LayoutParams(0,-2,1));
        add=skin.icon(R.drawable.ic_plus,"New note",skin.bg,app::closeShelf);
        add.setBackground(skin.press(skin.round(skin.ink,24),24));
        LayoutParams lp=new LayoutParams(skin.dp(48),skin.dp(48));
        lp.leftMargin=skin.dp(12);
        bottom.addView(add,lp);
        addView(bottom);
        bar();
    }

    private EditText search() { return search; }

    private void rest() {
        app.keyboard(search,false);
        app.root.requestFocus();
    }

    private void bar() {
        top.removeAllViews();
        if (picked.isEmpty()) {
            top.addView(skin.icon(R.drawable.ic_back,"Back",skin.dim,app::onBackPressed));
            top.addView(skin.oneLine(trash?"Trash":"",16,skin.ink),new LayoutParams(0,-2,1));
            if (!trash) top.addView(skin.icon(R.drawable.ic_more,"More",skin.dim,this::menu));
            else if (!notes.isEmpty()) top.addView(skin.icon(R.drawable.ic_trash,"Empty Trash",skin.dim,()->erase(ids(notes))));
            return;
        }
        top.addView(skin.icon(R.drawable.ic_close,"Clear selection",skin.dim,this::unpick));
        top.addView(skin.oneLine(picked.size()+" selected",16,skin.ink),new LayoutParams(0,-2,1));
        List<String> ids=List.copyOf(picked);
        if (trash) {
            top.addView(skin.icon(R.drawable.ic_restore,"Restore",skin.ink,()->act(()->app.notes.trash(ids,false))));
            top.addView(skin.icon(R.drawable.ic_trash,"Delete forever",skin.accent,()->erase(ids)));
            return;
        }
        List<Note> chosen=notes.stream().filter(n->picked.contains(n.id)).collect(Collectors.toList());
        boolean pin=chosen.stream().anyMatch(n->!n.pinned);
        top.addView(skin.icon(R.drawable.ic_pin,pin?"Pin":"Unpin",skin.ink,()->act(()->app.notes.pin(ids,pin))));
        top.addView(skin.icon(R.drawable.ic_share,"Share",skin.ink,()->{
            app.panels.share(String.join("\n\n",chosen.stream().map(n->n.doc().plain()).collect(Collectors.toList())));
            unpick();
        }));
        top.addView(skin.icon(R.drawable.ic_trash,"Delete",skin.accent,()->{
            act(()->app.notes.trash(ids,true));
            app.say(ids.size()==1?"Note deleted":ids.size()+" notes deleted","Undo",()->act(()->app.notes.trash(ids,false)));
        }));
    }

    private static List<String> ids(List<Note> list) { return list.stream().map(n->n.id).collect(Collectors.toList()); }

    private void act(Runnable change) {
        unpick();
        disk.execute(()->{ change.run(); app.settle(); });
    }

    private void erase(List<String> ids) {
        new android.app.AlertDialog.Builder(app)
            .setTitle(ids.size()==1?"Delete this note forever?":"Delete "+ids.size()+" notes forever?")
            .setMessage("This can’t be undone. Their Notion pages stay in Notion’s trash.")
            .setNegativeButton("Cancel",null)
            .setPositiveButton("Delete",(d,i)->act(()->app.notes.erase(ids))).show();
    }

    private void deleted(Note n) {
        new Sheet(skin,n.title.isEmpty()?"Empty note":n.title,n.doc().preview())
            .row(R.drawable.ic_restore,"Restore",()->act(()->app.notes.trash(List.of(n.id),false)))
            .row(R.drawable.ic_trash,"Delete forever",skin.accent,()->erase(List.of(n.id))).show();
    }

    private void menu() {
        rest();
        boolean byEdit=byEdit();
        long last=app.notes.last();
        boolean on=!app.notes.vault.page().isEmpty();
        Sheet s=new Sheet(skin,null,!on?null:last==0?"Not synced with Notion yet"
            :MainActivity.edited(last).replace("Edited","Synced with Notion"));
        if (on) s.row(R.drawable.ic_restore,"Sync now",()->disk.execute(()->{
            app.notes.queueAll(true);
            app.schedule();
            app.say("Syncing with Notion",null,null);
        }));
        s
            .row(R.drawable.ic_calendar,"Go to date",this::goTo)
            .row(R.drawable.ic_sort,byEdit?"Sort by day written":"Sort by last edited",()->{
                app.getPreferences(0).edit().putBoolean("byEdit",!byEdit).apply();
                load();
            })
            .row(R.drawable.ic_notion,app.getApplication() instanceof Notes.AccountHost ? "Account & Notion" : "Notion",app.panels::settings);
        if (android.os.Build.VERSION.SDK_INT>=31) s.row(R.drawable.ic_theme,"Appearance",app.panels::theme);
        s.row(R.drawable.ic_trash,"Trash",()->show(true)).show();
    }

    boolean byEdit() { return app.getPreferences(0).getBoolean("byEdit",false); }

    private void goTo() {
        LocalDate now=LocalDate.now();
        DatePickerDialog d=new DatePickerDialog(app,(v,y,m,day)->{
            LocalDate want=LocalDate.of(y,m+1,day);
            int last=-1;
            for (int i=0;i<items.size();i++) if (items.get(i) instanceof Note n && !n.pinned) {
                last=i;
                if (!day(n).isAfter(want)) break;
            }
            if (last>=0) list.setSelection(items.get(last-1) instanceof String?last-1:last);
        },now.getYear(),now.getMonthValue()-1,now.getDayOfMonth());
        d.getDatePicker().setMaxDate(System.currentTimeMillis());
        d.show();
    }

    private void pick(Note n) {
        rest();
        if (!picked.remove(n.id)) picked.add(n.id);
        bar();
        rows.notifyDataSetChanged();
    }

    private void unpick() {
        picked.clear();
        bar();
        rows.notifyDataSetChanged();
    }

    void show(boolean bin) {
        trash=bin;
        picked.clear();
        add.setVisibility(bin?GONE:VISIBLE);
        if (search.length()>0) search.setText("");
        list.setSelection(0);
        bar();
        load();
    }

    /** Returns true when there was something to step back from. */
    boolean back() {
        if (!picked.isEmpty()) unpick();
        else if (search.length()>0) search.setText("");
        else if (trash) show(false);
        else return false;
        return true;
    }

    private static LocalDate date(long at) { return Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate(); }

    private LocalDate day(Note n) { return date(byEdit()?n.updated:n.created); }

    static String name(LocalDate d) {
        LocalDate now=LocalDate.now();
        if (d.equals(now)) return "Today";
        if (d.equals(now.minusDays(1))) return "Yesterday";
        return d.format(DateTimeFormatter.ofPattern(d.getYear()==now.getYear()?"EEE d MMM":"EEE d MMM yyyy"));
    }

    private final Runnable reload=this::load;
    private int asked;

    void load() {
        removeCallbacks(reload);
        String q=search.getText().toString().trim();
        boolean bin=trash, edit=byEdit();
        int ask=++asked;
        disk.execute(()->{
            List<Note> found=app.notes.list(q,bin,edit);
            String wrong=app.notes.trouble();
            app.runOnUiThread(()->{
                if (ask!=asked) return;
                notes=found;
                notice.setText(wrong);
                notice.setVisibility(wrong.isEmpty()?GONE:VISIBLE);
                List<Object> next=new ArrayList<>();
                String last=null;
                for (Note n:found) {
                    String group=bin?"Removed for good after 30 days":n.pinned?"Pinned":name(day(n));
                    if (!group.equals(last)) next.add(last=group);
                    next.add(n);
                }
                items=next;
                picked.retainAll(ids(found));
                empty.setText(!found.isEmpty()?"":!q.isEmpty()?"No notes match “"+q+"”":bin?"Trash is empty":"No notes yet.\nWrite one and tap Tuck.");
                bar();
                rows.notifyDataSetChanged();
                if (isShown() && found.stream().anyMatch(n->QUEUED.equals(n.state)||SENDING.equals(n.state)))
                    postDelayed(reload,3000);
            });
        });
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(reload);
        super.onDetachedFromWindow();
    }

    private String trouble(Note n) {
        return switch (n.state) {
            case QUEUED, SENDING -> "Waiting to reach Notion";
            case AUTH -> "Notion refused access";
            case CHECK -> "May already be in Notion";
            case FAILED -> "Notion rejected this note";
            default -> n.twin?"Changed in both places. Phone’s version.":n.stale() && n.remote.isEmpty()?"Edited since it was sent":null;
        };
    }

    private CharSequence lit(String s,String q) {
        int at=q.isEmpty()?-1:s.toLowerCase(Locale.ROOT).indexOf(q.toLowerCase(Locale.ROOT));
        if (at<0 || at+q.length()>s.length()) return s;
        SpannableString out=new SpannableString(s);
        out.setSpan(new BackgroundColorSpan(skin.hit),at,at+q.length(),0);
        return out;
    }

    private String around(Note n,String q) {
        String flat=n.body.replace('\n',' ');
        int at=q.isEmpty()?-1:flat.toLowerCase(Locale.ROOT).indexOf(q.toLowerCase(Locale.ROOT));
        if (at<0 || n.title.toLowerCase(Locale.ROOT).contains(q.toLowerCase(Locale.ROOT))) return n.doc().preview();
        int from=at<18?0:flat.indexOf(' ',at-18)+1;
        if (from>at) from=at;
        return (from>0?"…":"")+flat.substring(from,Math.min(flat.length(),at+120));
    }

    final class Rows extends BaseAdapter {
        public int getCount() { return items.size(); }
        public Object getItem(int i) { return items.get(i); }
        public long getItemId(int i) { return i; }
        public int getViewTypeCount() { return 2; }
        public int getItemViewType(int i) { return items.get(i) instanceof String?0:1; }
        public boolean areAllItemsEnabled() { return false; }
        public boolean isEnabled(int i) { return items.get(i) instanceof Note; }
        public View getView(int i,View old,ViewGroup parent) {
            if (items.get(i) instanceof String s) {
                TextView v=old==null?skin.label("",14,skin.dim):(TextView)old;
                v.setPadding(skin.dp(24),skin.dp(i==0?6:24),skin.dp(24),skin.dp(5));
                v.setText(s);
                return v;
            }
            LinearLayout v=(LinearLayout)old;
            if (v==null) {
                v=skin.column();
                v.setPadding(skin.dp(24),skin.dp(9),skin.dp(24),skin.dp(10));
                TextView title=skin.oneLine("",17,skin.ink);
                title.setTypeface(Skin.bold());
                v.addView(title);
                v.addView(skin.oneLine("",15,skin.dim));
                v.addView(skin.oneLine("",14,skin.accent));
            }
            Note n=(Note)items.get(i);
            String q=search.getText().toString().trim(), more=around(n,q), bad=trouble(n);
            ((TextView)v.getChildAt(0)).setText(n.title.isEmpty()?"Empty note":lit(n.title,q));
            TextView two=(TextView)v.getChildAt(1), three=(TextView)v.getChildAt(2);
            two.setText(lit(more,q));
            two.setVisibility(more.isEmpty()?GONE:VISIBLE);
            three.setText(bad);
            three.setTextColor(QUEUED.equals(n.state)||SENDING.equals(n.state)?skin.dim:skin.accent);
            three.setVisibility(bad==null?GONE:VISIBLE);
            boolean on=picked.contains(n.id);
            v.setBackground(on?new android.graphics.drawable.ColorDrawable(skin.line):skin.press(null,0));
            v.setSelected(on);
            return v;
        }
    }
}
