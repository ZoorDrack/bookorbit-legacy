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
        void bookmarks();
        void search();
        void seek(int at);
        void picture(Fb2Pictures.Item item);
        void readNote(Fb2Notes.Link link, int bottom);
        void appearance();
        void sync();
        void move(int direction);
        default PageFlow.Preview peek(int direction) { return null; }
        void scrolled(ScrollView source);
        void undo();
        void light(int value, boolean save);
        default float windowLight() { return -1f; }
    }

    private static final int CREAM = 0xfffcf6e8;
    private static final int GOLD = 0xffefc480;
    private final int bar;
    private final LinearLayout top, bottom, heading;
    private final TextView chapter, caption, status;
    final TextView percent, chapterTime, bookTime;
    private final View previous, next, backtrack, progress;
    private final Actions actions;
    private final SeekBar position;
    private Fb2 opened;
    private int anchor,visualAnchor,previewAt;
    private String readingMode;
    private PageCounter counter;
    private boolean tracking, cancelled;
    private boolean open, paged, mirror;
    private final ReaderStyle style;
    private final TextView lightLevel;
    private final LinearLayout paper;
    private final NoteMarkers markers;
    private NoteSheet sheet;
    private PictureViewer viewer;
    final PageTurn turn;
    final ScrollView scroll;
    final TextView text;

    ReaderPane(Context context, String name, ReaderStyle style,
               String mode, Actions actions) {
        super(context);
        this.actions = actions;
        this.style = style;
        boolean night = style.theme == ReaderStyle.NIGHT;
        bar = night ? 0xff242828 : 0xff203c38;
        setBackgroundColor(style.paper());
        paper = column();
        addView(paper, new LayoutParams(-1, -1));
        scroll = new ReadingScroll(context);
        scroll.setOverScrollMode(OVER_SCROLL_NEVER);
        scroll.setOnClickListener(v -> toggle());
        scroll.setContentDescription("Меню чтения");
        text = new TextView(context);
        style.applyText(text);
        scroll.addView(text, new ScrollView.LayoutParams(-1, -2));
        turn = new PageTurn(context,style);
        turn.addView(scroll,new LayoutParams(-1,-1));
        paper.addView(turn, new LinearLayout.LayoutParams(-1, 0, 1));
        ReaderFooter footer=new ReaderFooter(context,style);
        chapter=footer.chapter;
        percent=footer.progress;
        paper.addView(footer.row, new LinearLayout.LayoutParams(-1, -2));
        if (style.progressMode!=ReaderStyle.PERCENT)
            scroll.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
                if (r-l==or-ol && b-t==ob-ot) return;
                stopCounting();
                if (opened!=null) refreshProgress();
            });

        markers = new NoteMarkers(text,scroll,actions::readNote);
        addView(markers,new LayoutParams(-1,-1));
        top = row();
        top.setBackgroundColor(bar);
        top.setClickable(true);
        top.addView(icon(BACK, "К списку книг", actions::leave), square());
        heading = column();
        heading.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = line(16, CREAM);
        title.setText(name.split("\n", 2)[0]);
        heading.addView(title);
        TextView subtitle = line(12, GOLD);
        subtitle.setText(mode);
        heading.addView(subtitle);
        top.addView(heading, fill());
        top.addView(icon(SEARCH, "Поиск по книге", actions::search), square());
        top.addView(icon(MARK, "Закладки", actions::bookmarks), square());
        top.addView(icon(TOC, "Оглавление", actions::contents), square());
        top.addView(icon(SYNC, "Синхронизация", actions::sync), square());
        top.addView(command("Аа", 21, "Оформление", actions::appearance), square());
        addView(top, new LayoutParams(-1, dp(56), Gravity.TOP));

        bottom = column();
        bottom.setBackgroundColor(bar);
        bottom.setClickable(true);
        LinearLayout meta = row();
        meta.setPadding(dp(16), dp(10), dp(16), dp(8));
        caption = line(14, CREAM);
        status = ReaderFooter.progressLabel(context,14,GOLD);
        status.setPadding(dp(8),0,0,0);
        meta.addView(caption, fill());
        meta.addView(status);
        bottom.addView(meta);
        LinearLayout times=row();
        times.setPadding(dp(16),0,dp(16),dp(8));
        chapterTime=line(12,CREAM);
        bookTime=line(12,CREAM);
        times.addView(chapterTime,fill());
        times.addView(bookTime);
        times.setVisibility(style.showMenuTime ? VISIBLE : GONE);
        bottom.addView(times);
        FrameLayout track = new FrameLayout(context);
        track.setBackgroundColor(0xff50645f);
        progress = new View(context);
        progress.setBackgroundColor(GOLD);
        progress.setPivotX(0);
        track.addView(progress, new LayoutParams(-1, -1));
        LinearLayout.LayoutParams rail = new LinearLayout.LayoutParams(-1, dp(3));
        rail.setMargins(dp(16), 0, dp(16), dp(3));
        bottom.addView(track, rail);
        position = new BookSeekBar(context,dp(16)) {
            @Override public boolean onTouchEvent(MotionEvent event) {
                cancelled = event.getActionMasked() == MotionEvent.ACTION_CANCEL;
                return super.onTouchEvent(event);
            }
        };
        position.setContentDescription("Переход по книге");
        position.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) { tracking = true; }

            @Override public void onProgressChanged(SeekBar bar, int value, boolean user) {
                if (!user || opened == null) return;
                int at = Navigation.boundary(opened.text, value);
                if (tracking) preview(at);
                else actions.seek(at); // Keyboard or accessibility action.
            }

            @Override public void onStopTrackingTouch(SeekBar bar) {
                if (!tracking) return;
                tracking = false;
                int at = Navigation.boundary(opened.text, bar.getProgress());
                preview(anchor);
                bar.setProgress(anchor);
                if (!cancelled) actions.seek(at);
            }
        });
        bottom.addView(position, new LinearLayout.LayoutParams(-1, dp(48)));
        LinearLayout nav = row();
        previous = icon(PREVIOUS, "К предыдущему фрагменту", () -> actions.move(-1));
        next = icon(NEXT, "К следующему фрагменту", () -> actions.move(1));
        backtrack = icon(UNDO, "Вернуться к прежнему месту", actions::undo);
        nav.addView(previous, square());
        nav.addView(new Space(context), fill());
        nav.addView(backtrack, square());
        nav.addView(new Space(context), fill());
        nav.addView(next, square());
        bottom.addView(nav);
        addView(bottom, new LayoutParams(-1, -2, Gravity.BOTTOM));
        lightLevel = line(16, CREAM);
        lightLevel.setBackgroundColor(bar);
        lightLevel.setPadding(dp(16),dp(10),dp(16),dp(10));
        lightLevel.setVisibility(GONE);
        addView(lightLevel, new LayoutParams(-2,-2,Gravity.CENTER));
        panels(false);
    }

    @Override protected void onMeasure(int width, int height) {
        // Leave the weighted spacer in place on phones with no room for a title.
        heading.setVisibility(MeasureSpec.getSize(width) < dp(392) ? INVISIBLE : VISIBLE);
        super.onMeasure(width, height);
    }

    boolean turning() { return turn.active(); }

    void redrawPage() {
        text.invalidate();
        if (turn.active()) turn.invalidate();
    }

    private void follow(float dx) {
        int side=(dx<0 ? 1 : -1)*(mirror ? -1 : 1);
        if (!turn.dragging(side)) {
            turn.reset();
            PageFlow.Preview peek=actions.peek(side);
            if (peek==null || opened==null) return;
            // Color the neighboring links independently of the active hit targets.
            NoteMarkers links=new NoteMarkers(text,scroll,actions::readNote);
            CharSequence value=links.format(opened,peek.text,peek.start,style.theme==ReaderStyle.NIGHT);
            value=Hyphens.apply(value,peek.cuts);
            boolean continues=continues(opened,peek.start+peek.text.length());
            turn.prepare(side,style.justify ? Prose.align(text,value,scroll.getWidth(),continues) : value);
        }
        turn.drag(dx);
    }

    private boolean continues(Fb2 book,int end) {
        return end<book.pictures.length(book.text) && book.pictures.character(book.text,end)!='\n';
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (!focused) turn.reset();
    }

    private int[] cuts=Hyphens.NONE;
    int original(int at) { return Hyphens.original(cuts,at); }
    int shown(int at) { return Hyphens.shown(cuts,at); }

    void display(Fb2 book, CharSequence shown, int start) { display(book,shown,start,null); }

    void display(Fb2 book, CharSequence shown, int start,int[] pageCuts) {
        display(book,shown,start,pageCuts,0);
    }

    void display(Fb2 book, CharSequence shown, int start,int[] pageCuts,int direction) {
        if (direction!=0 && paged && style.animate && turn.getWidth()>0)
            turn.commit(direction,mirror,text.getText());
        else turn.reset();
        CharSequence value=markers.format(book,shown,start,style.theme==ReaderStyle.NIGHT);
        boolean continues=continues(book,start+value.length());
        int width=scroll.getWidth()>0 ? scroll.getWidth() : getResources().getDisplayMetrics().widthPixels;
        cuts=pageCuts;
        if (cuts==null) {
            int available=width-text.getPaddingLeft()-text.getPaddingRight();
            cuts=style.hyphenate && available>0 ? new Hyphens(value,text.getPaint(),available,
                    text.getLineSpacingMultiplier(),text.getLineSpacingExtra(),text.getIncludeFontPadding(),true).cuts
                    : Hyphens.NONE;
        }
        markers.cuts=cuts;
        value=Hyphens.apply(value,cuts);
        text.setText(style.justify ? Prose.align(text,value,width,continues) : value);
    }

    boolean showingPicture() { return viewer != null; }

    boolean showingNote() { return sheet != null; }
    boolean overlay() { return sheet != null || viewer != null; }

    void zoom(Fb2Pictures.Item item,PictureCache cache,PictureCache.Source remote) {
        if (overlay()) return;
        panels(false);
        PictureViewer active=viewer=new PictureViewer(getContext(),item.alt,this::closePicture);
        paper.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        markers.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        addView(active,new LayoutParams(-1,-1));
        active.requestFocus();
        cache.full(item.resource,remote,image -> {
            if (viewer!=active) return;
            if (image==null) {
                closePicture();
                Toast.makeText(getContext(),"Иллюстрация недоступна",Toast.LENGTH_SHORT).show();
            } else active.show(image);
        });
    }

    boolean closePicture() {
        if (viewer==null) return false;
        removeView(viewer);
        viewer=null;
        paper.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        markers.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        requestFocus();
        return true;
    }

    private boolean pictureTap(float x,float y) {
        if (!(text.getText() instanceof android.text.Spanned)) return false;
        android.text.Spanned shown=(android.text.Spanned)text.getText();
        float px=x-text.getTotalPaddingLeft(), py=y+scroll.getScrollY()-text.getTotalPaddingTop();
        for (PictureSpan hit : shown.getSpans(0,shown.length(),PictureSpan.class)) {
            if (hit.bounds.contains(px,py)) {
                actions.picture(hit.item);
                return true;
            }
        }
        return false;
    }

    void note(String label, String value, int markerBottom) {
        if (sheet != null) return;
        panels(false);
        sheet = new NoteSheet(getContext(),style,paper,markerBottom,label,value,this::closeNote);
        paper.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        markers.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        addView(sheet,new LayoutParams(-1,-1));
        sheet.requestFocus();
        sheet.announceForAccessibility("Сноска " + label);
    }

    void closeNote() {
        if (sheet == null) return;
        removeView(sheet);
        sheet = null;
        paper.setTranslationY(0);
        paper.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        markers.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        requestFocus();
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
        update(book,at,book.pictures.visual(at),mode,hasPrevious,canUndo);
    }

    void update(Fb2 book,int at,int visual,String mode,boolean hasPrevious,boolean canUndo) {
        if (opened!=book) stopCounting();
        opened = book;
        anchor = at;
        visualAnchor=visual;
        readingMode=mode;
        chapter.setText(heading(at));
        if (!tracking) {
            position.setMax(book.text.length());
            position.setProgress(at);
            preview(at);
        }
        enable(previous, hasPrevious);
        enable(next, at < book.text.length());
        enable(backtrack, canUndo);
    }

    private String heading(int at) {
        int i = ReadingPlace.chapter(opened.chapters, at);
        return i >= 0 ? opened.chapters.get(i).title : "Начало книги";
    }

    private String percentage(int at) {
        return String.format(Locale.US, "%.2f%%", 100.0 * at / opened.text.length());
    }

    private void stopCounting() {
        if (counter!=null) counter.close();
        counter=null;
    }

    @Override protected void onDetachedFromWindow() {
        stopCounting();
        super.onDetachedFromWindow();
    }

    private String progressText(int at,int visual) {
        if (style.progressMode==ReaderStyle.PERCENT) return percentage(at);
        if (counter==null && isAttachedToWindow() && scroll.getWidth()>0 && scroll.getHeight()>0) {
            PageIndex.Measure measure=PageFlow.counter(opened,text,scroll.getWidth(),scroll.getHeight(),
                    dp(style.indent),style.hyphenate);
            counter=new PageCounter(opened.pictures.length(opened.text),measure,this::refreshProgress);
        }
        String number=counter==null ? "…" : counter.label(visual);
        if (style.progressMode==ReaderStyle.PAGES && !number.isEmpty()) return number;
        return style.progressLabel(percentage(at),number);
    }

    private void refreshProgress() {
        if (tracking) {
            status.setText(progressText(previewAt,opened.pictures.visual(previewAt)));
            return;
        }
        String progressText=progressText(anchor,visualAnchor);
        status.setText(progressText);
        String time=style.showFooterTime ? opened.time.book(anchor) : "";
        percent.setText(style.showFooterTime ? progressText + " · " + time : progressText);
        percent.setContentDescription(progressText + ", " + readingMode
                + (style.showFooterTime ? ", до конца книги " + time : ""));
    }

    private void preview(int at) {
        previewAt=at;
        caption.setText(heading(at));
        refreshProgress();
        if (style.showMenuTime) {
            String estimate=opened.time.chapter(opened.chapters,at);
            chapterTime.setText(estimate.isEmpty() ? "" : "Глава " + estimate);
            bookTime.setText("Книга " + opened.time.book(at));
        }
        progress.setScaleX(ReadingPlace.chapterProgress(opened.chapters, at, opened.text.length()) / 1000f);
    }

    private void enable(View button, boolean enabled) {
        button.setEnabled(enabled);
        button.setAlpha(enabled ? 1f : .32f);
    }

    boolean isOpen() { return open; }
    void toggle() { if (!overlay()) panels(!open); }
    void panels(boolean visible) {
        turn.reset();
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

    private static final int BACK = 0, TOC = 1, PREVIOUS = 2, NEXT = 3, UNDO = 4, MARK = 5, SEARCH = 6, SYNC = 7;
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
                if (kind == SYNC) {
                    for (int i = 0; i < 2; i++) {
                        canvas.drawArc(orbit, 195, 135, false, pen);
                        canvas.drawLine(7.8f, -4.5f, 7.8f, -10, pen);
                        canvas.drawLine(7.8f, -4.5f, 2.3f, -4.5f, pen);
                        canvas.rotate(180);
                    }
                } else if (kind == SEARCH) {
                    canvas.drawCircle(-2, -2, 7, pen);
                    canvas.drawLine(3, 3, 10, 10, pen);
                } else if (kind == MARK) {
                    canvas.drawLine(-7, -10, 7, -10, pen);
                    canvas.drawLine(-7, -10, -7, 10, pen);
                    canvas.drawLine(7, -10, 7, 10, pen);
                    canvas.drawLine(-7, 10, 0, 5, pen);
                    canvas.drawLine(7, 10, 0, 5, pen);
                } else if (kind == TOC) {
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
            final RectF orbit = new RectF(-9, -9, 9, 9);
            final RectF curve = new RectF(-2.5f, -3, 8.5f, 8);
        };
        icon.setWillNotDraw(false);
        bind(icon, description, run);
        return icon;
    }

    /** Only an extra drag starting at the edge can cross a text window. */
    private final class ReadingScroll extends ScrollView {
        private float downX, downY;
        private boolean tap, single, atStart, atEnd, edgeCandidate, dimming;
        private float lightY, lightValue;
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
                turn.reset();
                edgeCandidate = style.edge && !open && x < dp(24);
                if (edgeCandidate) {
                    float override=actions.windowLight();
                    lightValue=override>=0 ? override*100f :
                            style.brightness>=0 ? style.brightness : ReaderStyle.systemLight(getContext());
                    lightY=y;
                }
                downX = x;
                downY = y;
                single = tap = true;
                atStart = !canScrollVertically(-1);
                atEnd = !canScrollVertically(1);
            } else if (action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_CANCEL) {
                turn.reset();
                single = tap = false;
            }
            if (Math.abs(x-downX) > slop || Math.abs(y-downY) > slop) tap = false;
            if (edgeCandidate && single && !tap && !dimming && action == MotionEvent.ACTION_MOVE) {
                edgeCandidate = false;
                if (Math.abs(y-downY) > 1.5f * Math.abs(x-downX)) {
                    dimming = true;
                    if (!paged) {
                        MotionEvent cancel = MotionEvent.obtain(event);
                        cancel.setAction(MotionEvent.ACTION_CANCEL);
                        super.dispatchTouchEvent(cancel);
                        cancel.recycle();
                    }
                }
            }
            if (dimming) {
                // Accumulate deltas only. Reversing at either limit responds immediately.
                if (single) {
                    lightValue=Math.max(5f,Math.min(100f,lightValue+(lightY-y)*100f/Math.max(1,getHeight())));
                    lightY=y;
                    int level=Math.round(lightValue);
                    actions.light(level,action==MotionEvent.ACTION_UP);
                    lightLevel.setText("Яркость  " + level + "%");
                } else actions.light(style.brightness,false);
                dimming=single && action!=MotionEvent.ACTION_UP;
                lightLevel.setVisibility(dimming ? VISIBLE : GONE);
                return true;
            }
            if (action == MotionEvent.ACTION_UP && single && tap &&
                    event.getEventTime()-event.getDownTime()<ViewConfiguration.getLongPressTimeout()
                    && (markers.tap(x,y) || pictureTap(x,y))) {
                if (!paged) {
                    MotionEvent cancel = MotionEvent.obtain(event);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(cancel);
                    cancel.recycle();
                }
                return true;
            }
            if (paged) {
                float dx=x-downX, dy=y-downY;
                if (style.animate && !open && single && !tap && action==MotionEvent.ACTION_MOVE) {
                    if (Math.abs(dx)>slop && (turn.active() || Math.abs(dx)>Math.abs(dy)*1.5f))
                        follow(dx);
                    else if (turn.active()) turn.drag(dx);
                }
                if (action == MotionEvent.ACTION_UP && single) {
                    boolean click = tap && event.getEventTime() - event.getDownTime() < ViewConfiguration.getLongPressTimeout();
                    if (open) {
                        if (click) panels(false);
                        return true;
                    }
                    int threshold=Math.max(slop*2,dp(36));
                    boolean slow=event.getEventTime()-event.getDownTime()>250;
                    if (slow && style.animate) threshold=Math.max(threshold,getWidth()/4);
                    int direction=ReadingPlace.pageGesture(x,dx,dy,getWidth(),threshold,click,mirror);
                    if (direction!=0) {
                        if (turn.dragging(direction)) turn.drag(dx);
                        actions.move(direction);
                    } else if (click) performClick();
                    // A rejected gesture or a blocked turn returns to the same anchor.
                    turn.retract();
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
