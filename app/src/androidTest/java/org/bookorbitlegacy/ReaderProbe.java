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

    void check(File sample) throws Exception {
        Context app = test.getTargetContext();
        File dir = new File(app.getFilesDir(), "demo");
        if (!dir.mkdirs() && !dir.isDirectory()) throw new AssertionError("Test directory");
        if (!sample.renameTo(new File(dir, "42.fb2"))) throw new AssertionError("Test fixture");
        SharedPreferences prefs = app.getSharedPreferences("legacy", Context.MODE_PRIVATE);
        int start = 1321;
        if (!prefs.edit().putString("scope","demo").putString("demo_42_name","Тест")
                .putBoolean("readerHint",true).putInt(POSITION,start).commit()) throw new AssertionError("Test state");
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
            activity.finish();
            return true;
        });
    }
}
