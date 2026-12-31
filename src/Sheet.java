package dev.anurag.tuck;

import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;

/** A menu that rises from the bottom edge. */
final class Sheet {
    private final Skin skin;
    private final Dialog dialog;
    private final LinearLayout rows;

    Sheet(Skin s,String title,String note) {
        skin=s;
        dialog=new Dialog(s.app);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        rows=s.column();
        rows.setPadding(0,s.dp(14),0,s.dp(10));
        if (title!=null) head(title,17,s.ink,note==null?10:0).setTypeface(Skin.bold());
        if (note!=null) head(note,14,s.dim,10);
    }

    private TextView head(String text,float size,int color,int below) {
        TextView v=skin.label(text,size,color);
        v.setPadding(skin.dp(24),skin.dp(3),skin.dp(24),skin.dp(below));
        rows.addView(v);
        return v;
    }

    Sheet row(int icon,String name,Runnable tap) { return row(icon,name,skin.ink,tap); }

    Sheet row(int icon,String name,int color,Runnable tap) {
        LinearLayout r=skin.row();
        r.setPadding(skin.dp(24),0,skin.dp(24),0);
        r.setMinimumHeight(skin.dp(52));
        ImageView i=new ImageView(skin.app);
        i.setImageResource(icon);
        i.setImageTintList(ColorStateList.valueOf(color));
        r.addView(i,new LinearLayout.LayoutParams(skin.dp(22),skin.dp(22)));
        TextView t=skin.label(name,16.5f,color);
        t.setPadding(skin.dp(18),0,0,0);
        r.addView(t,new LinearLayout.LayoutParams(0,-2,1));
        r.setBackground(skin.press(null,0));
        r.setOnClickListener(v->{ dialog.dismiss(); tap.run(); });
        rows.addView(r);
        return this;
    }

    void show() {
        ScrollView scroll=new ScrollView(skin.app);
        scroll.addView(rows);
        dialog.setContentView(scroll);
        Window w=dialog.getWindow();
        GradientDrawable back=new GradientDrawable();
        back.setColor(skin.raised);
        float r=skin.dp(22);
        back.setCornerRadii(new float[]{r,r,r,r,0,0,0,0});
        w.setBackgroundDrawable(back);
        w.setGravity(Gravity.BOTTOM);
        w.setLayout(-1,-2);
        w.setDimAmount(.32f);
        w.setWindowAnimations(android.R.style.Animation_InputMethod);
        w.setDecorFitsSystemWindows(false);
        w.setNavigationBarColor(0);
        w.setNavigationBarContrastEnforced(false);
        scroll.setOnApplyWindowInsetsListener((v,in)->{
            v.setPadding(0,0,0,in.getInsets(WindowInsets.Type.navigationBars()).bottom);
            return in;
        });
        dialog.show();
    }
}
