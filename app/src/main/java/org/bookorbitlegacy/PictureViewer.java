package org.bookorbitlegacy;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import android.widget.*;

/** Full-screen, bounded pan and zoom. Closing simply removes this overlay. */
final class PictureViewer extends FrameLayout {
    private final Photo photo;
    PictureViewer(Context context,String label,Runnable close) {
        super(context);
        setBackgroundColor(Color.BLACK);
        setFocusableInTouchMode(true);
        photo=new Photo(context);
        photo.setContentDescription(label);
        addView(photo,new LayoutParams(-1,-1));
        Button button=new Button(context);
        button.setAllCaps(false);
        button.setText("Закрыть");
        button.setContentDescription("Закрыть иллюстрацию");
        button.setTextColor(Color.WHITE);
        button.setBackgroundColor(0xbb203c38);
        button.setOnClickListener(v -> close.run());
        float density=getResources().getDisplayMetrics().density;
        addView(button,new LayoutParams(Math.round(108*density),Math.round(48*density),Gravity.TOP|Gravity.RIGHT));
        ProgressBar spinner=new ProgressBar(context);
        addView(spinner,new LayoutParams(-2,-2,Gravity.CENTER));
    }
    void show(Bitmap bitmap) {
        if (getChildCount()>2) removeViewAt(2);
        photo.bitmap=bitmap;
        photo.invalidate();
    }

    boolean ready() { return photo.bitmap!=null; }
    float scaleFactor() { return photo.zoom; }

    private static final class Photo extends View {
        private final ScaleGestureDetector pinch;
        private final GestureDetector gesture;
        private final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
        private final RectF dst=new RectF();
        Bitmap bitmap;
        private float zoom=1, dx, dy;

        Photo(Context context) {
            super(context);
            pinch=new ScaleGestureDetector(context,new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScale(ScaleGestureDetector detector) {
                    scale(zoom*detector.getScaleFactor(),detector.getFocusX(),detector.getFocusY());
                    return true;
                }
            });
            gesture=new GestureDetector(context,new GestureDetector.SimpleOnGestureListener() {
                @Override public boolean onDown(MotionEvent e) { return true; }
                @Override public boolean onDoubleTap(MotionEvent e) { return performClick(); }
                @Override public boolean onScroll(MotionEvent a,MotionEvent b,float x,float y) {
                    if (!pinch.isInProgress() && b.getPointerCount()==1) { dx-=x; dy-=y; invalidate(); }
                    return true;
                }
            });
        }
        private void scale(float target,float x,float y) {
            float next=Math.max(1,Math.min(5,target));
            dx=(dx+getWidth()/2f-x)*next/zoom+x-getWidth()/2f;
            dy=(dy+getHeight()/2f-y)*next/zoom+y-getHeight()/2f;
            zoom=next;
            invalidate();
        }
        @Override public boolean performClick() {
            super.performClick();
            scale(zoom>1 ? 1 : 2.5f,getWidth()/2f,getHeight()/2f);
            return true;
        }
        @Override public boolean onTouchEvent(MotionEvent e) {
            pinch.onTouchEvent(e);
            gesture.onTouchEvent(e);
            return true;
        }
        @Override protected void onDraw(Canvas canvas) {
            if (bitmap==null) return;
            float w=getWidth(), h=getHeight();
            float ratio=Math.min(w/bitmap.getWidth(),h/bitmap.getHeight())*zoom;
            float bw=bitmap.getWidth()*ratio, bh=bitmap.getHeight()*ratio;
            float x=Math.max(0,(bw-w)/2), y=Math.max(0,(bh-h)/2);
            dx=Math.max(-x,Math.min(x,dx));
            dy=Math.max(-y,Math.min(y,dy));
            dst.set((w-bw)/2+dx,(h-bh)/2+dy,(w+bw)/2+dx,(h+bh)/2+dy);
            canvas.drawBitmap(bitmap,null,dst,paint);
        }
    }
}
