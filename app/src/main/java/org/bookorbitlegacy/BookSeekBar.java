package org.bookorbitlegacy;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.ColorDrawable;
import android.widget.SeekBar;

/** Keep native touch, keyboard and accessibility. Paint all parts in the same coordinates. */
class BookSeekBar extends SeekBar {
    private final Paint brush=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private final int fill, rail;
    static final int BLUE=0xff70d5ff;
    static final int TRACK=0xff617773;

    BookSeekBar(Context context,int inset) {
        this(context,inset,BLUE,TRACK);
    }

    BookSeekBar(Context context,int inset,int fill,int rail) {
        super(context);
        this.fill=fill;
        this.rail=rail;
        density=getResources().getDisplayMetrics().density;
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
        setBackground(null);
        setProgressDrawable(new ColorDrawable(Color.TRANSPARENT));
        setThumb(null);
        setThumbOffset(0);
        setPadding(inset,0,inset,0);
        brush.setStrokeWidth(3*density);
        brush.setStrokeCap(Paint.Cap.ROUND);
    }

    @Override protected synchronized void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float start=getPaddingLeft(), end=getWidth()-getPaddingRight();
        float y=getHeight()*.5f;
        float x=start+(end-start)*(getProgress()/(float)Math.max(1,getMax()));
        brush.setColor(rail);
        canvas.drawLine(start,y,end,y,brush);
        brush.setColor(fill);
        canvas.drawLine(start,y,x,y,brush);
        if (isPressed() || isFocused()) {
            brush.setColor(0x44000000 | (fill & 0x00ffffff));
            canvas.drawCircle(x,y,15*density,brush);
            brush.setColor(fill);
        }
        canvas.drawCircle(x,y,(isPressed() ? 9 : 7)*density,brush);
    }
}
