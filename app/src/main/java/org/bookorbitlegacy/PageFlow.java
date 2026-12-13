package org.bookorbitlegacy;

import android.text.Layout;
import android.text.StaticLayout;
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
    private int first, current, last;

    PageFlow(String source, int anchor, TextView view, int viewportWidth, int viewportHeight) {
        this(source, anchor, view, viewportWidth, viewportHeight, 0);
    }

    PageFlow(String source, int anchor, TextView view, int viewportWidth, int viewportHeight, int indent) {
        this(source,anchor,view,viewportWidth,viewportHeight,indent,null);
    }

    PageFlow(String source, int anchor, TextView view, int viewportWidth, int viewportHeight, int indent,
             BookLayout formatted) {
        this.formatted = formatted;
        this.length = formatted == null ? source.length() : formatted.pictures.length(source);
        this.indent = indent;
        this.source = source;
        width = Math.max(1, viewportWidth - view.getPaddingLeft() - view.getPaddingRight());
        height = Math.max(1, viewportHeight - view.getPaddingTop() - view.getPaddingBottom());
        paint = new TextPaint(view.getPaint());
        extra = view.getLineSpacingExtra();
        multiplier = view.getLineSpacingMultiplier();
        current = first = 128;
        last = current + 1;
        int at = boundary(Math.max(0, Math.min(length, anchor)));
        if (at == length) at = previous(at);
        edges[current] = at;
        edges[last] = next(at);
    }

    int start() { return edges[current]; }
    int end() { return edges[current+1]; }

    CharSequence displayed() {
        int stop = end();
        // A terminal newline already occupies the end of the last measured line.
        if (stop > start() && character(stop-1) == '\n') stop--;
        return format(start(),stop);
    }

    boolean turn(int direction) {
        if (direction > 0) {
            if (end() >= length) return false;
            if (current + 1 == last) {
                if (last == edges.length-1) {
                    System.arraycopy(edges, 1, edges, 0, last);
                    first = Math.max(0, first - 1);
                    current--;
                    last--;
                }
                edges[last+1] = next(end());
                last++;
            }
            current++;
        } else {
            if (start() == 0) return false;
            if (current == first) {
                if (first == 0) {
                    System.arraycopy(edges, 0, edges, 1, edges.length-1);
                    last = Math.min(edges.length-1, last + 1);
                    current++;
                    first++;
                }
                edges[first-1] = previous(start());
                first--;
            }
            current--;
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
        return new StaticLayout(format(from, to), paint, width,
                Layout.Alignment.ALIGN_NORMAL, multiplier, extra, false);
    }

    private int next(int from) {
        int size = 1024;
        while (true) {
            int to = boundary(Math.min(length, from + size));
            Layout layout = measure(from, to);
            int lines = layout.getLineCount();
            int fit = 0;
            while (fit < lines && layout.getLineBottom(fit) <= height) fit++;
            if (fit < lines || to == length || size == LIMIT) {
                // Don't use a partial last line at the look-ahead limit.
                if (fit == lines && to < length && fit > 1) fit--;
                int stop = boundary(from + layout.getLineEnd(Math.max(0, fit-1)));
                return stop > from ? stop : from + (from+1<length && Fb2Positions.isLowSurrogate(character(from+1)) ? 2 : 1);
            }
            size = Math.min(size * 2, LIMIT);
        }
    }

    private int previous(int to) {
        int size = 1024;
        int visibleEnd = to > 0 && character(to-1) == '\n' ? to-1 : to;
        while (true) {
            int from = boundary(Math.max(0, visibleEnd - size));
            Layout layout = measure(from, visibleEnd);
            int line = layout.getLineCount()-1;
            while (line > 0 && layout.getHeight() - layout.getLineTop(line-1) <= height) line--;
            if (line > 0 || from == 0 || size == LIMIT) {
                int start = boundary(from + layout.getLineStart(line));
                return start < to ? start : boundary(to-1);
            }
            size = Math.min(size * 2, LIMIT);
        }
    }
}
