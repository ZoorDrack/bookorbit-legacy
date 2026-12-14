package org.bookorbitlegacy;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A private outbox per server and user. Only time and session percentages, never text or CFI. */
final class SessionQueue implements ReadingSession.Sink {
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private final SharedPreferences pending;
    interface Upload { void send(ReadingSession.Snapshot snapshot) throws Exception; }
    private final Upload upload;
    private boolean running, again;
    private volatile boolean stopped;
    private volatile String problem;

    SessionQueue(Context context, String scope, Upload upload) {
        if (scope.isEmpty()) throw new IllegalArgumentException("Empty profile");
        pending = context.getSharedPreferences("sessions_" + scope, Context.MODE_PRIVATE);
        this.upload = upload;
    }

    @Override public void save(ReadingSession.Snapshot snapshot) {
        synchronized (pending) {
            pending.edit().putString(snapshot.id, snapshot.encode()).apply();
        }
    }

    int count() { return pending.getAll().size(); }

    String status() {
        int waiting = count();
        String error = problem;
        return "В очереди: " + waiting + (waiting == 0 ? "" : upload == null
                ? " · отправка после входа" : error == null ? "" : " · " + error);
    }

    void stop() { stopped = true; }

    synchronized void flush() {
        if (stopped || upload == null || count() == 0) return;
        if (running) {
            again = true;
            return;
        }
        running = true;
        WORKER.execute(() -> {
            try {
                drain();
            } finally {
                synchronized (SessionQueue.this) {
                    running = false;
                    if (again) {
                        again = false;
                        flush();
                    }
                }
            }
        });
    }

    private void drain() {
        problem = null;
        Map<String,?> batch = pending.getAll();
        // Wait off the UI thread for outstanding apply() writes before the first POST.
        if (!pending.edit().commit()) {
            problem = "ошибка сохранения";
            return;
        }
        // SharedPreferences has no ordering. Replay older sessions before newer ones.
        ArrayList<ReadingSession.Snapshot> ordered = new ArrayList<>();
        for (Map.Entry<String,?> entry : batch.entrySet()) {
            try {
                if (!(entry.getValue() instanceof String)) throw new IllegalArgumentException();
                ordered.add(ReadingSession.Snapshot.decode(entry.getKey(), (String)entry.getValue()));
            } catch (IllegalArgumentException damaged) {
                problem = "ошибка данных";
            }
        }
        Collections.sort(ordered, (a,b) -> Long.compare(a.end,b.end));
        for (ReadingSession.Snapshot snapshot : ordered) {
            if (stopped) return;
            String id = snapshot.id;
            String data = (String)batch.get(id);
            synchronized (pending) {
                if (data == null || !data.equals(pending.getString(id, null))) continue;
            }
            try {
                upload.send(snapshot);
                synchronized (pending) {
                    // A close or a newer checkpoint can arrive while a POST is in flight.
                    if (data.equals(pending.getString(id, null))) pending.edit().remove(id).apply();
                }
            } catch (Api.HttpError error) {
                problem = "HTTP " + error.code;
                // A single inaccessible file must not block other books.
                if (error.code != 400 && error.code != 403 && error.code != 404) return;
            } catch (IllegalArgumentException damaged) {
                problem = "ошибка данных";
            } catch (Exception unavailable) {
                problem = "повтор при подключении";
                return;
            }
        }
    }
}
