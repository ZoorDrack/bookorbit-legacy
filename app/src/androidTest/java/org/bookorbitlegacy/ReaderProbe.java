package org.bookorbitlegacy;

import android.app.Instrumentation;
import android.content.*;
import android.content.pm.ActivityInfo;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.concurrent.atomic.AtomicReference;

/** Starts the actual Activity with a private demo profile on the disposable emulator. */
final class ReaderProbe {
    private final Instrumentation test;
    private MainActivity activity;
    private ReaderPane pane;
    private int y, height;
    private static final String POSITION = "demo_42_offset";

    ReaderProbe(Instrumentation test) { this.test = test; }

    private interface Condition { boolean ready(); }

    private void await(String stage, Condition condition) {
        long end = SystemClock.uptimeMillis() + 8000;
        do {
            AtomicReference<Throwable> error = new AtomicReference<>();
            boolean[] done = new boolean[1];
            test.runOnMainSync(() -> {
                try { done[0] = condition.ready(); }
                catch (Throwable ex) { error.set(ex); }
            });
            if (error.get() != null) throw new AssertionError(stage, error.get());
            if (done[0]) return;
            SystemClock.sleep(60);
        } while (SystemClock.uptimeMillis() < end);
        throw new AssertionError("Reader timed out at " + stage);
    }

    private View page() {
        return ((ViewGroup)activity.findViewById(android.R.id.content)).getChildAt(0);
    }

    private void tap() {
        float x = pane.getWidth() / 2f, y = pane.getHeight() / 2f;
        long now = SystemClock.uptimeMillis();
        for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
            MotionEvent event = MotionEvent.obtain(now,now,action,x,y,0);
            pane.dispatchTouchEvent(event);
            event.recycle();
        }
    }

    private View find(View view, String name) {
        if (name.equals(view.getContentDescription())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View result = find(group.getChildAt(i), name);
                if (result != null) return result;
            }
        }
        return null;
    }

    private boolean visible(int offset) {
        if (pane.text.getLayout() == null) return false;
        int line = pane.text.getLayout().getLineForOffset(offset);
        int y = pane.text.getLayout().getLineTop(line) + pane.text.getTotalPaddingTop() - pane.scroll.getScrollY();
        return y >= 0 && y < pane.scroll.getHeight();
    }

    private static void layout(ReaderPane target, int width, int height) {
        target.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        target.layout(0,0,width,height);
    }

    private static int firstLine(ReaderPane target) {
        int y = Math.max(0, target.scroll.getScrollY() - target.text.getTotalPaddingTop());
        android.text.Layout layout = target.text.getLayout();
        return layout.getLineStart(layout.getLineForVertical(y));
    }

    /** Exercise real KitKat View measurement in both orientations without changing device density. */
    private void checkLayout(int w, int h, int font, boolean night) {
        float density = activity.getResources().getDisplayMetrics().density;
        int width = Math.round(w * density), height = Math.round(h * density);
        ReaderPane target = new ReaderPane(activity, "Название книги с очень длинным заголовком",
                night, font, true, "Без скачивания", new ReaderPane.Actions() {
                    public void leave() {}
                    public void contents() {}
                    public void appearance() {}
                    public void sync() {}
                    public void move(int direction) {}
                    public void scrolled(ScrollView source) {}
                    public void undo() {}
                });
        target.text.setText(pane.text.getText().subSequence(0, 1800));
        target.update(fixture, 100, "Без скачивания", true, true);
        layout(target,width,height);
        target.scroll.scrollTo(0, Math.round(120 * density));
        int before = firstLine(target), viewport = target.scroll.getHeight();
        target.panels(true);
        layout(target,width,height);
        if (viewport != target.scroll.getHeight() || firstLine(target) != before)
            throw new AssertionError("Opening controls moved the text");
        for (String label : new String[]{"К списку книг", "Оглавление", "Оформление", "К предыдущему фрагменту",
                "Вернуться к прежнему месту", "Синхронизация", "К следующему фрагменту"}) {
            View button = find(target, label);
            android.graphics.Rect area = new android.graphics.Rect(0,0,button.getWidth(),button.getHeight());
            target.offsetDescendantRectToMyCoords(button, area);
            int min = Math.round(48 * density);
            if (area.width() < min || area.height() < min || area.left < 0 || area.top < 0
                    || area.right > width || area.bottom > height)
                throw new AssertionError(label + " outside touch bounds " + area);
            if (button instanceof Button) {
                Button b = (Button)button;
                if (b.getLayout().getHeight() > b.getHeight() || b.getLayout().getLineWidth(0) > b.getWidth())
                    throw new AssertionError("Label clipped: " + label);
            }
        }
        target.panels(false);
        layout(target,width,height);
        if (firstLine(target) != before) throw new AssertionError("Closing controls moved the text");
    }

    private Fb2 fixture;

    private void checkMatrix() {
        for (int[] size : new int[][]{{320,480},{480,320},{600,960},{960,600}}) {
            for (int font : new int[]{14,22,40}) {
                for (boolean night : new boolean[]{false,true}) {
                    await("layout " + size[0] + "x" + size[1] + " font " + font + " night " + night, () -> {
                        checkLayout(size[0], size[1], font, night);
                        return true;
                    });
                }
            }
        }
    }

    void check(File sample, Fb2 demoBook) throws Exception {
        fixture = demoBook;
        Context app = test.getTargetContext();
        File dir = new File(app.getFilesDir(), "demo");
        if (!dir.mkdirs() && !dir.isDirectory()) throw new AssertionError("Test directory");
        if (!sample.renameTo(new File(dir, "42.fb2"))) throw new AssertionError("Test fixture");
        SharedPreferences prefs = app.getSharedPreferences("legacy", Context.MODE_PRIVATE);
        int start = 1321;
        if (!prefs.edit().putString("scope","demo").putString("demo_42_name","Тест")
                .putBoolean("pages",false).putBoolean("readerHint",true).putInt(POSITION,start).commit()) throw new AssertionError("Test state");
        Intent intent = new Intent(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        activity = (MainActivity)test.startActivitySync(intent);
        await("home", () -> {
            ViewGroup home = (ViewGroup)((ScrollView)page()).getChildAt(0);
            for (int i = 0; i < home.getChildCount(); i++) {
                View item = home.getChildAt(i);
                if (item instanceof Button && "Скачанные книги".contentEquals(((Button)item).getText()))
                    return item.performClick();
            }
            return false;
        });
        await("library", () -> {
            ViewGroup listScreen = (ViewGroup)page();
            ListView list = (ListView)listScreen.getChildAt(listScreen.getChildCount()-1);
            return list.getChildCount() > 0 && list.performItemClick(list.getChildAt(0),0,0);
        });
        await("initial offset", () -> {
            if (!(page() instanceof ReaderPane)) return false;
            pane = (ReaderPane)page();
            return !pane.isOpen() && pane.scroll.getScrollY() > 0 && visible(start);
        });
        test.waitForIdleSync();
        checkMatrix();
        await("center tap", () -> {
            y = pane.scroll.getScrollY();
            height = pane.scroll.getHeight();
            tap();
            if (!pane.isOpen()) throw new AssertionError("Menu not opened");
            return true;
        });
        test.waitForIdleSync();
        await("overlay", () -> {
            View next = find(pane, "К следующему фрагменту");
            if (next.getWidth() == 0) return false;
            if (height != pane.scroll.getHeight() || y != pane.scroll.getScrollY())
                throw new AssertionError("Overlay moved the viewport");
            return next.performClick();
        });
        await("new window", () -> !pane.isOpen() && prefs.getInt(POSITION,0) == 9000);
        test.waitForIdleSync();
        await("backtrack", () -> {
            if (!pane.isOpen()) tap();
            View undo = find(pane, "Вернуться к прежнему месту");
            return undo.isEnabled() && undo.performClick();
        });
        await("restored", () -> prefs.getInt(POSITION,0) == start && visible(start) && !pane.isOpen());
        test.runOnMainSync(() -> activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE));
        await("landscape", () -> pane.getWidth() > pane.getHeight() && visible(start)
                && prefs.getInt(POSITION,0) == start);
        test.waitForIdleSync();
        await("back closes menu", () -> {
            tap();
            if (!pane.isOpen()) throw new AssertionError("Menu closed");
            activity.onBackPressed();
            if (pane.isOpen() || page() != pane) throw new AssertionError("Back skipped overlay");
            activity.onBackPressed();
            if (!(page() instanceof LinearLayout) || prefs.getInt(POSITION,0) != start)
                throw new AssertionError("Lost position or source list");
            return true;
        });
        checkPages(prefs, start);
    }

    private void gesture(float from, float to) {
        float width = pane.getWidth(), y = pane.getHeight() / 2f;
        long now = SystemClock.uptimeMillis();
        for (int step=0; step<3; step++) {
            int action = step==0 ? MotionEvent.ACTION_DOWN : step==1 ? MotionEvent.ACTION_MOVE : MotionEvent.ACTION_UP;
            MotionEvent event = MotionEvent.obtain(now,now+step*30,action,
                    width * (from + (to-from)*step/2f),y,0);
            pane.dispatchTouchEvent(event);
            event.recycle();
        }
    }

    private void checkPages(SharedPreferences prefs, int start) {
        prefs.edit().putBoolean("pages",true).putBoolean("volume",true)
                .putBoolean("pageHint",true).putInt("font",40).apply();
        await("reopen paginated", () -> {
            ViewGroup listScreen = (ViewGroup)page();
            ListView list = (ListView)listScreen.getChildAt(listScreen.getChildCount()-1);
            return list.getChildCount() > 0 && list.performItemClick(list.getChildAt(0),0,0);
        });
        await("first page", () -> {
            if (!(page() instanceof ReaderPane)) return false;
            pane = (ReaderPane)page();
            return pane.text.length() > 0 && pane.text.getHeight() > 0 && pane.scroll.getScrollY() == 0;
        });
        test.waitForIdleSync();
        await("page gestures", () -> {
            if (prefs.getInt(POSITION,-1) != start || !fixture.text.startsWith(pane.text.getText().toString(),start))
                throw new AssertionError("Page did not start at anchor");
            if (pane.text.getHeight() > pane.scroll.getHeight()) throw new AssertionError("Partial last line");
            gesture(.9f,.9f);
            int next = prefs.getInt(POSITION,-1);
            if (next <= start) throw new AssertionError("Right tap");
            gesture(.15f,.85f);
            if (prefs.getInt(POSITION,-1) != start) throw new AssertionError("Right swipe");
            activity.onKeyDown(KeyEvent.KEYCODE_VOLUME_DOWN,new KeyEvent(0,KeyEvent.KEYCODE_VOLUME_DOWN));
            activity.onKeyUp(KeyEvent.KEYCODE_VOLUME_DOWN,new KeyEvent(1,KeyEvent.KEYCODE_VOLUME_DOWN));
            if (prefs.getInt(POSITION,-1) != next) throw new AssertionError("Volume");
            gesture(.1f,.1f);
            if (prefs.getInt(POSITION,-1) != start) throw new AssertionError("Left tap");
            tap();
            gesture(.8f,.2f);
            if (prefs.getInt(POSITION,-1) != start) throw new AssertionError("Swipe under menu");
            pane.panels(false);
            return true;
        });
        await("100 page turns", () -> {
            StringBuilder sample = new StringBuilder();
            while (sample.length() < 50000) sample.append("Текст страницы 😀. Короткая строка. Длинная строка для проверки переноса.\n");
            String source = sample.toString();
            float density = activity.getResources().getDisplayMetrics().density;
            PageFlow flow = new PageFlow(source, 1, pane.text, (int)(320*density), (int)(400*density));
            int[] starts = new int[101];
            for (int i=0; i<100; i++) {
                starts[i] = flow.start();
                int end = flow.end();
                if (end <= flow.start() || Fb2Positions.isLowSurrogate(source.charAt(flow.start()))
                        || !source.startsWith(flow.displayed(), flow.start()) || !flow.turn(1) || flow.start() != end)
                    throw new AssertionError("Gap or broken character on page " + i);
            }
            for (int i=99; i>=0; i--)
                if (!flow.turn(-1) || flow.start() != starts[i]) throw new AssertionError("Reverse page " + i);
            if (!flow.turn(-1) || flow.start()!=0 || !flow.turn(1) || flow.start()!=1)
                throw new AssertionError("Previous page before initial anchor");
            return true;
        });
        test.runOnMainSync(() -> activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT));
        await("portrait page", () -> pane.getWidth() < pane.getHeight() && prefs.getInt(POSITION,-1)==start
                && pane.text.length()>0 && fixture.text.startsWith(pane.text.getText().toString(),start));
        test.runOnMainSync(() -> activity.finish());
    }
}
