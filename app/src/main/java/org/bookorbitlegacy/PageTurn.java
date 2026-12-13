package org.bookorbitlegacy;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * Slide the outgoing page over a stationary, dimmed neighbor. The real
 * ScrollView stays in place for touch coordinates and accessibility.
 * Only one extra laid-out text window is used, never a screen-sized bitmap.
 */
final class PageTurn extends FrameLayout {
    private final int paper;
    private final float shadowWidth;
    private final Paint shadow=new Paint();
    private final TextView other;
    private ValueAnimator settle;
    private boolean committed;
    private int direction;
    private float distance;

    PageTurn(Context context,ReaderStyle style) {
        super(context);
        paper=style.paper();
        shadowWidth=14*getResources().getDisplayMetrics().density;
        shadow.setShader(new LinearGradient(0,0,shadowWidth,0,0x50000000,0x00000000,Shader.TileMode.CLAMP));
        other=new TextView(context);
        // KitKat checks LayoutParams when replacing text after the first measure,
        // even on this offscreen view which never gets a parent.
        other.setLayoutParams(new LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.MATCH_PARENT));
        style.applyText(other);
        other.setIncludeFontPadding(false);
    }

    boolean active() { return direction!=0; }
    boolean dragging(int side) { return direction==side && side!=0 && settle==null; }
    float shift() { return distance; }
    CharSequence neighbor() { return other.getText(); }
    int dim() { return Math.round(54*(1-Math.abs(distance)/Math.max(1,getWidth()))); }

    void prepare(int side,CharSequence value) {
        reset();
        direction=side;
        layoutOther(value);
    }

    private void layoutOther(CharSequence value) {
        other.setText(value);
        other.measure(MeasureSpec.makeMeasureSpec(getWidth(),MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(getHeight(),MeasureSpec.EXACTLY));
        other.layout(0,0,getWidth(),getHeight());
    }

    void drag(float dx) {
        distance=Math.max(-getWidth(),Math.min(getWidth(),dx));
        invalidate();
    }

    // The logical page switches once, on release. The spare view takes over
    // the outgoing text from exactly the same position as the final touch.
    void commit(int side,boolean mirrored,CharSequence outgoing) {
        if (!dragging(side)) reset();
        direction=side;
        committed=true;
        layoutOther(outgoing);
        animateTo((mirrored ? side : -side)*getWidth());
    }

    void retract() {
        if (active() && settle==null) animateTo(0);
    }

    private void animateTo(float end) {
        if (getWidth()==0 || Math.abs(end-distance)<1) {
            reset();
            return;
        }
        settle=ValueAnimator.ofFloat(distance,end);
        settle.setDuration(Math.max(65,Math.round(215*Math.abs(end-distance)/getWidth())));
        settle.setInterpolator(new DecelerateInterpolator());
        settle.addUpdateListener(a -> drag((float)a.getAnimatedValue()));
        settle.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                if (settle==animation) {
                    settle=null;
                    reset();
                }
            }
        });
        settle.start();
    }

    void reset() {
        if (!active()) return;
        ValueAnimator old=settle;
        settle=null;
        if (old!=null) old.cancel();
        direction=0;
        distance=0;
        committed=false;
        other.setText("");
        invalidate();
    }

    @Override protected void onDetachedFromWindow() {
        reset();
        super.onDetachedFromWindow();
    }

    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH) {
        super.onSizeChanged(w,h,oldW,oldH);
        reset();
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        if (!active()) {
            super.dispatchDraw(canvas);
            return;
        }
        int width=getWidth(),height=getHeight();
        float edge=distance<0 ? width+distance : distance;
        int save=canvas.save();
        if (distance<0) canvas.clipRect(edge,0,width,height);
        else canvas.clipRect(0,0,edge,height);
        if (committed) super.dispatchDraw(canvas); else other.draw(canvas);
        canvas.drawColor(dim()<<24);
        canvas.translate(edge,0);
        if (distance>=0) canvas.scale(-1,1);
        canvas.drawRect(0,0,shadowWidth,height,shadow);
        canvas.restoreToCount(save);

        save=canvas.save();
        canvas.translate(distance,0);
        canvas.clipRect(0,0,width,height);
        canvas.drawColor(paper);
        if (committed) other.draw(canvas); else super.dispatchDraw(canvas);
        canvas.restoreToCount(save);
    }
}
