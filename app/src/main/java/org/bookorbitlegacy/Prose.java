package org.bookorbitlegacy;

import android.text.Layout;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.style.ScaleXSpan;
import android.widget.TextView;

/** Justify only ordinary inter-word spaces. Keep Android's native wrapping and hit testing. */
final class Prose {
    private Prose() {}

    private static Layout layout(TextView view,CharSequence value,int width) {
        return new StaticLayout(value,new TextPaint(view.getPaint()),width,Layout.Alignment.ALIGN_NORMAL,
                view.getLineSpacingMultiplier(),view.getLineSpacingExtra(),view.getIncludeFontPadding());
    }

    static CharSequence align(TextView view,CharSequence value,int viewport,boolean continues) {
        int width=viewport-view.getPaddingLeft()-view.getPaddingRight();
        if (width<=0 || value.length()==0) return value;
        Layout natural=layout(view,value,width);
        SpannableString aligned=null;
        TextPaint probe=null;
        float[] advance=new float[1];
        view.getPaint().getTextWidths(" ",advance);
        float space=advance[0];
        if (space<=0) return value;
        for (int line=0;line<natural.getLineCount();line++) {
            int from=natural.getLineStart(line), to=natural.getLineEnd(line);
            if (from==to || value.charAt(to-1)=='\n' || (to==value.length() && !continues)
                    || natural.getParagraphAlignment(line)!=Layout.Alignment.ALIGN_NORMAL
                    || natural.getParagraphDirection(line)!=Layout.DIR_LEFT_TO_RIGHT
                    || natural.getLineContainsTab(line)) continue;
            int end=to;
            while (end>from && value.charAt(end-1)==' ') end--;
            if (end<=from) continue;
            float right=end<to ? natural.getPrimaryHorizontal(end) : natural.getLineRight(line);
            int spare=(int)Math.floor(width-right);
            if (spare<1) continue;
            int gaps=0;
            for (int i=from+1;i<end;i++) if (gap(value,i)) gaps++;
            // Even a single gap can take all the spare width between two long words.
            if (gaps==0) continue;
            if (aligned==null) aligned=new SpannableString(value);
            int used=0, count=0;
            for (int i=from+1;i<end;i++) {
                if (!gap(value,i)) continue;
                int next=Math.round(spare*(++count/(float)gaps));
                int extra=next-used;
                used=next;
                if (extra==0) continue;
                float target=space+extra, scale=target/space;
                // Large factors magnify font rounding. Check the scaled advance before reflow.
                if (extra>space) {
                    if (probe==null) probe=new TextPaint(view.getPaint());
                    probe.setTextScaleX(view.getPaint().getTextScaleX()*scale);
                    probe.getTextWidths(" ",advance);
                    if (advance[0]>0 && (advance[0]>target || advance[0]<target-1))
                        scale*=(target-.5f)/advance[0];
                }
                aligned.setSpan(new ScaleXSpan(scale),i,i+1,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        if (aligned==null) return value;

        // Some fonts round scaled advances up. Never let stretching move a word to another page.
        Layout check=layout(view,aligned,width);
        int removed=0;
        for (int line=0;line<natural.getLineCount();line++) {
            int from=natural.getLineStart(line), to=natural.getLineEnd(line);
            int at=check.getLineForOffset(from);
            if (check.getLineStart(at)==from && check.getLineEnd(at)==to) continue;
            for (ScaleXSpan span:aligned.getSpans(from,to,ScaleXSpan.class)) {
                aligned.removeSpan(span);
                removed++;
            }
        }
        if (removed!=0) check=layout(view,aligned,width);
        if (check.getLineCount()!=natural.getLineCount() || check.getHeight()!=natural.getHeight()) return value;
        for (int i=0;i<check.getLineCount();i++)
            if (check.getLineEnd(i)!=natural.getLineEnd(i)) return value;
        return aligned;
    }

    private static boolean gap(CharSequence s,int i) {
        return s.charAt(i)==' ' && s.charAt(i-1)!=' ' && s.charAt(i+1)!=' ';
    }
}
