package dev.anurag.tuck;

import android.graphics.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.time.format.*;
import java.util.*;
import static dev.anurag.tuck.Pocket.*;
import static dev.anurag.tuck.Notes.*;

final class Daybook extends LinearLayout {
    final MainActivity app;
    final LinearLayout week, entries;
    final Button month, forward;
    final ScrollView scroll;
    LocalDate selected=LocalDate.now();
    static final int PALE=0xffc3d2e8;

    Daybook(MainActivity a) {
        super(a);
        app=a;
        setOrientation(VERTICAL);
        setAccessibilityPaneTitle("Daybook");
        LinearLayout nav=a.row();
        Button prev=a.button("‹",()->select(selected.minusWeeks(1)));
        prev.setTextSize(26);
        prev.setContentDescription("Previous week");
        forward=a.button("›",()->select(selected.plusWeeks(1)));
        forward.setTextSize(26);
        forward.setContentDescription("Next week");
        month=a.button("",()->select(LocalDate.now()));
        nav.addView(prev);
        nav.addView(month,new LayoutParams(0,-2,1));
        nav.addView(forward);
        addView(nav);
        TextView peek=a.label(a.editor.length()>0?a.editor.getText().toString():"Back to writing",16,INK);
        peek.setSingleLine();
        peek.setEllipsize(TextUtils.TruncateAt.END);
        peek.setBackground(rounded(Color.WHITE,a.dp(10)));
        peek.setGravity(Gravity.CENTER_VERTICAL);
        peek.setPadding(a.dp(18),0,a.dp(18),0);
        peek.setOnClickListener(v->a.closeBook());
        LayoutParams inset=new LayoutParams(-1,a.dp(52));
        inset.setMargins(a.dp(16),0,a.dp(16),-a.dp(10));
        addView(peek,inset);
        View seam=new View(a) {
            protected void onDraw(Canvas c) {
                denim(c,getWidth(),getHeight(),getResources().getDisplayMetrics().density);
            }
        };
        addView(seam,new LayoutParams(-1,a.dp(36)));
        LinearLayout panel=new LinearLayout(a);
        panel.setBackgroundColor(BLUE);
        panel.setOrientation(VERTICAL);
        panel.setPadding(a.dp(12),0,a.dp(12),a.dp(14));
        addView(panel,new LayoutParams(-1,0,1));
        week=a.row();
        panel.addView(week);
        scroll=new ScrollView(a);
        entries=new LinearLayout(a);
        entries.setOrientation(VERTICAL);
        scroll.addView(entries);
        panel.addView(scroll,new LayoutParams(-1,0,1));
        Button back=a.button("Back to writing",a::closeBook);
        back.setBackground(rounded(Color.WHITE,a.dp(14)));
        panel.addView(back);
        select(selected);
    }

    void select(LocalDate day) {
        LocalDate today=LocalDate.now();
        selected=day.isAfter(today)?today:day;
        month.setText(selected.format(DateTimeFormatter.ofPattern("MMMM yyyy")));
        month.setContentDescription(month.getText()+", return to today");
        LocalDate monday=selected.minusDays(selected.getDayOfWeek().getValue()-1);
        forward.setEnabled(!monday.plusWeeks(1).isAfter(today));
        forward.setAlpha(forward.isEnabled()?1:.35f);
        week.removeAllViews();
        for (int i=0;i<7;i++) {
            LocalDate date=monday.plusDays(i);
            Button b=app.button(date.format(DateTimeFormatter.ofPattern("EEEEE\nd")),()->select(date));
            b.setContentDescription(date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)));
            b.setSelected(selected.equals(date));
            b.setTextColor(b.isSelected()?INK:Color.WHITE);
            b.setPadding(0,app.dp(6),0,app.dp(6));
            b.setEnabled(!date.isAfter(today));
            if (!b.isEnabled()) b.setAlpha(.6f);
            if (b.isSelected()) b.setBackground(rounded(Color.WHITE,app.dp(12)));
            week.addView(b,new LayoutParams(0,-2,1));
        }
        entries.removeAllViews();
        scroll.scrollTo(0,0);
        load();
    }

    final Runnable reload=this::load;
    List<Note> displayed=List.of();

    boolean unchanged(List<Note> next) {
        if (displayed.size()!=next.size() || entries.getChildCount()==0) return false;
        for (int i=0;i<next.size();i++) {
            Note old=displayed.get(i), note=next.get(i);
            if (!old.id.equals(note.id) || !old.state.equals(note.state)) return false;
        }
        return true;
    }
    void load() {
        removeCallbacks(reload);
        LocalDate day=selected;
        disk.execute(()->{
            List<Note> list=app.notes.history(day);
            app.runOnUiThread(()->{
                if (app.book!=this || !selected.equals(day)) return;
                if (unchanged(list)) {
                    if (list.stream().anyMatch(n->QUEUED.equals(n.state)||SENDING.equals(n.state)))
                        postDelayed(reload,3000);
                    return;
                }
                displayed=list;
                entries.removeAllViews();
                if (list.isEmpty()) {
                    TextView empty=app.label("No notes this day",16,PALE);
                    empty.setGravity(Gravity.CENTER);
                    empty.setPadding(0,app.dp(32),0,0);
                    entries.addView(empty);
                }
                boolean pending=false;
                for (Note note:list) {
                    pending |= QUEUED.equals(note.state)||SENDING.equals(note.state);
                    LinearLayout row=new LinearLayout(app);
                    row.setPadding(app.dp(6),app.dp(14),app.dp(6),app.dp(8));
                    String time=Instant.ofEpochMilli(note.updated).atZone(ZoneId.systemDefault())
                        .format(DateTimeFormatter.ofPattern("h:mm a"));
                    row.addView(app.label(time,13,PALE),new LayoutParams(app.dp(79),-2));
                    LinearLayout content=new LinearLayout(app);
                    content.setOrientation(VERTICAL);
                    TextView preview=app.label(note.body,17,Color.WHITE);
                    preview.setMaxLines(4);
                    preview.setEllipsize(TextUtils.TruncateAt.END);
                    content.addView(preview);
                    String state=switch(note.state) {
                        case SENT -> "In Notion ✓";
                        case QUEUED -> "Waiting for network";
                        default -> note.state;
                    };
                    content.addView(app.label(state,14,SENT.equals(note.state)||LOCAL.equals(note.state)?PALE:0xfff9bd74));
                    row.addView(content,new LayoutParams(0,-2,1));
                    row.setOnClickListener(v->app.panels.detail(note));
                    row.setFocusable(true);
                    entries.addView(row);
                }
                if (pending) postDelayed(reload,3000);
            });
        });
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(reload);
        super.onDetachedFromWindow();
    }
}
