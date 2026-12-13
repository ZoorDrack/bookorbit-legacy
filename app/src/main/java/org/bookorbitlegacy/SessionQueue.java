package org.bookorbitlegacy;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A private outbox per server and user. No credentials, book text or reading positions. */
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
        for (Map.Entry<String,?> entry : batch.entrySet()) {
            if (stopped) return;
            String id = entry.getKey();
            String data = (String)entry.getValue();
            try {
                upload.send(ReadingSession.Snapshot.decode(id, data));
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
