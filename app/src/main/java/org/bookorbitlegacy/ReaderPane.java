package org.bookorbitlegacy;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.Locale;

/** The text viewport is measured independently of both toolbars. */
final class ReaderPane extends FrameLayout {
    interface Actions {
        void leave();
        void contents();
        void appearance();
        void sync();
        void move(int direction);
        void scrolled(ScrollView source);
        void undo();
    }

    private static final int CREAM = 0xfffcf6e8;
    private static final int GOLD = 0xffefc480;
    private final int bar;
    private final LinearLayout top, bottom;
    private final TextView chapter, percent, caption, status;
    private final View previous, next, backtrack, progress;
    private final Actions actions;
    private boolean open, paged, mirror;
    final ScrollView scroll;
    final TextView text;

    ReaderPane(Context context, String name, boolean night, int font, boolean showStatus,
               String mode, Actions actions) {
        super(context);
        this.actions = actions;
        bar = night ? 0xff242828 : 0xff203c38;
        setBackgroundColor(night ? 0xff171717 : 0xfff6f2e8);
        LinearLayout paper = column();
        addView(paper, new LayoutParams(-1, -1));
        scroll = new ReadingScroll(context);
        scroll.setOverScrollMode(OVER_SCROLL_NEVER);
        scroll.setOnClickListener(v -> toggle());
        scroll.setContentDescription("Меню чтения");
        text = new TextView(context);
        text.setTextColor(night ? 0xffd8d8d8 : 0xff251f19);
        text.setTextSize(font);
        text.setTypeface(Typeface.SERIF);
        text.setLineSpacing(dp(5), 1.08F);
        text.setPadding(dp(18), dp(12), dp(18), dp(12));
        scroll.addView(text, new ScrollView.LayoutParams(-1, -2));
        paper.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout footer = row();
        footer.setPadding(dp(18), 0, dp(18), dp(6));
        int muted = night ? 0xffbdb8ae : 0xff635e54;
        chapter = line(12, muted);
        percent = line(12, muted);
        footer.addView(chapter, fill());
        footer.addView(percent);
        footer.setVisibility(showStatus ? VISIBLE : GONE);
        paper.addView(footer, new LinearLayout.LayoutParams(-1, -2));

        top = row();
        top.setBackgroundColor(bar);
        top.setClickable(true);
        top.addView(icon(BACK, "К списку книг", actions::leave), square());
        LinearLayout heading = column();
        heading.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = line(16, CREAM);
        title.setText(name.split("\n", 2)[0]);
        heading.addView(title);
        TextView subtitle = line(12, GOLD);
        subtitle.setText(mode);
        heading.addView(subtitle);
        top.addView(heading, fill());
        top.addView(icon(TOC, "Оглавление", actions::contents), square());
        top.addView(command("Аа", 21, "Оформление", actions::appearance), square());
        addView(top, new LayoutParams(-1, dp(56), Gravity.TOP));

        bottom = column();
        bottom.setBackgroundColor(bar);
        bottom.setClickable(true);
        LinearLayout meta = row();
        meta.setPadding(dp(16), dp(10), dp(16), dp(8));
        caption = line(14, CREAM);
        status = line(14, GOLD);
        meta.addView(caption, fill());
        meta.addView(status);
        bottom.addView(meta);
        FrameLayout track = new FrameLayout(context);
        track.setBackgroundColor(0xff50645f);
        progress = new View(context);
        progress.setBackgroundColor(GOLD);
        progress.setPivotX(0);
        track.addView(progress, new LayoutParams(-1, -1));
        LinearLayout.LayoutParams rail = new LinearLayout.LayoutParams(-1, dp(3));
        rail.setMargins(dp(16), 0, dp(16), dp(3));
        bottom.addView(track, rail);
        LinearLayout nav = row();
        previous = icon(PREVIOUS, "К предыдущему фрагменту", () -> actions.move(-1));
        next = icon(NEXT, "К следующему фрагменту", () -> actions.move(1));
        backtrack = icon(UNDO, "Вернуться к прежнему месту", actions::undo);
        nav.addView(previous, square());
        nav.addView(backtrack, square());
        nav.addView(command("Синхронизация", 15, "Синхронизация", actions::sync),
                new LinearLayout.LayoutParams(0, dp(48), 1));
        nav.addView(next, square());
        bottom.addView(nav);
        addView(bottom, new LayoutParams(-1, -2, Gravity.BOTTOM));
        panels(false);
    }

    void pages(boolean enabled, boolean mirrored) {
        paged = enabled;
        mirror = mirrored;
        text.setIncludeFontPadding(!paged);
        scroll.setVerticalScrollBarEnabled(!paged);
        previous.setContentDescription(paged ? "Предыдущая страница" : "К предыдущему фрагменту");
        next.setContentDescription(paged ? "Следующая страница" : "К следующему фрагменту");
    }

    void lastPage(boolean last) { enable(next, !last); }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    void update(Fb2 book, int at, String mode, boolean hasPrevious, boolean canUndo) {
        int i = ReadingPlace.chapter(book.chapters, at);
        String label = i >= 0 ? book.chapters.get(i).title : "Начало книги";
        String value = String.format(Locale.US, "%.2f%%", 100.0 * at / book.text.length());
        chapter.setText(label);
        percent.setText("  " + value + " · " + mode);
        caption.setText(label);
        status.setText("  " + value);
        progress.setScaleX(ReadingPlace.chapterProgress(book.chapters, at, book.text.length()) / 1000f);
        enable(previous, hasPrevious);
        enable(next, at < book.text.length());
        enable(backtrack, canUndo);
    }

    private void enable(View button, boolean enabled) {
        button.setEnabled(enabled);
        button.setAlpha(enabled ? 1f : .32f);
    }

    boolean isOpen() { return open; }
    void toggle() { panels(!open); }
    void panels(boolean visible) {
        open = visible;
        top.setVisibility(open ? VISIBLE : GONE);
        bottom.setVisibility(open ? VISIBLE : GONE);
    }

    private LinearLayout.LayoutParams square() {
        return new LinearLayout.LayoutParams(dp(48), dp(48));
    }

    private LinearLayout.LayoutParams fill() {
        return new LinearLayout.LayoutParams(0, -2, 1);
    }

    private LinearLayout column() {
        LinearLayout group = new LinearLayout(getContext());
        group.setOrientation(LinearLayout.VERTICAL);
        return group;
    }

    private LinearLayout row() {
        LinearLayout group = new LinearLayout(getContext());
        group.setGravity(Gravity.CENTER_VERTICAL);
        return group;
    }

    private TextView line(int size, int color) {
        TextView v = new TextView(getContext());
        v.setTextColor(color);
        v.setTextSize(size);
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.END);
        return v;
    }

    private Button command(String title, int size, String description, Runnable run) {
        Button b = new Button(getContext());
        b.setAllCaps(false);
        b.setText(title);
        b.setTextColor(CREAM);
        b.setTextSize(size);
        b.setPadding(0, 0, 0, 0);
        b.setGravity(Gravity.CENTER);
        bind(b, description, run);
        return b;
    }

    private void bind(View button, String description, Runnable run) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed}, new ColorDrawable(0x33ffffff));
        states.addState(new int[]{android.R.attr.state_focused}, new ColorDrawable(0x22ffffff));
        states.addState(new int[]{}, new ColorDrawable(Color.TRANSPARENT));
        button.setBackground(states);
        button.setContentDescription(description);
        button.setFocusable(true);
        button.setOnClickListener(v -> run.run());
    }

    private static final int BACK = 0, TOC = 1, PREVIOUS = 2, NEXT = 3, UNDO = 4;
    private View icon(final int kind, String description, Runnable run) {
        final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
        pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeWidth(1.9f);
        pen.setStrokeCap(Paint.Cap.ROUND);
        pen.setColor(CREAM);
        View icon = new View(getContext()) {
            @Override protected void onDraw(Canvas canvas) {
                canvas.save();
                canvas.translate(getWidth() / 2f, getHeight() / 2f);
                float unit = getResources().getDisplayMetrics().density;
                canvas.scale(unit, unit);
                if (kind == TOC) {
                    for (int y = -6; y <= 6; y += 6) {
                        canvas.drawPoint(-9, y, pen);
                        canvas.drawLine(-4, y, 9, y, pen);
                    }
                } else if (kind == UNDO) {
                    canvas.drawLine(-9, -3, -4, -8, pen);
                    canvas.drawLine(-9, -3, -4, 2, pen);
                    canvas.drawLine(-9, -3, 3, -3, pen);
                    canvas.drawArc(curve, -90, 180, false, pen);
                    canvas.drawLine(3, 8, 0, 8, pen);
                } else {
                    if (kind == NEXT) canvas.scale(-1, 1);
                    if (kind == BACK) canvas.drawLine(-8, 0, 9, 0, pen);
                    else canvas.translate(4, 0);
                    canvas.drawLine(-8, 0, -1, -7, pen);
                    canvas.drawLine(-8, 0, -1, 7, pen);
                }
                canvas.restore();
            }
            final RectF curve = new RectF(-2.5f, -3, 8.5f, 8);
        };
        icon.setWillNotDraw(false);
        bind(icon, description, run);
        return icon;
    }

    /** Only an extra drag starting at the edge can cross a text window. */
    private final class ReadingScroll extends ScrollView {
        private float downX, downY;
        private boolean tap, single, atStart, atEnd;
        private final int slop;

        ReadingScroll(Context context) {
            super(context);
            slop = ViewConfiguration.get(context).getScaledTouchSlop();
        }

        @Override protected void onScrollChanged(int x, int y, int oldX, int oldY) {
            super.onScrollChanged(x, y, oldX, oldY);
            if (y != oldY) actions.scrolled(this);
        }

        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            float x = event.getX(), y = event.getY();
            if (action == MotionEvent.ACTION_DOWN) {
                downX = x;
                downY = y;
                single = tap = true;
                atStart = !canScrollVertically(-1);
                atEnd = !canScrollVertically(1);
            } else if (action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_CANCEL) {
                single = tap = false;
            }
            if (Math.abs(x-downX) > slop || Math.abs(y-downY) > slop) tap = false;
            if (paged) {
                if (action == MotionEvent.ACTION_UP && single) {
                    boolean click = tap && event.getEventTime() - event.getDownTime() < ViewConfiguration.getLongPressTimeout();
                    if (open) {
                        if (click) panels(false);
                        return true;
                    }
                    int direction = ReadingPlace.pageGesture(x, x-downX, y-downY, getWidth(),
                            Math.max(slop*2, dp(36)), click, mirror);
                    if (direction != 0) actions.move(direction);
                    else if (click) performClick();
                }
                return true;
            }
            boolean handled = super.dispatchTouchEvent(event);
            if (action == MotionEvent.ACTION_MOVE && !tap && open) panels(false);
            if (action == MotionEvent.ACTION_UP && single) {
                if (tap && event.getEventTime() - event.getDownTime() < ViewConfiguration.getLongPressTimeout()
                        && (open || ReadingPlace.center(x, y, getWidth(), getHeight()))) {
                    return performClick();
                }
                float dy = downY - y;
                if (Math.abs(dy) > dp(54) && Math.abs(dy) > Math.abs(x-downX)
                        && (dy > 0 ? atEnd : atStart)) {
                    actions.move(dy > 0 ? 1 : -1);
                    return true;
                }
            }
            return handled;
        }
    }
}
