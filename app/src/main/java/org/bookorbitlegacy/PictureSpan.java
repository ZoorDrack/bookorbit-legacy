package org.bookorbitlegacy;

import android.graphics.*;
import android.text.TextUtils;
import android.text.TextPaint;
import android.text.style.ReplacementSpan;

/** The image rectangle is fixed before bitmap decoding. No asynchronous relayout. */
final class PictureSpan extends ReplacementSpan {
    final Fb2Pictures.Item item;
    boolean drawn;
    final RectF bounds=new RectF();
    private final int width,height;
    private final PictureCache cache;
    private final Paint brush=new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

    PictureSpan(Fb2Pictures.Item item, PictureCache cache,int space,int page,int em) {
        this.item=item;
        this.cache=cache;
        Fb2Pictures.Resource r=item.resource;
        int maxH=Math.max(1,Math.min((int)(page*.46f),item.inline ? 2*em : page));
        int maxW=item.inline ? Math.min(space,4*em) : space;
        if (r.width>0 && r.height>0) {
            float scale=Math.min(maxW/(float)r.width,maxH/(float)r.height);
            width=Math.max(1,Math.round(r.width*scale));
            height=Math.max(1,Math.round(r.height*scale));
        } else {
            width=maxW;
            height=Math.min(maxH,em*2);
        }
    }

    @Override public int getSize(Paint paint,CharSequence text,int start,int end,Paint.FontMetricsInt fm) {
        if (fm!=null) {
            if (item.inline) paint.getFontMetricsInt(fm);
            else fm.ascent=fm.descent=fm.top=fm.bottom=0;
            fm.top=Math.min(fm.top,-height);
            fm.ascent=Math.min(fm.ascent,-height);
        }
        return width;
    }

    @Override public void draw(Canvas canvas,CharSequence text,int start,int end,float x,int top,int y,int bottom,Paint paint) {
        bounds.set(x,y-height,x+width,y);
        if (!canvas.getClipBounds().intersects((int)x,y-height,(int)x+width,y)) return;
        Bitmap image=cache.preview(item.resource,width*height);
        drawn=image!=null;
        if (drawn) {
            canvas.drawBitmap(image,null,bounds,brush);
            return;
        }
        brush.setColor(paint.getColor());
        brush.setAlpha(25);
        canvas.drawRect(bounds,brush);
        TextPaint label=new TextPaint(paint);
        label.setTextSize(Math.min(height*.65f,paint.getTextSize()*.78f));
        label.setTextAlign(Paint.Align.CENTER);
        String caption=cache.available(item.resource) ? "Загрузка…" : item.resource.deferred ?
                "Загрузить иллюстрацию" : "Иллюстрация".equals(item.alt) ? "Иллюстрация недоступна" : item.alt;
        canvas.drawText(TextUtils.ellipsize(caption,label,width,TextUtils.TruncateAt.END).toString(),
                bounds.centerX(),bounds.centerY()-(label.descent()+label.ascent())/2,label);
        brush.setAlpha(255);
    }
}
