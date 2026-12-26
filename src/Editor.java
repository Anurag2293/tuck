package dev.anurag.tuck;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.text.*;
import android.text.style.*;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.EditText;
import java.util.*;
import static dev.anurag.tuck.Doc.*;

/** Keeps a Doc in step with the text on screen. The Doc is the truth; spans are drawn from it. */
final class Editor extends EditText {
    interface Host {
        void edited();
        void moved();
        void full();
        void open(String url);
    }

    static final int LIMIT=60000;
    final Skin skin;
    final Host host;
    Doc doc=new Doc("");
    int typing;
    private boolean locked;
    String typingLink;
    private boolean busy, mute, raw;
    private int rawFlag, netAt, netDel, caret=-1;
    private Object rawExtra;
    private Doc incoming;
    private String netIns="";

    Editor(Context c,Skin skin,Host host) {
        super(c);
        this.skin=skin;
        this.host=host;
        setBackground(null);
        setTypeface(skin.text);
        setTextColor(skin.ink);
        setHintTextColor(skin.dim);
        setHighlightColor(skin.sel);
        setTextSize(19);
        setLineSpacing(0,1.22f);
        setGravity(Gravity.START|Gravity.TOP);
        setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE
            |InputType.TYPE_TEXT_FLAG_CAP_SENTENCES|InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
        setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI|EditorInfo.IME_FLAG_NO_FULLSCREEN);
        setSaveEnabled(false);
        GradientDrawable cursor=new GradientDrawable();
        cursor.setColor(skin.accent);
        cursor.setSize(skin.dp(2),0);
        setTextCursorDrawable(cursor);
        setFilters(new InputFilter[]{(src,start,end,dest,ds,de)->{
            if (locked && !busy && !mute) return dest.subSequence(ds,de);
            if (busy || mute || dest.length()-(de-ds)+(end-start)<=LIMIT) return null;
            host.full();
            return dest.subSequence(ds,de);
        }});
        addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            public void onTextChanged(CharSequence s,int start,int before,int count) { sync(s,start,before,count); }
            public void afterTextChanged(Editable e) { settleTyping(); }
        });
    }

    private void sync(CharSequence s,int start,int before,int count) {
        if (mute) return;
        if (incoming!=null) { doc.splice(start,before,incoming); return; }
        String now=s.subSequence(start,start+count).toString();
        if (raw) { doc.splice(start,before,styled(now,rawFlag,rawExtra)); return; }
        String old=doc.text.substring(start,start+before);
        int head=0, tail=0, most=Math.min(before,count);
        while (head<most && old.charAt(head)==now.charAt(head)) head++;
        while (tail<most-head && old.charAt(before-1-tail)==now.charAt(count-1-tail)) tail++;
        netAt=start+head;
        netDel=before-head-tail;
        netIns=now.substring(head,count-tail);
        boolean elsewhere=before>0 && caret>=0 && caret!=start+before;
        int near=head>0?netAt-1:netAt;
        doc.splice(netAt,netDel,elsewhere && near<doc.length()?styled(netIns,doc.flags[near],doc.link(near))
            :styled(netIns,typing,typingLink));
    }

    /** Structural edit with an exact style, bypassing the typing rules. */
    private void put(int at,int del,String ins,int flag,Object extra) {
        raw=true;
        rawFlag=flag;
        rawExtra=extra;
        try { getText().replace(at,at+del,ins); } finally { raw=false; }
    }

    private void setBlock(int lineStart,Block b) {
        if (doc.marked(lineStart)) {
            if (b==null) put(lineStart,1,"",0,null);
            else doc.extra[lineStart]=b;
        } else if (b!=null) put(lineStart,0,""+MARK,0,b);
    }

    private void settleTyping() {
        if (busy || mute || doc==null) return;
        busy=true;
        boolean plainKey=netDel==0 && !raw && incoming==null;
        if (plainKey && netIns.equals("\n")) newline(netAt);
        else if (plainKey && netIns.equals(" ")) {
            finish(netIns,netDel);
            shortcut(netAt);
        }
        if (netIns.length()>1 || (plainKey && netIns.isBlank())) linkify(netAt,netAt+netIns.length());
        busy=false;
        finish(netIns,netDel);
        netIns="";
        netDel=0;
    }

    private void newline(int at) {
        int s=doc.lineStart(at);
        if (!doc.marked(s)) return;
        Block b=(Block)doc.extra[s];
        if (at==s+1 && doc.lineEnd(at+1)==at+1) {
            put(at,1,"",0,null);
            setBlock(s,b.indent>0?new Block(b.type,b.indent-1,false):null);
        } else if (b.type>=BULLET) put(at+1,0,""+MARK,typing,new Block(b.type,b.indent,false));
    }

    private void shortcut(int at) {
        int s=doc.lineStart(at);
        if (doc.marked(s) || at-s>3) return;
        int type=switch (doc.text.substring(s,at)) {
            case "-","*" -> BULLET;
            case "1." -> NUMBER;
            case "[]","[ ]" -> CHECK;
            case "#" -> HEAD1;
            case "##" -> HEAD2;
            case ">" -> QUOTE;
            case "```" -> PRE;
            default -> 0;
        };
        if (type!=0) put(s,at+1-s,""+MARK,0,new Block(type,0,false));
    }

    private void linkify(int from,int to) {
        from=Math.min(from,doc.length());
        while (from>0 && !Character.isWhitespace(doc.text.charAt(from-1))) from--;
        to=Math.min(to,doc.length());
        for (int i=from;i<to;) {
            int e=i;
            while (e<doc.length() && !Character.isWhitespace(doc.text.charAt(e))) e++;
            int s=doc.marked(i)?i+1:i;
            if (e>s && doc.link(s)==null) {
                String word=doc.text.substring(s,e).replaceAll("[.,;:!?)]+$","");
                if (word.matches("https?://\\S+\\.\\S+")) Arrays.fill(doc.extra,s,s+word.length(),word);
            }
            i=e+1;
        }
    }

    /** Removes stray marks, redraws, records undo and tells the host. */
    private void finish(String ins,int del) {
        boolean was=busy;
        busy=true;
        for (int i=doc.text.indexOf(""+MARK);i>=0;i=doc.text.indexOf(""+MARK,i)) {
            if (doc.marked(i) && (i==0 || doc.text.charAt(i-1)=='\n')) i++;
            else put(i,1,"",0,null);
        }
        render();
        busy=was;
        if (!was) keepCaretInText();
        caret=getSelectionEnd();
        remember(ins,del);
        host.edited();
        host.moved();
    }

    /** A locked page can be read, copied and searched but not changed. */
    void lock(boolean on) {
        locked=on;
        setShowSoftInputOnFocus(!on);
        setCursorVisible(!on);
    }

    private void change(Runnable edit) {
        if (locked) return;
        busy=true;
        edit.run();
        busy=false;
        finish(null,0);
    }

    // Drawing

    interface Ours {}

    static final class Ink extends MetricAffectingSpan implements Ours {
        final Skin skin;
        final int flags, line;
        final boolean done;
        final String link;
        Ink(Skin skin,int flags,String link,Block b) {
            this.skin=skin; this.flags=flags; this.link=link;
            line=b==null?0:b.type;
            done=b!=null && b.done;
        }
        String key() { return "i"+flags+","+line+","+done+","+link; }
        @Override public void updateMeasureState(TextPaint p) {
            boolean head=line==HEAD1 || line==HEAD2, mono=line==PRE || (flags&CODE)!=0;
            p.setTypeface(Typeface.create(mono?Typeface.MONOSPACE:skin.text,head||(flags&BOLD)!=0?650:400,(flags&ITALIC)!=0));
            if (head) p.setTextSize(p.getTextSize()*(line==HEAD1?1.36f:1.15f));
            if (mono) p.setTextSize(p.getTextSize()*.88f);
        }
        @Override public void updateDrawState(TextPaint p) {
            updateMeasureState(p);
            p.setStrikeThruText(done || (flags&STRIKE)!=0);
            p.setUnderlineText(link!=null);
            if (done || line==QUOTE) p.setColor(skin.dim);
            if ((flags&CODE)!=0 && line!=PRE) p.bgColor=skin.line;
        }
    }

    static final class Para implements LeadingMarginSpan, LineBackgroundSpan, UpdateLayout, Ours {
        final Skin skin;
        final Block b;
        final int number;
        Para(Skin skin,Block b,int number) { this.skin=skin; this.b=b; this.number=number; }
        String key() { return "p"+b.type+","+b.indent+","+b.done+","+number; }
        public int getLeadingMargin(boolean first) {
            return b.list()?skin.dp(30+b.indent*24):b.type==QUOTE?skin.dp(16):b.type==PRE?skin.dp(12):0;
        }
        public void drawLeadingMargin(Canvas c,Paint p,int x,int dir,int top,int base,int bottom,
                CharSequence t,int start,int end,boolean first,Layout layout) {
            if (b.type==QUOTE) {
                Paint bar=new Paint();
                bar.setColor(skin.dim);
                c.drawRect(x,top,x+skin.dp(2),bottom,bar);
            }
            if (!first || !b.list()) return;
            float left=x+skin.dp(b.indent*24), mid=base-p.getTextSize()*.34f, u=skin.dp(1);
            Paint q=new Paint(Paint.ANTI_ALIAS_FLAG);
            q.setColor(skin.dim);
            if (b.type==BULLET) {
                if (b.indent==1) { q.setStyle(Paint.Style.STROKE); q.setStrokeWidth(1.5f*u); }
                c.drawCircle(left+9*u,mid,2.8f*u,q);
            } else if (b.type==NUMBER) {
                q.setTypeface(skin.text);
                q.setTextSize(p.getTextSize()*.92f);
                c.drawText(number+".",left+2*u,base,q);
            } else {
                q.setStyle(Paint.Style.STROKE);
                q.setStrokeWidth(1.7f*u);
                q.setStrokeCap(Paint.Cap.ROUND);
                q.setStrokeJoin(Paint.Join.ROUND);
                float s=8.5f*u, cx=left+10*u;
                c.drawRoundRect(cx-s,mid-s,cx+s,mid+s,5*u,5*u,q);
                if (b.done) {
                    Path tick=new Path();
                    tick.moveTo(cx-4*u,mid+.3f*u);
                    tick.lineTo(cx-1.2f*u,mid+3.2f*u);
                    tick.lineTo(cx+4.2f*u,mid-3.2f*u);
                    c.drawPath(tick,q);
                }
            }
        }
        public void drawBackground(Canvas c,Paint p,int left,int right,int top,int base,int bottom,
                CharSequence t,int start,int end,int line) {
            if (b.type!=PRE) return;
            int was=p.getColor();
            p.setColor(skin.line);
            c.drawRect(left,top,right,bottom,p);
            p.setColor(was);
        }
    }

    private static String key(Object span) { return span instanceof Ink i?i.key():((Para)span).key(); }

    private void render() {
        Editable e=getText();
        Map<String,Object> have=new HashMap<>();
        for (Ours o:e.getSpans(0,e.length(),Ours.class)) {
            Object twin=have.put(e.getSpanStart(o)+":"+e.getSpanEnd(o)+":"+key(o),o);
            if (twin!=null) e.removeSpan(twin);
        }
        Map<Object,int[]> want=new LinkedHashMap<>();
        for (Line l:doc.lines()) {
            if (l.block!=null) want(have,want,new Para(skin,l.block,l.number),l.head(),Math.min(l.end+1,e.length()));
            for (Run r:doc.runs(l.start,l.end))
                if (r.flags!=0 || r.link!=null || l.type()==HEAD1 || l.type()==HEAD2 || l.type()==PRE || l.type()==QUOTE
                    || (l.block!=null && l.block.done)) want(have,want,new Ink(skin,r.flags,r.link,l.block),r.start,r.end);
        }
        for (Object gone:have.values()) e.removeSpan(gone);
        want.forEach((span,at)->e.setSpan(span,at[0],at[1],Spanned.SPAN_EXCLUSIVE_EXCLUSIVE));
        for (CharacterStyle c:e.getSpans(0,e.length(),CharacterStyle.class))
            if ((c instanceof StyleSpan || c instanceof ForegroundColorSpan || c instanceof BackgroundColorSpan
                || c instanceof AbsoluteSizeSpan || c instanceof RelativeSizeSpan || c instanceof TypefaceSpan
                || c instanceof URLSpan || c instanceof StrikethroughSpan || c instanceof ReplacementSpan)
                && (e.getSpanFlags(c)&Spanned.SPAN_COMPOSING)==0 && !(c instanceof Hit)) e.removeSpan(c);
    }

    private static void want(Map<String,Object> have,Map<Object,int[]> want,Object span,int from,int to) {
        if (from<to && have.remove(from+":"+to+":"+key(span))==null) want.put(span,new int[]{from,to});
    }

    // Undo

    private record Past(Doc doc,int caret) {}
    private final ArrayDeque<Past> undo=new ArrayDeque<>(), redo=new ArrayDeque<>();
    private Past present=new Past(new Doc(""),0);
    private long lastEdit;
    private int group, lastKind;

    private void remember(String ins,int del) {
        long now=android.os.SystemClock.uptimeMillis();
        int kind=ins==null?0:del>0 && ins.isEmpty()?2:1;
        boolean same=present.doc.text.compareTo(doc.text)==0 && Arrays.equals(present.doc.flags,doc.flags)
            && Arrays.equals(present.doc.extra,doc.extra);
        if (same) return;
        boolean join=kind!=0 && kind==lastKind && now-lastEdit<1000 && !ins.contains("\n")
            && ins.length()<30 && !(group>20 && ins.isBlank());
        if (!join) {
            undo.push(present);
            group=0;
            int room=2_000_000;
            for (Iterator<Past> i=undo.iterator();i.hasNext();) if ((room-=i.next().doc.length()+100)<0) i.remove();
        }
        redo.clear();
        group++;
        lastKind=kind;
        lastEdit=now;
        present=new Past(doc.copy(),Math.max(0,getSelectionEnd()));
    }

    boolean canUndo() { return !undo.isEmpty(); }
    boolean canRedo() { return !redo.isEmpty(); }
    void undo() { travel(undo,redo); }
    void redo() { travel(redo,undo); }

    private void travel(ArrayDeque<Past> from,ArrayDeque<Past> to) {
        if (from.isEmpty()) return;
        to.push(present);
        present=from.pop();
        lastKind=0;
        show(present.doc.copy(),present.caret);
        host.edited();
        host.moved();
    }

    private void show(Doc next,int at) {
        mute=true;
        Editable e=getText();
        BaseInputConnection.removeComposingSpans(e);
        String old=e.toString(), now=next.text.toString();
        int head=0, tail=0, most=Math.min(old.length(),now.length());
        while (head<most && old.charAt(head)==now.charAt(head)) head++;
        while (tail<most-head && old.charAt(old.length()-1-tail)==now.charAt(now.length()-1-tail)) tail++;
        e.replace(head,old.length()-tail,now,head,now.length()-tail);
        doc=next;
        render();
        mute=false;
        setSelection(Math.min(at,length()));
        keepCaretInText();
        retype();
        caret=getSelectionEnd();
        getContext().getSystemService(InputMethodManager.class).restartInput(this);
    }

    void load(Doc next,int at) {
        undo.clear();
        redo.clear();
        lastKind=0;
        show(next,at);
        present=new Past(doc.copy(),at);
        scrollTo(0,0);
        host.moved();
    }

    // Caret and typing style

    @Override protected void onSelectionChanged(int s,int e) {
        super.onSelectionChanged(s,e);
        if (doc==null || busy || mute || doc.length()!=length()) return;
        if (!keepCaretInText()) {
            retype();
            caret=e;
            host.moved();
        }
    }

    private boolean keepCaretInText() {
        int s=getSelectionStart(), e=getSelectionEnd();
        if (s<0) return false;
        if (s>e) { int t=s; s=e; e=t; }
        if (!doc.marked(s)) return false;
        if (s==e) setSelection(caret==s+1 && s>0?s-1:s+1);
        else if (e<=doc.lineEnd(s)) setSelection(s+1,e);
        else return false;
        return true;
    }

    private void retype() {
        int p=getSelectionStart();
        if (p<0 || p>doc.length()) return;
        int s=doc.lineStart(p);
        if (doc.marked(s)) s++;
        int from=p>s?p-1:p<doc.lineEnd(p)?p:doc.lineStart(p)-1;
        typing=from>=0 && from<doc.length()?doc.flags[from]:0;
        typingLink=p>0 && doc.link(p-1)!=null && Objects.equals(doc.link(p-1),doc.link(p))?doc.link(p):null;
    }

    int from() { return Math.max(0,Math.min(getSelectionStart(),getSelectionEnd())); }
    int to() { return Math.max(0,Math.max(getSelectionStart(),getSelectionEnd())); }

    int flagsNow() {
        if (from()==to()) return typing;
        int all=15;
        boolean any=false;
        for (int i=from();i<to();i++) if (doc.text.charAt(i)!=MARK && doc.text.charAt(i)!='\n') { all&=doc.flags[i]; any=true; }
        return any?all:0;
    }

    int blockNow() {
        Block b=doc.block(from());
        return b==null?0:b.type;
    }

    // Formatting commands

    void inline(int flag) {
        if (from()==to()) { typing^=flag; host.moved(); return; }
        boolean on=(flagsNow()&flag)==0;
        change(()->{
            for (int i=from();i<to();i++) doc.flags[i]=(byte)(on?doc.flags[i]|flag:doc.flags[i]&~flag);
        });
    }

    private List<Line> selectedLines() {
        List<Line> list=new ArrayList<>();
        for (Line l:doc.lines()) if (l.end>=from() && l.head()<=to()) list.add(0,l);
        return list;
    }

    void block(int type) {
        List<Line> lines=selectedLines();
        boolean off=lines.stream().allMatch(l->l.type()==type);
        change(()->lines.forEach(l->setBlock(l.head(),off?null:
            new Block(type,l.block!=null && l.block.list() && type>=BULLET && type<=CHECK?l.block.indent:0,false))));
    }

    void heading() { block(blockNow()==HEAD1?HEAD2:blockNow()==HEAD2?HEAD2:HEAD1); }

    void code() {
        if (from()<to() && doc.text.substring(from(),to()).indexOf('\n')<0) inline(CODE);
        else block(PRE);
    }

    void indent(int by) {
        change(()->selectedLines().forEach(l->{
            if (l.block!=null && l.block.list())
                setBlock(l.head(),new Block(l.block.type,Math.max(0,Math.min(DEEPEST,l.block.indent+by)),l.block.done));
        }));
    }

    String linkNow() {
        String at=doc.link(from());
        return at!=null?at:doc.link(from()-1);
    }

    void link(String url) {
        int s=from(), e=to();
        String was=linkNow();
        if (s==e && was!=null) {
            while (s>0 && was.equals(doc.link(s-1))) s--;
            while (was.equals(doc.link(e))) e++;
        }
        int a=s, b=e;
        change(()->{
            if (a==b && url!=null) put(a,0,url,typing,url);
            else for (int i=a;i<b;i++) if (doc.text.charAt(i)!=MARK && doc.text.charAt(i)!='\n') doc.extra[i]=url;
        });
    }

    // Find and replace

    static final class Hit extends BackgroundColorSpan {
        Hit(int color) { super(color); }
    }

    List<Integer> hits=List.of();
    int hit;

    void find(String q,int near) {
        List<Integer> list=new ArrayList<>();
        String t=doc.text.toString();
        if (!q.isEmpty()) for (int i=0;i+q.length()<=t.length();) {
            if (t.regionMatches(true,i,q,0,q.length())) { list.add(i); i+=q.length(); } else i++;
        }
        hits=list;
        hit=0;
        while (hit<list.size()-1 && list.get(hit)<near) hit++;
        paintHits(q.length());
    }

    void step(int by,int size) {
        if (hits.isEmpty()) return;
        hit=(hit+by+hits.size())%hits.size();
        paintHits(size);
    }

    private void paintHits(int size) {
        Editable e=getText();
        for (Hit h:e.getSpans(0,e.length(),Hit.class)) e.removeSpan(h);
        for (int i=0;i<hits.size();i++)
            e.setSpan(new Hit(i==hit?skin.hit:skin.sel),hits.get(i),hits.get(i)+size,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (!hits.isEmpty()) bringPointIntoView(hits.get(hit));
    }

    void replace(int size,String with,boolean all) {
        if (hits.isEmpty()) return;
        int count=all?hits.size():1;
        if (doc.length()+count*(with.length()-size)>LIMIT) { host.full(); return; }
        List<Integer> spots=all?hits:List.of(hits.get(hit));
        change(()->{
            for (int i=spots.size()-1;i>=0;i--) {
                int at=spots.get(i);
                put(at,size,with,doc.flags[at],doc.link(at));
            }
        });
    }

    // Clipboard. Copying inside Tuck keeps formatting; other apps get readable plain text.

    private static Doc clip;
    private static String clipText;

    @Override public boolean onTextContextMenuItem(int id) {
        if (id==android.R.id.undo) { undo(); return true; }
        if (id==android.R.id.redo) { redo(); return true; }
        ClipboardManager board=getContext().getSystemService(ClipboardManager.class);
        if ((id==android.R.id.copy || id==android.R.id.cut) && from()<to()) {
            Doc part=doc.slice(from(),to());
            boolean done=super.onTextContextMenuItem(id);
            clip=part;
            clipText=part.plain();
            board.setPrimaryClip(ClipData.newPlainText("Note",clipText));
            return done;
        }
        if (id==android.R.id.paste || id==android.R.id.pasteAsPlainText) {
            ClipData data=board.getPrimaryClip();
            if (data==null || data.getItemCount()==0) return true;
            CharSequence cs=data.getItemAt(0).coerceToStyledText(getContext());
            if (cs==null) return true;
            boolean rich=id==android.R.id.paste;
            paste(rich && clip!=null && cs.toString().equals(clipText)?clip.copy():read(cs,rich));
            return true;
        }
        return super.onTextContextMenuItem(id);
    }

    private Doc read(CharSequence cs,boolean rich) {
        String s=cs.toString().replace(MARK,' ').replace('\r',' ');
        Doc d=styled(s,rich?0:typing,null);
        if (rich && cs instanceof Spanned sp) for (Object o:sp.getSpans(0,s.length(),Object.class)) {
            int flag=o instanceof StyleSpan st?((st.getStyle()&Typeface.BOLD)!=0?BOLD:0)|((st.getStyle()&Typeface.ITALIC)!=0?ITALIC:0)
                :o instanceof StrikethroughSpan?STRIKE:0;
            String url=o instanceof URLSpan u?u.getURL():null;
            for (int i=sp.getSpanStart(o);i<sp.getSpanEnd(o);i++) {
                d.flags[i]|=flag;
                if (url!=null && s.charAt(i)!='\n') d.extra[i]=url;
            }
        }
        return d;
    }

    private void paste(Doc in) {
        int s=from(), e=to();
        if (doc.length()-(e-s)+in.length()>LIMIT) { host.full(); return; }
        change(()->{
            incoming=in;
            try { getText().replace(s,e,in.text.toString()); } finally { incoming=null; }
            linkify(s,s+in.length());
        });
    }

    @Override public boolean onKeyShortcut(int code,KeyEvent e) {
        if (e.isCtrlPressed()) switch (code) {
            case KeyEvent.KEYCODE_Z: if (e.isShiftPressed()) redo(); else undo(); return true;
            case KeyEvent.KEYCODE_Y: redo(); return true;
            case KeyEvent.KEYCODE_B: inline(BOLD); return true;
            case KeyEvent.KEYCODE_I: inline(ITALIC); return true;
        }
        return super.onKeyShortcut(code,e);
    }

    /** Keyboards look for a line start to capitalize, so hide the mark from that question. */
    @Override public InputConnection onCreateInputConnection(EditorInfo info) {
        InputConnection base=super.onCreateInputConnection(info);
        if (base==null) return null;
        info.initialCapsMode=caps(getInputType());
        return new InputConnectionWrapper(base,false) {
            @Override public int getCursorCapsMode(int modes) { return caps(modes); }
        };
    }

    private int caps(int modes) {
        int at=from();
        return TextUtils.getCapsMode(doc.text,at>0 && doc.marked(at-1)?at-1:at,modes);
    }

    // Taps on checkboxes, and on links while only reading

    private int box=-1;
    private float downX, downY;
    private boolean reading;

    private int boxAt(MotionEvent e) {
        Layout l=getLayout();
        if (l==null || length()==0) return -1;
        int y=(int)e.getY()-getTotalPaddingTop()+getScrollY();
        if (y<0 || y>l.getHeight()) return -1;
        int s=doc.lineStart(l.getLineStart(l.getLineForVertical(y)));
        Block b=doc.marked(s)?(Block)doc.extra[s]:null;
        return b!=null && b.type==CHECK && e.getX()-getTotalPaddingLeft()<skin.dp(28+b.indent*24)?s:-1;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int act=e.getActionMasked();
        if (act==MotionEvent.ACTION_DOWN) {
            downX=e.getX();
            downY=e.getY();
            reading=!hasFocus();
            box=boxAt(e);
            if (box>=0) return true;
        }
        boolean still=Math.hypot(e.getX()-downX,e.getY()-downY)<skin.dp(12);
        if (box>=0) {
            if (act==MotionEvent.ACTION_UP && still && doc.marked(box)) {
                int at=box;
                Block b=(Block)doc.extra[at];
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                change(()->setBlock(at,new Block(b.type,b.indent,!b.done)));
            }
            if (act==MotionEvent.ACTION_UP || act==MotionEvent.ACTION_CANCEL) box=-1;
            return true;
        }
        if (act==MotionEvent.ACTION_UP && reading && still && e.getEventTime()-e.getDownTime()<ViewConfiguration.getLongPressTimeout()) {
            String url=doc.link(getOffsetForPosition(e.getX(),e.getY()));
            if (url!=null) {
                e.setAction(MotionEvent.ACTION_CANCEL);
                super.onTouchEvent(e);
                host.open(url);
                return true;
            }
        }
        return super.onTouchEvent(e);
    }
}
