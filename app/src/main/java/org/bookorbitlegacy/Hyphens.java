package org.bookorbitlegacy;

import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.style.AlignmentSpan;
import android.text.style.LeadingMarginSpan;
import android.text.style.MetricAffectingSpan;
import java.util.Arrays;

/** Transient insertions at UTF-16 boundaries in a single measured window. */
final class Hyphens {
    static final int[] NONE=new int[0];
    final Layout layout;
    final int[] cuts;

    Hyphens(CharSequence source,TextPaint paint,int width,float spacing,float extra,boolean pad,boolean enabled) {
        int[] plan=enabled ? plan(source,paint,width) : NONE;
        Layout measured;
        // A hyphen is legal only if Android really wraps there. Discard any
        // candidates affected by font rounding, bidi or device-specific shaping.
        for (int pass=0;;pass++) {
            measured=new StaticLayout(apply(source,plan),paint,width,Layout.Alignment.ALIGN_NORMAL,spacing,extra,pad);
            int kept=0;
            for (int i=0;i<plan.length;i++) {
                int pos=plan[i]+i;
                if (measured.getLineEnd(measured.getLineForOffset(pos))==pos+1) plan[kept++]=plan[i];
            }
            if (kept==plan.length) break;
            plan=pass==0 ? Arrays.copyOf(plan,kept) : NONE;
        }
        layout=measured;
        cuts=plan;
    }

    static int original(int[] cuts,int displayed) {
        int removed=0;
        for (int at:cuts) {
            if (at+removed>=displayed) break;
            removed++;
        }
        return displayed-removed;
    }

    static int shown(int[] cuts,int at) {
        int result=at;
        for (int cut:cuts) {
            if (cut>at) break;
            result++;
        }
        return result;
    }

    static int[] slice(int[] cuts,int from,int end) {
        int a=0,b=cuts.length;
        while (a<b && cuts[a]<=from) a++;
        while (b>a && cuts[b-1]>end) b--;
        if (a==b) return NONE;
        int[] page=Arrays.copyOfRange(cuts,a,b);
        for (int i=0;i<page.length;i++) page[i]-=from;
        return page;
    }

    static CharSequence apply(CharSequence source,int[] cuts) {
        if (cuts.length==0) return source;
        SpannableStringBuilder result=new SpannableStringBuilder(source);
        for (int i=cuts.length-1;i>=0;i--) result.insert(cuts[i],"-");
        return result;
    }

    private static boolean russian(char c) {
        return c>='а' && c<='я' || c>='А' && c<='Я' || c=='ё' || c=='Ё';
    }

    private static boolean vowel(char c) { return "аеёиоуыэюя".indexOf(Character.toLowerCase(c))>=0; }

    // Keep a vowel and at least two letters on each side. Never detach й, ь or ъ.
    static boolean allowed(String s,int a,int cut,int b) {
        if (cut<a+2 || b-cut<2) return false;
        char left=Character.toLowerCase(s.charAt(cut-1)),right=Character.toLowerCase(s.charAt(cut));
        if ("ьъй".indexOf(right)>=0 || (!vowel(left) && vowel(right))) return false;
        if (vowel(left) && cut+1<b && right==s.charAt(cut+1)) return false;
        boolean before=false,after=false;
        for (int i=a;i<b;i++) if (vowel(s.charAt(i))) {
            if (i<cut) before=true; else after=true;
        }
        return before && after;
    }

    private static int[] plan(CharSequence source,TextPaint paint,int width) {
        String s=source.toString();
        int[] result=new int[16];
        int n=0;
        float dash=paint.measureText("-")+1;
        if (width<paint.getTextSize()*4) return NONE;
        float[] advances=new float[s.length()];
        paint.getTextWidths(s,advances);
        for (int a=0,b;a<s.length();a=b+1) {
            b=s.indexOf('\n',a);
            if (b<0) b=s.length();
            if (b-a<5) continue;
            float margin=0;
            if (source instanceof Spanned) {
                Spanned sp=(Spanned)source;
                if (sp.getSpans(a,b,AlignmentSpan.class).length!=0
                        || sp.getSpans(a,b,MetricAffectingSpan.class).length!=0) continue;
                for (LeadingMarginSpan span:sp.getSpans(a,b,LeadingMarginSpan.class))
                    margin+=span.getLeadingMargin(true);
            }
            float x=margin;
            for (int i=a;i<b;) {
                if (s.charAt(i)==' ') { x+=advances[i++]; continue; }
                int end=i;
                float size=0;
                while (end<b && s.charAt(end)!=' ') size+=advances[end++];
                int wordEnd=end;
                while (wordEnd>i && ".,!?…:;»”)".indexOf(s.charAt(wordEnd-1))>=0) wordEnd--;
                boolean word=wordEnd-i>=5 && wordEnd-i<=80;
                for (int j=i;j<wordEnd && word;j++)
                    word=russian(s.charAt(j)) && (j==i || !Character.isUpperCase(s.charAt(j)));
                while (x+size>width) {
                    int fit=i;
                    float taken=0;
                    while (word && fit<wordEnd-2 && x+taken+advances[fit]+dash<=width)
                        taken+=advances[fit++];
                    while (fit>i && !allowed(s,i,fit,wordEnd)) taken-=advances[--fit];
                    if (fit>i) {
                        if (n==result.length) result=Arrays.copyOf(result,n*2);
                        result[n++]=fit;
                        i=fit;
                        size-=taken;
                    } else if (x==0) break;
                    x=0;
                }
                x+=size;
                i=end;
            }
        }
        return n==0 ? NONE : Arrays.copyOf(result,n);
    }
}
