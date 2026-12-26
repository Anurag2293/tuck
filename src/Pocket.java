package dev.anurag.tuck;

import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import static android.view.ViewGroup.LayoutParams.*;

final class Pocket {
    static final int BLUE=0xff27426b, INK=0xff14233a, SKY=0xffc9d6e6, MUTED=0xff4d5d75;
    final MainActivity app;
    final Button count;
    final TextView date, time;
    final LinearLayout layout, paper;

    static GradientDrawable rounded(int color,int radius) {
        GradientDrawable shape=new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(radius);
        return shape;
    }

    static void denim(Canvas canvas,int width,int height,float scale) {
        Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(BLUE);
        Path path=new Path();
        path.moveTo(0,0);
        path.quadTo(width/2f,34*scale,width,0);
        Path fill=new Path(path);
        fill.lineTo(width,height);
        fill.lineTo(0,height);
        canvas.drawPath(fill,paint);
        paint.setColor(0xfff3a64c);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2*scale);
        paint.setPathEffect(new DashPathEffect(new float[]{7*scale,5*scale},0));
        path.offset(0,8*scale);
        canvas.drawPath(path,paint);
    }

    Pocket(MainActivity a) {
        app=a;
        layout=new LinearLayout(a);
        layout.setOrientation(LinearLayout.VERTICAL);
        LinearLayout top=a.row();
        top.setPadding(a.dp(8),0,a.dp(8),0);
        top.addView(a.button("Notion",a.panels::settings));
        top.addView(a.status,new LinearLayout.LayoutParams(0,-2,1));
        count=a.button("0 today",a::openBook);
        top.addView(count);
        layout.addView(top);
        FrameLayout stack=new FrameLayout(a);
        layout.addView(stack,new LinearLayout.LayoutParams(-1,0,1));
        for (int i=0;i<2;i++) {
            View edge=new View(a);
            edge.setBackground(rounded(i==0?0xffe3eaf3:0xffeff3f8,a.dp(10)));
            FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,a.dp(50));
            lp.setMargins(a.dp(30-i*7),a.dp(i*9),a.dp(30-i*7),0);
            stack.addView(edge,lp);
        }
        paper=new LinearLayout(a) {
            float x,y;
            boolean eligible;
            @Override public boolean onInterceptTouchEvent(MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        x=e.getX(); y=e.getY();
                        eligible=a.editor.getScrollY()<=0 && !a.editor.canScrollVertically(-1)
                            && !a.editor.hasSelection();
                        break;
                    case MotionEvent.ACTION_POINTER_DOWN: eligible=false; break;
                    case MotionEvent.ACTION_MOVE:
                        float dy=e.getY()-y;
                        if (dy < -a.dp(8) || Math.abs(e.getX()-x)>a.dp(24)
                            || e.getEventTime()-e.getDownTime()>ViewConfiguration.getLongPressTimeout()
                            || a.editor.getScrollY()>0) eligible=false;
                        if (eligible && dy>a.dp(14) && dy>Math.abs(e.getX()-x)*1.5f) return true;
                }
                return false;
            }
            @Override public boolean onTouchEvent(MotionEvent e) {
                if (e.getActionMasked()==MotionEvent.ACTION_DOWN) onInterceptTouchEvent(e);
                float dy=e.getY()-y+getTranslationY();
                if (e.getActionMasked()==MotionEvent.ACTION_MOVE && eligible)
                    setTranslationY(Math.min(a.dp(110),Math.max(0,dy*.65f)));
                if (e.getActionMasked()==MotionEvent.ACTION_POINTER_DOWN) eligible=false;
                if (e.getActionMasked()==MotionEvent.ACTION_UP || e.getActionMasked()==MotionEvent.ACTION_CANCEL) {
                    boolean tuck=eligible && dy>=a.dp(74) && dy>Math.abs(e.getX()-x)*1.5f
                        && e.getActionMasked()==MotionEvent.ACTION_UP;
                    eligible=false;
                    animate().translationY(0).setDuration(160).start();
                    if (tuck) a.submit();
                }
                return true;
            }
        };
        paper.setOrientation(LinearLayout.VERTICAL);
        paper.setBackground(rounded(Color.WHITE,a.dp(10)));
        paper.setPadding(a.dp(18),a.dp(13),a.dp(18),a.dp(20));
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,-1);
        lp.setMargins(a.dp(16),a.dp(18),a.dp(16),a.dp(56));
        stack.addView(paper,lp);
        LinearLayout stamp=a.row();
        date=a.label("",14,MUTED);
        time=a.label("",14,MUTED);
        stamp.addView(date,new LinearLayout.LayoutParams(0,-2,1));
        stamp.addView(time);
        paper.addView(stamp);
        paper.addView(a.editor,new LinearLayout.LayoutParams(-1,0,1));
        Button lip=new Button(a) {
            float x,y;
            boolean moved;
            @Override protected void onDraw(Canvas c) {
                denim(c,getWidth(),getHeight(),getResources().getDisplayMetrics().density);
                super.onDraw(c);
            }
            @Override public boolean onTouchEvent(MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        x=e.getX(); y=e.getY(); moved=false; setPressed(true); break;
                    case MotionEvent.ACTION_MOVE:
                        if (Math.hypot(e.getX()-x,e.getY()-y)>a.dp(14)) moved=true;
                        break;
                    case MotionEvent.ACTION_UP:
                        setPressed(false);
                        if (y-e.getY()>a.dp(40) && y-e.getY()>Math.abs(x-e.getX())) a.openBook();
                        else if (!moved) performClick();
                        break;
                    case MotionEvent.ACTION_CANCEL: setPressed(false);
                }
                return true;
            }
        };
        lip.setBackground(null);
        lip.setPadding(0,a.dp(30),0,0);
        lip.setTextColor(Color.WHITE);
        lip.setTextSize(16);
        lip.setAllCaps(false);
        lip.setText("Tuck away");
        lip.setOnClickListener(v->a.submit());
        a.save=lip;
        stack.addView(lip,new FrameLayout.LayoutParams(MATCH_PARENT,a.dp(76),Gravity.BOTTOM));
    }

    void stamp() {
        LocalDateTime now=LocalDateTime.now();
        date.setText(now.format(DateTimeFormatter.ofPattern("EEE d MMM")));
        time.setText(now.format(DateTimeFormatter.ofPattern("h:mm a")));
    }
}
