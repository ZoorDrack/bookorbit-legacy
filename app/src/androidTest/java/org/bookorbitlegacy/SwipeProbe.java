package org.bookorbitlegacy;

import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.SystemClock;
import android.view.MotionEvent;

/** Exercises the actual ReaderPane on the emulator, midway through a gesture. */
final class SwipeProbe {
    private static void send(ReaderPane pane,long down,int age,int action,float fraction) {
        MotionEvent e=MotionEvent.obtain(down,down+age,action,pane.getWidth()*fraction,pane.getHeight()*.5f,0);
        pane.dispatchTouchEvent(e);
        e.recycle();
    }

    static void check(ReaderPane pane,SharedPreferences prefs,String key,int anchor) {
        String first=pane.text.getText().toString();
        int width=pane.getWidth();
        long t=SystemClock.uptimeMillis();
        send(pane,t,0,MotionEvent.ACTION_DOWN,.55f);
        send(pane,t,60,MotionEvent.ACTION_MOVE,.35f);
        PageTurn turn=pane.turn;
        if (!turn.dragging(1) || Math.abs(turn.shift()+width*.20f)>1)
            throw new AssertionError("Page did not follow initial drag");
        int dim=turn.dim();
        String next=turn.neighbor().toString();
        send(pane,t,120,MotionEvent.ACTION_MOVE,.12f);
        if (next.isEmpty() || !next.contentEquals(turn.neighbor()) || Math.abs(turn.shift()+width*.43f)>1
                || turn.dim()>=dim || turn.dim()<=0 || prefs.getInt(key,-1)!=anchor)
            throw new AssertionError("Preview, dimming or premature commit");
        // Compare blank upper margins on both sides of the actual page edge.
        Bitmap strip=Bitmap.createBitmap(width,4,Bitmap.Config.ARGB_8888);
        pane.draw(new Canvas(strip));
        int front=Color.red(strip.getPixel(width/4,1)), back=Color.red(strip.getPixel(width*3/4,1));
        strip.recycle();
        if (front<=back) throw new AssertionError("Unshaded revealed page");
        send(pane,t,160,MotionEvent.ACTION_MOVE,.8f);
        if (!turn.dragging(-1) || turn.neighbor().length()==0 || Math.abs(turn.shift()-width*.25f)>1)
            throw new AssertionError("Reversed preview");
        send(pane,t,180,MotionEvent.ACTION_CANCEL,.8f);
        if (turn.active() || !first.contentEquals(pane.text.getText()) || prefs.getInt(key,-1)!=anchor)
            throw new AssertionError("Cancelled drag moved the page");

        t=SystemClock.uptimeMillis();
        send(pane,t,0,MotionEvent.ACTION_DOWN,.75f);
        send(pane,t,120,MotionEvent.ACTION_MOVE,.25f);
        send(pane,t,150,MotionEvent.ACTION_UP,.25f);
        if (!next.contentEquals(pane.text.getText()) || prefs.getInt(key,-1)<=anchor)
            throw new AssertionError("Released page differs from preview");
        t=SystemClock.uptimeMillis();
        send(pane,t,0,MotionEvent.ACTION_DOWN,.25f);
        send(pane,t,120,MotionEvent.ACTION_MOVE,.75f);
        send(pane,t,150,MotionEvent.ACTION_UP,.75f);
        if (!first.contentEquals(pane.text.getText()) || prefs.getInt(key,-1)!=anchor)
            throw new AssertionError("Reverse did not restore the anchor");
    }
}
