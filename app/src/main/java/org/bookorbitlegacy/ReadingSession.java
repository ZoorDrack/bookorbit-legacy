package org.bookorbitlegacy;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.UUID;

/** One opening of a file. Only elapsed time advances the clock, never wall-clock changes. */
final class ReadingSession {
    static final long IDLE = 5 * 60_000L;
    static final int MIN_SECONDS = 10;
    interface Sink { void save(Snapshot snapshot); }

    static final class Snapshot {
        final String id;
        final int fileId, seconds;
        final long start, end;

        Snapshot(String id, int fileId, long start, long end, int seconds) {
            if (fileId <= 0 || seconds < MIN_SECONDS || end - start < seconds * 1000L)
                throw new IllegalArgumentException("Invalid session");
            this.id = UUID.fromString(id).toString();
            this.fileId = fileId;
            this.start = start;
            this.end = end;
            this.seconds = seconds;
        }

        String encode() { return fileId + ":" + start + ":" + end + ":" + seconds; }

        static Snapshot decode(String id, String data) {
            String[] parts = data.split(":");
            if (parts.length != 4) throw new IllegalArgumentException("Invalid session");
            return new Snapshot(id, Integer.parseInt(parts[0]), Long.parseLong(parts[1]),
                    Long.parseLong(parts[2]), Integer.parseInt(parts[3]));
        }

        static String utc(long timestamp) {
            SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
            iso.setTimeZone(TimeZone.getTimeZone("UTC"));
            return iso.format(new Date(timestamp));
        }
    }

    private final int fileId;
    private final Sink sink;
    private String id;
    private long started, wallStart, active, last, deadline;
    private int saved;
    private boolean visible;

    ReadingSession(int fileId, Sink sink) {
        this.fileId = fileId;
        this.sink = sink;
    }

    void resume(long now, long wall) {
        if (visible) return;
        visible = true;
        // A brief interruption keeps the same id but contributes no seconds.
        if (id != null && now - last >= IDLE) id = null;
        last = now;
        activity(now, wall);
    }

    void activity(long now, long wall) {
        if (!visible) return;
        advance(now);
        if (id == null) {
            id = UUID.randomUUID().toString();
            wallStart = wall;
            started = last = now;
            active = saved = 0;
        }
        deadline = now + IDLE;
    }

    private void advance(long now) {
        if (!visible || id == null) return;
        long until = Math.min(now, deadline);
        active += Math.max(0, until - last);
        last = until;
        if (now >= deadline) {
            save();
            id = null;
        }
    }

    private void save() {
        int seconds = (int)(active / 1000);
        if (id == null || seconds < MIN_SECONDS || seconds <= saved) return;
        sink.save(new Snapshot(id, fileId, wallStart, wallStart + (last - started), seconds));
        saved = seconds;
    }

    void checkpoint(long now) {
        advance(now);
        save();
    }

    void pause(long now) {
        if (!visible) return;
        checkpoint(now);
        visible = false;
    }

    int seconds(long now) {
        long extra = !visible || id == null ? 0 : Math.max(0, Math.min(now, deadline) - last);
        return id == null ? 0 : (int)((active + extra) / 1000);
    }
}
