package org.bookorbitlegacy;

import android.text.Layout;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.UnderlineSpan;
import android.view.*;
import android.widget.*;

/** Markers decorate measured text without inserting characters or changing line breaks. */
final class NoteMarkers extends FrameLayout {
    interface Open { void open(Fb2Notes.Link link, int bottom); }
    private final TextView text;
    private final ScrollView scroll;
    private final Open open;
    private Fb2 book;
    private int start;
    int[] cuts=Hyphens.NONE;
    private int shown(int offset,boolean after) {
        return Hyphens.shown(cuts,book.pictures.visual(offset,after)-start);
    }
    private Layout lastLayout;
    private int lastScroll, lastHeight;
    private final int extra;

    NoteMarkers(TextView text, ScrollView scroll, Open open) {
        super(text.getContext());
        this.text = text;
        this.scroll = scroll;
        this.open = open;
        extra = Math.round(6 * getResources().getDisplayMetrics().density);
    }

    private final ViewTreeObserver.OnPreDrawListener beforeDraw = () -> {
        refresh();
        return true;
    };

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        getViewTreeObserver().addOnPreDrawListener(beforeDraw);
    }

    @Override protected void onDetachedFromWindow() {
        getViewTreeObserver().removeOnPreDrawListener(beforeDraw);
        super.onDetachedFromWindow();
    }

    CharSequence format(Fb2 book, CharSequence shown, int start, boolean night) {
        this.book = book;
        this.start = start;
        lastLayout = null;
        SpannableString marked = null;
        for (int i=book.notes.firstOverlapping(book.pictures.source(start)); i<book.notes.links.size(); i++) {
            Fb2Notes.Link link = book.notes.links.get(i);
            if (book.pictures.visual(link.start,true) >= start + shown.length()) break;
            if (!link.visible()) continue;
            if (marked == null) marked = new SpannableString(shown);
            int a = Math.max(0, book.pictures.visual(link.start,true)-start), b = Math.min(shown.length(), book.pictures.visual(link.end)-start);
            marked.setSpan(new UnderlineSpan(), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            marked.setSpan(new ForegroundColorSpan(night ? 0xffefc480 : 0xff006658),
                    a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return marked == null ? shown : marked;
    }

    // Accessibility buttons follow the laid-out range, including wrapped and split markers.
    // Physical gestures stay with ReadingScroll until it can distinguish a tap from a swipe.
    @Override public boolean dispatchTouchEvent(MotionEvent event) { return false; }

    private void refresh() {
        Layout layout = text.getLayout();
        int y = scroll.getScrollY(), h = scroll.getHeight();
        if (book == null || layout == null || h <= 0 ||
                (lastLayout == layout && lastScroll == y && lastHeight == h)) return;
        lastLayout = layout;
        lastScroll = y;
        lastHeight = h;
        int origin = text.getTop() + text.getTotalPaddingTop() - y;
        int first = layout.getLineForVertical(Math.max(0, -origin));
        int last = layout.getLineForVertical(Math.max(0, h-1-origin));
        int used = 0;
        for (int i=book.notes.firstOverlapping(book.pictures.source(start+Hyphens.original(cuts,layout.getLineStart(first)))); i<book.notes.links.size(); i++) {
            Fb2Notes.Link link = book.notes.links.get(i);
            if (shown(link.start,true) >= layout.getLineEnd(last)) break;
            if (!link.visible()) continue;
            for (int line=Math.max(first,layout.getLineForOffset(Math.max(0,shown(link.start,true))));
                    line<=last && layout.getLineStart(line)<shown(link.end,false); line++) {
                int a = Math.max(layout.getLineStart(line), shown(link.start,true));
                int b = Math.min(layout.getLineEnd(line), shown(link.end,false));
                if (b <= a) continue;
                float x1 = layout.getPrimaryHorizontal(a);
                float x2 = b == layout.getLineEnd(line) ? layout.getLineRight(line) : layout.getPrimaryHorizontal(b);
                int left = text.getTotalPaddingLeft() + Math.round(Math.min(x1,x2));
                int width = Math.max(1,Math.round(Math.abs(x2-x1)));
                int top = Math.max(0, origin+layout.getLineTop(line));
                int bottom = Math.min(h, origin+layout.getLineBottom(line));
                if (bottom <= top) continue;
                View marker;
                if (used == getChildCount()) {
                    marker = new View(getContext());
                    marker.setFocusable(true);
                    marker.setOnClickListener(v -> open.open((Fb2Notes.Link)v.getTag(), v.getBottom()));
                    addView(marker);
                } else marker = getChildAt(used);
                used++;
                marker.setTag(link);
                marker.setContentDescription("Открыть сноску " + link.label(book.text));
                LayoutParams params = new LayoutParams(width,bottom-top);
                params.leftMargin = left;
                params.topMargin = top;
                marker.setLayoutParams(params);
            }
        }
        if (getChildCount() > used) removeViews(used, getChildCount()-used);
    }

    boolean tap(float x, float y) {
        View nearest = null;
        int best = extra+1;
        for (int i=0; i<getChildCount(); i++) {
            View button = getChildAt(i);
            if (y < button.getTop() || y >= button.getBottom()) continue;
            int distance = Math.max(0, Math.max(button.getLeft()-(int)x, (int)x-button.getRight()));
            if (distance < best) {
                best = distance;
                nearest = button;
            }
        }
        return nearest != null && nearest.performClick();
    }
}
