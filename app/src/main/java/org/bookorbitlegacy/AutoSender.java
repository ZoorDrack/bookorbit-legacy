package org.bookorbitlegacy;

import android.os.Handler;
import android.os.Looper;

/** Main-thread scheduler for one open book. Only the latest unsent point can be pending. */
final class AutoSender {
    interface Listener {
        void finished(boolean sent, Exception error);
    }

    static final long DELAY = 5000L;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ProgressSync.Session session;
    private final Listener listener;
    private final Runnable due = this::send;
    private ProgressSync.Ticket pending, active;
    private boolean ready, stopped, paused;
    private int anchor;
    private long delay = DELAY;

    void delaySeconds(int seconds) {
        delay = 1000L * seconds;
        if (!stopped && pending != null) {
            ready=false;
            ui.removeCallbacks(due);
            ui.postDelayed(due,delay);
        }
    }

    AutoSender(ProgressSync.Session session, int at, Listener listener) {
        this.session = session;
        this.listener = listener;
        anchor = at;
    }

    void moved(int at) {
        if (stopped) return;
        cancelPending();
        if (at <= anchor) return;
        pending = new ProgressSync.Ticket(at);
        ui.postDelayed(due, delay);
    }

    void cancelPending() {
        ui.removeCallbacks(due);
        if (active != null) active.cancelled = true;
        pending = null;
        ready = false;
    }

    void stop() {
        stopped = true;
        cancelPending();
    }

    void pause() { paused = true; }

    void resume() {
        paused = false;
        if (ready) send();
    }

    boolean sending() { return active != null; }

    boolean flush() {
        ui.removeCallbacks(due);
        send();
        return sending();
    }

    private void send() {
        if (stopped || pending == null) return;
        if (active != null || paused) {
            ready = true;
            return;
        }
        ProgressSync.Ticket ticket = active = pending;
        ready = false;
        pending = null;
        new Thread(() -> {
            try {
                boolean saved = session.send(ticket);
                ui.post(() -> complete(ticket, saved, null));
            } catch (Exception e) {
                ui.post(() -> complete(ticket, false, e));
            }
        }, "BookOrbit-position").start();
    }

    private void complete(ProgressSync.Ticket ticket, boolean saved, Exception error) {
        active = null;
        if (stopped) return;
        if (error != null) stop();
        if (saved) anchor = ticket.offset;
        if (ready) send();
        listener.finished(saved, error);
    }
}
