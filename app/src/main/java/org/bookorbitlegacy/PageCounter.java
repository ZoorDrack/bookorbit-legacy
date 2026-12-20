package org.bookorbitlegacy;

import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** One layout generation. The UI requests only the latest position, even during a drag. */
final class PageCounter {
    private static final ExecutorService WORKER=Executors.newSingleThreadExecutor(task ->
            new Thread(() -> {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
                task.run();
            },"BookOrbit-pages"));

    private final Handler ui=new Handler(Looper.getMainLooper());
    private final Runnable changed;
    private final int length;
    private final PageIndex.Measure measure;
    private Future<?> pending;
    private boolean closed,failed;
    private PageIndex index;
    private PageIndex.Block block,previous;

    PageCounter(int length,PageIndex.Measure measure,Runnable changed) {
        this.length=length;
        this.measure=measure;
        this.changed=changed;
    }

    // Called on the UI thread. A cache miss never measures text here.
    String label(int at) {
        if (failed || closed) return "";
        if (index!=null) {
            int number=at<=0 ? 1 : at>=length ? index.total : block.number(at);
            if (number==0 && previous!=null) number=previous.number(at);
            if (number!=0) return number+" из "+index.total;
        }
        if (pending==null) {
            PageIndex ready=index;
            pending=WORKER.submit(() -> {
                try {
                    PageIndex pages=ready==null ? new PageIndex(length,measure) : ready;
                    PageIndex.Block loaded=pages.block(Math.min(length-1,Math.max(0,at)));
                    ui.post(() -> {
                        if (closed) return;
                        pending=null;
                        index=pages;
                        previous=block;
                        block=loaded;
                        // Re-read the current position. It may have changed during counting.
                        changed.run();
                    });
                } catch (CancellationException ignored) {
                    // The view was replaced or resized.
                } catch (RuntimeException error) {
                    ui.post(() -> {
                        if (closed) return;
                        failed=true;
                        pending=null;
                        changed.run();
                    });
                }
            });
        }
        return "…";
    }

    void close() {
        closed=true;
        if (pending!=null) pending.cancel(true);
    }
}
