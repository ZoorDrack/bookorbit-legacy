package org.bookorbitlegacy;

import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.*;
import java.util.HashSet;

/** Only the visible slice is materialized. Measurement and drawing use the same spans. */
final class BookLayout {
    final Fb2 book;
    final Fb2Pictures pictures;
    private final PictureCache cache;
    private final int width, height, em, indent;
    private static final int RUN = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;

    BookLayout(Fb2 book, PictureCache cache, int width, int height, int em, int indent) {
        this.book=book;
        this.pictures=book.pictures;
        this.cache=cache;
        this.width=Math.max(1,width);
        this.height=Math.max(1,height);
        this.em=em;
        this.indent=indent;
    }

    private static final class Space implements LineHeightSpan {
        private final int start, end, above, below;
        Space(int start,int end,int above,int below) {
            this.start=start; this.end=end; this.above=above; this.below=below;
        }
        @Override public void chooseHeight(CharSequence text,int from,int to,int spanStart,int y,
                                           Paint.FontMetricsInt fm) {
            if (from==start) { fm.ascent-=above; fm.top-=above; }
            if (to>=end && from<end) { fm.descent+=below; fm.bottom+=below; }
        }
    }

    CharSequence format(int from,int to) {
        String slice=pictures.slice(book.text,from,to);
        if (slice.isEmpty()) return slice;
        SpannableString styled=new SpannableString(slice);
        HashSet<Integer> flush=new HashSet<>();
        for (int i=pictures.first(from); i<pictures.items.size(); i++) {
            Fb2Pictures.Item item=pictures.items.get(i);
            if (item.visual>=to) break;
            int pos=item.visual-from;
            if (pos<0) continue;
            styled.setSpan(new PictureSpan(item,cache,width,height,em),pos,pos+1,RUN);
            if (!item.inline && (pos==0 || slice.charAt(pos-1)=='\n')) {
                flush.add(pos);
                center(styled,pos,pos+1);
            }
        }
        for (int i=book.markup.first(pictures.source(from)); i<book.markup.runs.size(); i++) {
            Fb2Markup.Run r=book.markup.runs.get(i);
            if (r.start==r.end) continue;
            int start=pictures.visual(r.start,true)-from;
            if (start>=styled.length()) break;
            int end=pictures.visual(r.end)-from;
            int a=Math.max(0,start), b=Math.min(styled.length(),end);
            if (b<=a) continue;
            switch (r.kind) {
                case Fb2Markup.TITLE:
                case Fb2Markup.SUBTITLE:
                    boolean title=r.kind==Fb2Markup.TITLE;
                    styled.setSpan(new StyleSpan(Typeface.BOLD),a,b,RUN);
                    styled.setSpan(new RelativeSizeSpan(title ? 1.35f : 1.12f),a,b,RUN);
                    if (a==0 || slice.charAt(a-1)=='\n') {
                        flush.add(a);
                        int stop=center(styled,a,b);
                        int gap=title ? Math.round(em*.60f) : Math.round(em*.35f);
                        styled.setSpan(new Space(a,stop,start<0 ? 0 : gap,end>b ? 0 : gap),
                                a,stop,Spanned.SPAN_PARAGRAPH);
                    }
                    break;
                case Fb2Markup.BOLD: styled.setSpan(new StyleSpan(Typeface.BOLD),a,b,RUN); break;
                case Fb2Markup.ITALIC: styled.setSpan(new StyleSpan(Typeface.ITALIC),a,b,RUN); break;
                case Fb2Markup.STRIKE: styled.setSpan(new StrikethroughSpan(),a,b,RUN); break;
                case Fb2Markup.UNDER: styled.setSpan(new UnderlineSpan(),a,b,RUN); break;
                case Fb2Markup.CODE: styled.setSpan(new TypefaceSpan("monospace"),a,b,RUN); break;
                case Fb2Markup.SUPER:
                case Fb2Markup.SUB:
                    styled.setSpan(new RelativeSizeSpan(.78f),a,b,RUN);
                    if (r.kind==Fb2Markup.SUPER) styled.setSpan(new SuperscriptSpan(),a,b,RUN);
                    else styled.setSpan(new SubscriptSpan(),a,b,RUN);
                    break;
                default: break;
            }
        }
        if (indent>0) {
            int p=from==0 || pictures.character(book.text,from-1)=='\n' ? 0 : slice.indexOf('\n')+1;
            if (p==0 && from!=0 && pictures.character(book.text,from-1)!='\n') return styled;
            int start=-1;
            while (p<slice.length()) {
                int next=slice.indexOf('\n',p);
                if (flush.contains(p)) {
                    if (start>=0) indent(styled,start,p);
                    start=-1;
                } else if (start<0) start=p;
                if (next<0) break;
                p=next+1;
            }
            if (start>=0) indent(styled,start,slice.length());
            ReaderStyle.limitIndent(styled);
        }
        return styled;
    }

    private static int center(SpannableString s,int start,int end) {
        while (end<s.length() && s.charAt(end-1)!='\n') end++;
        s.setSpan(new AlignmentSpan.Standard(Layout.Alignment.ALIGN_CENTER),start,end,Spanned.SPAN_PARAGRAPH);
        return end;
    }

    private void indent(SpannableString s,int start,int end) {
        s.setSpan(new LeadingMarginSpan.Standard(indent,0),start,end,Spanned.SPAN_PARAGRAPH);
    }
}
