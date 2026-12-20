package org.bookorbitlegacy;

import android.text.Layout;
import android.text.TextPaint;
import android.widget.TextView;

/** One page of complete lines. Retain only nearby UTF-16 boundaries, never bitmaps. */
final class PageFlow {
    private static final int LIMIT = 9000;
    private final String source;
    private final BookLayout formatted;
    private final int length;
    private final int width, height, indent;
    private final TextPaint paint;
    private final float multiplier, extra;
    private final int[] edges = new int[258];
    private final int[][] breaks = new int[edges.length][];
    private final boolean hyphenate;
    private int[] measured;
    private int first, current, last;

    PageFlow(String source, int anchor, TextView view, int viewportWidth, int viewportHeight) {
        this(source, anchor, view, viewportWidth, viewportHeight, 0);
    }

    PageFlow(String source, int anchor, TextView view, int viewportWidth, int viewportHeight, int indent) {
        this(source,anchor,view,viewportWidth,viewportHeight,indent,null);
    }

    PageFlow(String source, int anchor, TextView view, int viewportWidth, int viewportHeight, int indent,
             BookLayout formatted) {
        this(source,anchor,view,viewportWidth,viewportHeight,indent,formatted,true);
    }

    PageFlow(String source,int anchor,TextView view,int viewportWidth,int viewportHeight,int indent,
             BookLayout formatted,boolean hyphenate) {
        this(source,view,viewportWidth,viewportHeight,indent,formatted,hyphenate);
        current = first = 128;
        last = current + 1;
        int at = boundary(Math.max(0, Math.min(length, anchor)));
        if (at == length) at = previous(at);
        edges[current] = at;
        edges[last] = next(at);
        breaks[current]=measured;
    }

    // Snapshot the view on the UI thread. The counter owns its paint, hyphens and
    // layout, and needs only the picture dimensions, never the bitmap cache.
    static PageIndex.Measure counter(Fb2 book,TextView view,int width,int height,int indent,boolean hyphenate) {
        BookLayout layout=new BookLayout(book,null,width-view.getPaddingLeft()-view.getPaddingRight(),
                height-view.getPaddingTop()-view.getPaddingBottom(),Math.round(view.getTextSize()),indent);
        PageFlow flow=new PageFlow(book.text,view,width,height,indent,layout,hyphenate);
        return flow::next;
    }

    private PageFlow(String source,TextView view,int viewportWidth,int viewportHeight,int indent,
                     BookLayout formatted,boolean hyphenate) {
        this.hyphenate=hyphenate;
        this.formatted = formatted;
        this.length = formatted == null ? source.length() : formatted.pictures.length(source);
        this.indent = indent;
        this.source = source;
        width = Math.max(1, viewportWidth - view.getPaddingLeft() - view.getPaddingRight());
        height = Math.max(1, viewportHeight - view.getPaddingTop() - view.getPaddingBottom());
        paint = new TextPaint(view.getPaint());
        extra = view.getLineSpacingExtra();
        multiplier = view.getLineSpacingMultiplier();
    }

    int[] cuts() { return breaks[current]; }
    int start() { return edges[current]; }
    int end() { return edges[current+1]; }

    CharSequence displayed() { return displayed(current); }

    private CharSequence displayed(int page) {
        int stop = edges[page+1];
        // A terminal newline already occupies the end of the last measured line.
        if (stop > edges[page] && character(stop-1) == '\n') stop--;
        return format(edges[page],stop);
    }

    static final class Preview {
        final int start;
        final int[] cuts;
        final CharSequence text;
        Preview(int start,int[] cuts,CharSequence text) {
            this.start=start;
            this.cuts=cuts;
            this.text=text;
        }
    }

    // Only the edge cache may change during a drag. The current page stays put.
    Preview peek(int direction) {
        if (!ensureNeighbor(direction)) return null;
        int index=current+direction;
        return new Preview(edges[index],breaks[index],displayed(index));
    }

    boolean turn(int direction) {
        if (!ensureNeighbor(direction)) return false;
        current+=direction;
        return true;
    }

    private boolean ensureNeighbor(int direction) {
        if (direction!=1 && direction!=-1) return false;
        if (direction > 0) {
            if (end() >= length) return false;
            if (current + 1 == last) {
                if (last == edges.length-1) {
                    System.arraycopy(edges, 1, edges, 0, last);
                    System.arraycopy(breaks, 1, breaks, 0, last);
                    first = Math.max(0, first - 1);
                    current--;
                    last--;
                }
                edges[last+1] = next(end());
                breaks[last]=measured;
                last++;
            }
        } else {
            if (start() == 0) return false;
            if (current == first) {
                if (first == 0) {
                    System.arraycopy(edges, 0, edges, 1, edges.length-1);
                    System.arraycopy(breaks, 0, breaks, 1, breaks.length-1);
                    last = Math.min(edges.length-1, last + 1);
                    current++;
                    first++;
                }
                edges[first-1] = previous(start());
                breaks[first-1]=measured;
                first--;
            }
        }
        return true;
    }

    private char character(int at) {
        return formatted == null ? source.charAt(at) : formatted.pictures.character(source,at);
    }

    private CharSequence format(int from,int to) {
        return formatted == null ? ReaderStyle.format(source,from,to,indent) : formatted.format(from,to);
    }

    private int boundary(int at) {
        return at > 0 && at < length && Fb2Positions.isLowSurrogate(character(at)) ? at-1 : at;
    }

    private Layout measure(int from, int to) {
        Hyphens result=new Hyphens(format(from,to),paint,width,multiplier,extra,false,hyphenate);
        measured=result.cuts;
        return result.layout;
    }

    // Use the entire FB2 title as one boundary, not the individual title paragraphs.
    private int chapterEdge(int at,boolean forward) {
        if (formatted==null) return forward ? length : 0;
        Fb2 book=formatted.book;
        int index=ReadingPlace.chapter(book.chapters,book.pictures.source(at));
        if (forward) index++;
        if (index<0) return 0;
        if (index>=book.chapters.size()) return length;
        return book.pictures.visual(book.chapters.get(index).offset);
    }

    private int next(int from) {
        int size=1024, limit=chapterEdge(from,true);
        while (true) {
            int to=boundary(Math.min(limit,from+size));
            Layout layout=measure(from,to);
            int lines=layout.getLineCount(),fit=0;
            while (fit<lines && layout.getLineBottom(fit)<=height) fit++;
            if (fit<lines || to==limit || size==LIMIT) {
                if (fit==lines && to<limit && fit>1) fit--;
                int lineEnd=layout.getLineEnd(Math.max(0,fit-1));
                int stop=boundary(from+Hyphens.original(measured,lineEnd));
                if (stop<=from) stop=from+(from+1<length && Fb2Positions.isLowSurrogate(character(from+1)) ? 2 : 1);
                measured=Hyphens.slice(measured,0,stop-from);
                return stop;
            }
            size=Math.min(size*2,LIMIT);
        }
    }

    private int previous(int to) {
        int size=1024, limit=chapterEdge(to-1,false);
        int visibleEnd=character(to-1)=='\n' ? to-1 : to;
        while (true) {
            int from=boundary(Math.max(limit,visibleEnd-size));
            Layout layout=measure(from,visibleEnd);
            int line=layout.getLineCount()-1;
            while (line>0 && layout.getHeight()-layout.getLineTop(line-1)<=height) line--;
            if (line>0 || from==limit || size==LIMIT) {
                int start=boundary(from+Hyphens.original(measured,layout.getLineStart(line)));
                if (start>=to) start=boundary(to-1);
                // A cold reverse turn from a bookmark can otherwise include only
                // the last line of a heading above the following paragraph.
                if (formatted!=null && start>limit) {
                    Fb2 book=formatted.book;
                    int index=ReadingPlace.chapter(book.chapters,book.pictures.source(start));
                    if (index>=0) {
                        int after=book.pictures.visual(book.chapters.get(index).headingEnd);
                        if (start<after && after<to) start=after;
                    }
                }
                measured=Hyphens.slice(measured,start-from,visibleEnd-from);
                return start;
            }
            size=Math.min(size*2,LIMIT);
        }
    }
}
