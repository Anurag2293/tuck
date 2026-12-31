package dev.anurag.tuck;

import android.app.*;
import android.content.res.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.graphics.fonts.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;

/** Colors, type and small view builders. */
final class Skin {
    final Activity app;
    final int bg, ink, dim, line, sel, hit, accent, raised;
    static Typeface text;

    Skin(Activity a) {
        app=a;
        bg=a.getColor(R.color.bg); ink=a.getColor(R.color.ink); dim=a.getColor(R.color.dim);
        line=a.getColor(R.color.line); sel=a.getColor(R.color.sel); hit=a.getColor(R.color.hit);
        accent=a.getColor(R.color.accent); raised=a.getColor(R.color.raised);
        if (text==null) text=face(a.getResources());
    }

    private static Typeface face(Resources r) {
        try {
            FontFamily.Builder family=null;
            for (int weight:new int[]{400,650}) for (int slant=0;slant<2;slant++) {
                Font f=new Font.Builder(r,slant==0?R.font.hanken:R.font.hanken_italic)
                    .setFontVariationSettings("'wght' "+weight).setWeight(weight).setSlant(slant).build();
                if (family==null) family=new FontFamily.Builder(f); else family.addFont(f);
            }
            return new Typeface.CustomFallbackBuilder(family.build()).setSystemFallback("sans-serif").build();
        } catch (java.io.IOException e) { return Typeface.SANS_SERIF; }
    }

    static Typeface bold() { return Typeface.create(text,650,false); }

    int dp(float v) { return Math.round(app.getResources().getDisplayMetrics().density*v); }

    TextView label(String s,float size,int color) {
        TextView v=new TextView(app);
        v.setText(s);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setTypeface(text);
        return v;
    }

    TextView oneLine(String s,float size,int color) {
        TextView v=label(s,size,color);
        v.setSingleLine();
        v.setEllipsize(TextUtils.TruncateAt.END);
        return v;
    }

    GradientDrawable round(int color,float radius) {
        GradientDrawable d=new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }

    Drawable press(Drawable under,float radius) {
        return new RippleDrawable(ColorStateList.valueOf(ink&0xffffff|0x22000000),under,round(Color.WHITE,radius));
    }

    ImageButton icon(int res,String name,int color,Runnable tap) {
        ImageButton b=new ImageButton(app);
        b.setImageResource(res);
        b.setImageTintList(ColorStateList.valueOf(color));
        b.setContentDescription(name);
        b.setTooltipText(name);
        b.setBackground(press(null,24));
        b.setPadding(0,0,0,0);
        b.setOnClickListener(v->tap.run());
        b.setFocusable(false);
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(48),dp(48)));
        return b;
    }

    TextView pill(String s,int iconRes,Runnable tap) {
        TextView v=label(s,16,bg);
        v.setTypeface(bold());
        v.setGravity(Gravity.CENTER);
        v.setPadding(dp(18),0,dp(iconRes==0?18:14),0);
        v.setBackground(press(round(ink,24),24));
        if (iconRes!=0) {
            Drawable d=app.getDrawable(iconRes);
            d.setTint(bg);
            d.setBounds(0,0,dp(18),dp(18));
            v.setCompoundDrawablesRelative(null,null,d,null);
            v.setCompoundDrawablePadding(dp(5));
        }
        v.setOnClickListener(x->tap.run());
        return v;
    }

    EditText field(String hint) {
        EditText e=new EditText(app);
        e.setHint(hint);
        e.setSingleLine();
        e.setTypeface(text);
        e.setTextSize(16);
        e.setTextColor(ink);
        e.setHintTextColor(dim);
        e.setHighlightColor(sel);
        e.setBackground(null);
        e.setPadding(0,0,0,0);
        e.setSaveEnabled(false);
        return e;
    }

    LinearLayout row() {
        LinearLayout l=new LinearLayout(app);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    LinearLayout column() {
        LinearLayout l=new LinearLayout(app);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }
}
