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
    interface Position { double percent(); }

    static final class Snapshot {
        final String id;
        final int fileId, seconds;
        final long start, end;
        // Both absent only in pending records from versions through 0.0.23.
        final Double endProgress, progressDelta;

        Snapshot(String id, int fileId, long start, long end, int seconds,
                 Double endProgress, Double progressDelta) {
            if ((endProgress == null) != (progressDelta == null)
                    || (endProgress != null && (!(endProgress >= 0 && endProgress <= 100)
                    || !(progressDelta >= -100 && progressDelta <= 100)
                    || endProgress-progressDelta < -0.0001 || endProgress-progressDelta > 100.0001)))
                throw new IllegalArgumentException("Invalid session progress");
            if (fileId <= 0 || seconds < MIN_SECONDS || end - start < seconds * 1000L)
                throw new IllegalArgumentException("Invalid session");
            this.id = UUID.fromString(id).toString();
            this.fileId = fileId;
            this.start = start;
            this.end = end;
            this.seconds = seconds;
            this.endProgress = endProgress;
            this.progressDelta = progressDelta;
        }

        String encode() {
            String time = fileId + ":" + start + ":" + end + ":" + seconds;
            return endProgress == null ? time : time + ":" + endProgress + ":" + progressDelta;
        }

        static Snapshot decode(String id, String data) {
            String[] parts = data.split(":", -1);
            if (parts.length != 4 && parts.length != 6) throw new IllegalArgumentException("Invalid session");
            return new Snapshot(id, Integer.parseInt(parts[0]), Long.parseLong(parts[1]),
                    Long.parseLong(parts[2]), Integer.parseInt(parts[3]),
                    parts.length == 6 ? Double.valueOf(parts[4]) : null,
                    parts.length == 6 ? Double.valueOf(parts[5]) : null);
        }

        static String utc(long timestamp) {
            SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
            iso.setTimeZone(TimeZone.getTimeZone("UTC"));
            return iso.format(new Date(timestamp));
        }
    }

    private final int fileId;
    private final Sink sink;
    private final Position position;
    private double startProgress;
    private String id;
    private long started, wallStart, active, last, deadline;
    private int saved;
    private boolean visible;

    ReadingSession(int fileId, Sink sink, Position position) {
        this.fileId = fileId;
        this.sink = sink;
        this.position = position;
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
            startProgress = position.percent();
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
        // BookOrbit replaces the same UUID only when its duration grows.
        // Each checkpoint therefore carries the net change since this UUID began.
        double reached = position.percent();
        double change = Math.round((reached - startProgress) * 10000.0) / 10000.0;
        sink.save(new Snapshot(id, fileId, wallStart, wallStart + (last - started), seconds,
                reached, change));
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
