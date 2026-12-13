package org.bookorbitlegacy;

import android.graphics.*;
import android.graphics.drawable.Drawable;

/** Monoline glyphs on a 24 unit grid, including on pre-vector Android. */
final class LoginSymbol extends Drawable {
    static final int SERVER=1, USER=2, KEY=3, SHOW=4, HIDE=5, ARROW=6, BOOK=7, BACK=8, DOWNLOAD=9, LIBRARY=10, NEXT=11, SWITCH=12, LOGOUT=13, THEME=14, STATS=15;
    private final int kind, size;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);

    LoginSymbol(int kind,int size,int color) {
        this.kind=kind;
        this.size=size;
        p.setColor(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.8f);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
    }
    @Override public int getIntrinsicWidth() { return size; }
    @Override public int getIntrinsicHeight() { return size; }
    @Override public void setAlpha(int alpha) { p.setAlpha(alpha); }
    @Override public void setColorFilter(ColorFilter filter) { p.setColorFilter(filter); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

    @Override public void draw(Canvas c) {
        Rect b=getBounds();
        c.save(); c.translate(b.left,b.top); c.scale(b.width()/24f,b.height()/24f);
        Path s=new Path();
        switch (kind) {
            case SERVER:
                c.drawCircle(12,12,9,p);
                c.drawOval(new RectF(8,3,16,21),p); c.drawLine(3,12,21,12,p);
                break;
            case USER:
                c.drawCircle(12,8,4,p);
                s.moveTo(4.5f,21); s.cubicTo(4.5f,12,19.5f,12,19.5f,21); break;
            case KEY:
                c.drawRoundRect(new RectF(5,10,19,21),2,2,p);
                s.moveTo(8,10); s.lineTo(8,7); s.cubicTo(8,1,16,1,16,7); s.lineTo(16,10);
                c.drawLine(12,14.5f,12,16.5f,p); break;
            case SHOW: case HIDE:
                s.moveTo(2,12); s.quadTo(12,-2,22,12); s.quadTo(12,26,2,12); s.close();
                c.drawCircle(12,12,3,p);
                if (kind==HIDE) c.drawLine(4,3,20,21,p);
                break;
            case BOOK:
                s.moveTo(12,6); s.quadTo(8,3,2,4); s.lineTo(2,18);
                s.quadTo(8,17,12,20); s.quadTo(16,17,22,18); s.lineTo(22,4);
                s.quadTo(16,3,12,6); s.lineTo(12,20); break;
            case DOWNLOAD:
                c.drawLine(12,3,12,15,p);
                s.moveTo(7,10); s.lineTo(12,15); s.lineTo(17,10);
                s.moveTo(3,15); s.lineTo(3,20); s.lineTo(21,20); s.lineTo(21,15); break;
            case LIBRARY:
                c.drawLine(4,4,4,20,p); c.drawLine(9,4,9,20,p);
                c.drawLine(14,5,20,20,p); c.drawLine(3,8,5,8,p); break;
            case NEXT:
                s.moveTo(9,6); s.lineTo(15,12); s.lineTo(9,18); break;
            case THEME:
                c.drawCircle(12,12,9,p);
                p.setStyle(Paint.Style.FILL);
                c.drawArc(new RectF(3,3,21,21),90,180,true,p);
                p.setStyle(Paint.Style.STROKE);
                break;
            case STATS:
                c.drawLine(3,21,21,21,p);
                c.drawLine(5,16,5,11,p);
                c.drawLine(12,16,12,4,p);
                c.drawLine(19,16,19,8,p);
                break;
            case LOGOUT:
                s.moveTo(11,3); s.lineTo(3,3); s.lineTo(3,21); s.lineTo(11,21);
                c.drawLine(9,12,21,12,p);
                s.moveTo(16,7); s.lineTo(21,12); s.lineTo(16,17); break;
            case SWITCH:
                c.drawLine(4,7,20,7,p); c.drawLine(4,17,20,17,p);
                s.moveTo(16,3); s.lineTo(20,7); s.lineTo(16,11);
                s.moveTo(8,13); s.lineTo(4,17); s.lineTo(8,21); break;
            case BACK: case ARROW:
                if (kind==BACK) c.rotate(180,12,12);
                c.drawLine(4,12,20,12,p);
                s.moveTo(14,6); s.lineTo(20,12); s.lineTo(14,18); break;
            default: break;
        }
        c.drawPath(s,p); c.restore();
    }
}
