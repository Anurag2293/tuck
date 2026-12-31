package dev.anurag.tuck;

import org.json.*;
import java.util.*;

/** Text plus formatting. A formatted line starts with an invisible MARK whose extra is its Block. */
final class Doc {
    static final char MARK='\u2060';
    static final int BOLD=1, ITALIC=2, STRIKE=4, CODE=8;
    static final int HEAD1=1, HEAD2=2, BULLET=3, NUMBER=4, CHECK=5, QUOTE=6, PRE=7, HEAD3=8, HEAD4=9;
    static final int DEEPEST=2;

    static final class Block {
        final int type, indent;
        final boolean done;
        Block(int type,int indent,boolean done) { this.type=type; this.indent=indent; this.done=done; }
        boolean list() { return type>=BULLET && type<=CHECK; }
        boolean heading() { return Doc.heading(type); }
        @Override public boolean equals(Object o) {
            return o instanceof Block b && b.type==type && b.indent==indent && b.done==done;
        }
        @Override public int hashCode() { return type*31+indent*7+(done?1:0); }
    }

    static boolean heading(int type) { return type==HEAD1 || type==HEAD2 || type==HEAD3 || type==HEAD4; }

    static final class Line {
        int start, end, number;
        Block block;
        int head() { return block==null?start:start-1; }
        int type() { return block==null?0:block.type; }
    }

    static final class Run {
        int start, end, flags;
        String link;
    }

    final StringBuilder text;
    byte[] flags;
    Object[] extra;

    Doc(String plain) {
        text=new StringBuilder(plain.replace(""+MARK,""));
        flags=new byte[text.length()];
        extra=new Object[text.length()];
    }

    private Doc(CharSequence raw,byte[] f,Object[] x) { text=new StringBuilder(raw); flags=f; extra=x; }

    static Doc styled(String raw,int flag,Object extra) {
        Doc d=new Doc(raw,new byte[raw.length()],new Object[raw.length()]);
        Arrays.fill(d.flags,(byte)flag);
        Arrays.fill(d.extra,extra);
        return d;
    }

    Doc slice(int from,int to) {
        return new Doc(text.substring(from,to),Arrays.copyOfRange(flags,from,to),Arrays.copyOfRange(extra,from,to));
    }

    Doc copy() { return slice(0,text.length()); }

    int length() { return text.length(); }

    boolean blank() { return body().isBlank(); }

    void splice(int at,int del,Doc in) {
        int tail=text.length()-at-del, add=in.length();
        byte[] f=new byte[at+add+tail];
        Object[] x=new Object[f.length];
        System.arraycopy(flags,0,f,0,at);
        System.arraycopy(extra,0,x,0,at);
        System.arraycopy(in.flags,0,f,at,add);
        System.arraycopy(in.extra,0,x,at,add);
        System.arraycopy(flags,at+del,f,at+add,tail);
        System.arraycopy(extra,at+del,x,at+add,tail);
        text.replace(at,at+del,in.text.toString());
        flags=f;
        extra=x;
    }

    int lineStart(int pos) { return pos==0?0:text.lastIndexOf("\n",pos-1)+1; }

    int lineEnd(int pos) {
        int n=text.indexOf("\n",pos);
        return n<0?text.length():n;
    }

    boolean marked(int i) { return i<text.length() && text.charAt(i)==MARK && extra[i] instanceof Block; }

    Block block(int pos) {
        int s=lineStart(pos);
        return marked(s)?(Block)extra[s]:null;
    }

    String link(int i) { return i>=0 && i<text.length() && extra[i] instanceof String s ? s : null; }

    List<Line> lines() {
        List<Line> list=new ArrayList<>();
        int[] counts=new int[DEEPEST+1];
        for (int s=0;;) {
            Line l=new Line();
            l.end=lineEnd(s);
            if (marked(s)) l.block=(Block)extra[s];
            l.start=l.block==null?s:s+1;
            if (l.block!=null && l.block.list()) {
                int in=l.block.indent;
                Arrays.fill(counts,in+1,counts.length,0);
                counts[in]=l.block.type==NUMBER?counts[in]+1:0;
                l.number=counts[in];
            } else Arrays.fill(counts,0);
            list.add(l);
            if (l.end==text.length()) return list;
            s=l.end+1;
        }
    }

    List<Run> runs(int from,int to) {
        List<Run> list=new ArrayList<>();
        Run r=null;
        for (int i=from;i<to;i++) {
            if (r!=null && r.flags==flags[i] && Objects.equals(r.link,link(i))) { r.end=i+1; continue; }
            r=new Run();
            r.start=i; r.end=i+1; r.flags=flags[i]; r.link=link(i);
            list.add(r);
        }
        return list;
    }

    String body() { return text.toString().replace(""+MARK,""); }

    String marks() {
        try {
            JSONArray blocks=new JSONArray(), spans=new JSONArray();
            int shift=0;
            for (Line l:lines()) {
                if (l.block!=null) {
                    blocks.put(new JSONArray().put(l.head()-shift).put(l.block.type).put(l.block.indent).put(l.block.done?1:0));
                    shift++;
                }
                for (Run r:runs(l.start,l.end)) if (r.flags!=0 || r.link!=null) {
                    JSONArray one=new JSONArray().put(r.start-shift).put(r.end-shift).put(r.flags);
                    if (r.link!=null) one.put(r.link);
                    spans.put(one);
                }
            }
            if (blocks.length()+spans.length()==0) return "";
            return new JSONObject().put("b",blocks).put("s",spans).toString();
        } catch (JSONException e) { throw new IllegalStateException(e); }
    }

    static Doc from(String body,String marks) {
        Doc d=new Doc(body);
        if (marks==null || marks.isEmpty()) return d;
        try {
            JSONObject o=new JSONObject(marks);
            JSONArray spans=o.getJSONArray("s"), blocks=o.getJSONArray("b");
            for (int i=0;i<spans.length();i++) {
                JSONArray one=spans.getJSONArray(i);
                int to=Math.min(one.getInt(1),d.length());
                for (int k=one.getInt(0);k<to;k++) {
                    d.flags[k]=(byte)one.getInt(2);
                    if (one.length()>3) d.extra[k]=one.getString(3);
                }
            }
            for (int i=blocks.length()-1;i>=0;i--) {
                JSONArray one=blocks.getJSONArray(i);
                int at=one.getInt(0);
                if (at<=d.length() && d.lineStart(at)==at)
                    d.splice(at,0,styled(""+MARK,0,new Block(one.getInt(1),one.getInt(2),one.getInt(3)==1)));
            }
            return d;
        } catch (JSONException | IndexOutOfBoundsException e) { return new Doc(body); }
    }

    static String title(String body) {
        String first=body.trim().split("\\n",2)[0];
        return first.substring(0,first.offsetByCodePoints(0,Math.min(80,first.codePointCount(0,first.length()))));
    }

    /** The second thing worth knowing about a note: checklist progress, or the text after the title. */
    String preview() {
        int done=0, all=0;
        StringBuilder rest=new StringBuilder();
        boolean first=true;
        for (Line l:lines()) {
            if (l.type()==CHECK) { all++; if (l.block.done) done++; }
            String s=text.substring(l.start,l.end).trim();
            if (s.isEmpty()) continue;
            if (!first && rest.length()<160) rest.append(rest.length()==0?"":" ").append(s);
            first=false;
        }
        return all>0?done+" of "+all+" done":rest.toString();
    }

    private static String lead(Line l) {
        String pad="  ".repeat(l.block==null?0:l.block.indent);
        return switch (l.type()) {
            case BULLET -> pad+"- ";
            case NUMBER -> pad+l.number+". ";
            case CHECK -> pad+(l.block.done?"[x] ":"[ ] ");
            default -> "";
        };
    }

    String plain() {
        StringBuilder out=new StringBuilder();
        for (Line l:lines()) out.append(out.length()==0 && l.head()==0?"":"\n").append(lead(l)).append(text,l.start,l.end);
        return out.toString();
    }

    String markdown() {
        StringBuilder out=new StringBuilder();
        boolean fence=false;
        for (Line l:lines()) {
            if (l.head()>0) out.append('\n');
            if (fence && l.type()!=PRE) { out.append("```\n"); fence=false; }
            if (l.type()==PRE) {
                if (!fence) out.append("```\n");
                fence=true;
                out.append(text,l.start,l.end);
                continue;
            }
            out.append(switch (l.type()) {
                case HEAD1 -> "# ";
                case HEAD2 -> "## ";
                case HEAD3 -> "### ";
                case HEAD4 -> "#### ";
                case QUOTE -> "> ";
                case CHECK -> "  ".repeat(l.block.indent)+"- "+(l.block.done?"[x] ":"[ ] ");
                default -> lead(l);
            });
            for (Run r:runs(l.start,l.end)) {
                String s=text.substring(r.start,r.end), core=s.strip();
                if (core.isEmpty() || (r.flags==0 && r.link==null)) { out.append(core.isEmpty()?s:escape(s)); continue; }
                int at=s.indexOf(core);
                String tag=((r.flags&STRIKE)!=0?"~~":"")+((r.flags&BOLD)!=0?"**":"")+((r.flags&ITALIC)!=0?"*":"");
                String inner=(r.flags&CODE)!=0?"`"+core+"`":escape(core);
                inner=tag+inner+new StringBuilder(tag).reverse();
                if (r.link!=null) inner="["+inner+"]("+r.link+")";
                out.append(s,0,at).append(inner).append(s.substring(at+core.length()));
            }
        }
        if (fence) out.append("\n```");
        return out.toString();
    }

    private static String escape(String s) { return s.replaceAll("([\\\\`*\\[\\]])","\\\\$1"); }

    int words() {
        String b=body().trim();
        return b.isEmpty()?0:b.split("\\s+").length;
    }
}
