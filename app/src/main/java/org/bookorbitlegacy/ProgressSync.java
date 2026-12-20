package org.bookorbitlegacy;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Locale;
import java.util.Objects;
import java.util.TimeZone;
import org.json.JSONArray;
import org.json.JSONObject;

/** A single proposed FB2 move, bound to a login, file and server revision. */
final class ProgressSync {
    private static final String EMPTY = "1970-01-01T00:00:00.000Z";
    private static final String CHANGED = "Позиция сервера изменилась. Отправка отменена. Сравни места заново.";
    private static final String INVALID = "Не удалось проверить позицию сервера. Отправка заблокирована.";
    private final Api api;
    private final int fileId, userId;
    private final String cfi;
    private final Remote before;
    final double percentage;
    private boolean consumed;
    private Remote confirmed;

    private ProgressSync(Api api, int fileId, String cfi, double percentage, Remote before) {
        this.api = api;
        this.fileId = fileId;
        this.userId = api.userId;
        this.cfi = cfi;
        this.percentage = percentage;
        this.before = before;
    }

    static ProgressSync prepare(Api api, int id, Fb2 book, int offset, File cached) throws Exception {
        if (api.userId <= 0 || id <= 0) throw new IOException("Сначала войди на сервер");
        String cfi = book.positions.encode(offset, book.text);
        if (offset <= 0 || cfi == null) throw new IOException(
                "Для этой строки нет точного CFI. Прокрути до обычного абзаца. Отправки по одному проценту нет.");
        double percent = 100.0 * offset / book.text.length();
        Remote old = read(api, id);
        if (old.cfi != null) {
            int at = book.positions.resolve(old.cfi, book.text);
            if (at < 0) throw new UnknownCfi();
            if (at == offset) throw new IOException("На сервере уже сохранено это место.");
            if (at > offset || old.percentage > percent) throw new IOException(
                    "Сервер впереди по CFI или проценту. Перезапись назад запрещена.");
        }
        if (cached != null) api.verifyCached(id, cached);
        return new ProgressSync(api, id, cfi, percent, old);
    }

    String description() {
        String server = before.cfi == null ? "позиции нет" : String.format(Locale.US, "%.2f%%", before.percentage);
        return String.format(Locale.US, "Планшет %.2f%% · по CFI\nСервер · %s", percentage, server)
                + (before.narration.present() ? "\n\nЕсть позиция прослушивания. Legacy отправит только место в тексте и проверит метку прослушивания." : "")
                + "\n\nBookOrbit может обновить статус книги и связанную аудиокнигу.";
    }

    JSONObject body() throws Exception {
        // BookOrbit preserves omitted narration fields. Never send null or replay a stale marker.
        JSONObject write = new JSONObject().put("fileId", fileId).put("kind", "text")
                .put("percentage", percentage).put("editedAt", before.revision)
                .put("text", new JSONObject().put("cfi", cfi));
        return new JSONObject().put("writes", new JSONArray().put(write));
    }

    synchronized void confirm() throws Exception {
        confirm(null);
    }

    private synchronized void confirm(Ticket ticket) throws Exception {
        if (consumed || api.userId != userId) throw new IOException(CHANGED);
        consumed = true;
        Remote fresh = read(api, fileId);
        if (!before.narration.same(fresh.narration))
            throw new MarkerIssue("Позиция прослушивания изменилась. Отправка отменена. Сравни места заново.");
        if (!before.sameText(fresh) || api.userId != userId) throw new IOException(CHANGED);
        if (ticket != null && ticket.cancelled) return;
        try {
            JSONObject result = single(api.sendPosition(this), "results", fileId);
            if ("superseded".equals(result.optString("status"))) throw new Conflict();
            if (!"saved".equals(result.optString("status"))) throw new IOException();
            Remote saved = new Remote(result.getJSONObject("progress"), fileId);
            if (!cfi.equals(saved.cfi)) throw new IOException();
            Remote checked = read(api, fileId);
            if (!before.narration.same(saved.narration) || !before.narration.same(checked.narration))
                throw new MarkerIssue("Позиция прослушивания изменилась.");
            if (!saved.sameText(checked)) throw new IOException();
            confirmed = saved;
        } catch (Conflict conflict) {
            throw conflict;
        } catch (MarkerIssue changed) {
            throw new MarkerIssue("Сохранение не подтверждено. Проверь текст и прослушивание на сервере. Автоповтора нет.");
        } catch (Exception unknown) {
            String code = unknown instanceof Api.HttpError ? " HTTP " + ((Api.HttpError)unknown).code + "." : "";
            throw new IOException("Сохранение не подтверждено." + code
                    + " Проверь «↓ С сервера». Автоповтора нет.", unknown);
        }
    }

    static final class Ticket {
        final int offset;
        volatile boolean cancelled;
        Ticket(int offset) { this.offset = offset; }
    }

    /** The baseline comes from opening the file or explicitly enabling sync. Never silently rebase. */
    static final class Session {
        private final Api api;
        private final int id, user;
        private final Fb2 book;
        private final File cached;
        private Remote base;
        private boolean verified, stopped;

        Session(Api api, int id, Fb2 book, File cached) throws Exception {
            this.api = api;
            this.user = api.userId;
            this.id = id;
            this.book = book;
            this.cached = cached;
            if (user <= 0 || id <= 0) throw new IOException(INVALID);
            base = read(api, id);
            if (base.cfi != null && book.positions.resolve(base.cfi, book.text) < 0)
                throw new UnknownCfi();
        }

        Session(ProgressSync manual, Fb2 book) {
            api = manual.api;
            user = manual.userId;
            id = manual.fileId;
            this.book = book;
            cached = null; // manual confirmation already checked the cached file
            base = manual.confirmed;
            if (base == null) throw new IllegalStateException();
        }

        JSONObject position() throws Exception {
            if (base.cfi == null) return null;
            return new JSONObject().put("percentage", base.percentage).put("cfi", base.cfi);
        }

        synchronized boolean send(Ticket ticket) throws Exception {
            if (stopped || api.userId != user) throw new IOException(CHANGED);
            try {
                int at = ticket.offset;
                if (ticket.cancelled || at <= 0) return false;
                double percent = 100.0 * at / book.text.length();
                if (base.cfi != null && (at <= book.positions.resolve(base.cfi, book.text)
                        || percent < base.percentage)) return false;
                String point = book.positions.encode(at, book.text);
                if (point == null) throw new IOException("Нет точного CFI. Автоотправка приостановлена.");
                if (!verified && cached != null) {
                    api.verifyCached(id, cached);
                    verified = true;
                }
                if (ticket.cancelled) return false;
                ProgressSync plan = new ProgressSync(api, id, point, percent, base);
                plan.confirm(ticket);
                if (plan.confirmed == null) return false;
                base = plan.confirmed;
                return true;
            } catch (Exception failure) {
                stopped = true;
                throw failure;
            }
        }
    }

    static final class UnknownCfi extends IOException {
        UnknownCfi() {
            super("Не удалось найти место сервера в этом FB2. Позиция на планшете сохранена. "
                    + "Проверь, что на обоих устройствах открыт один и тот же файл. "
                    + "Код CFI доступен в «Сравнить позиции».");
        }
    }

    private static final class Conflict extends IOException {
        Conflict() { super(CHANGED); }
    }

    private static Remote read(Api api, int id) throws Exception {
        return new Remote(single(api.readingProgress(id), "items", id), id);
    }

    private static JSONObject single(JSONObject response, String key, int id) throws Exception {
        JSONArray array = response.getJSONArray(key);
        if (array.length() != 1) throw new IOException(INVALID);
        JSONObject item = array.getJSONObject(0);
        checkId(item, id);
        return item;
    }

    private static void checkId(JSONObject item, int id) throws Exception {
        if (!Integer.valueOf(id).equals(item.get("fileId"))) throw new IOException(INVALID);
    }

    // Only fixed, non-sensitive explanations may be shown in the automatic sync status.
    static final class MarkerIssue extends IOException {
        MarkerIssue(String message) { super(message); }
    }

    private static void requireEmpty(JSONObject obj, String label, String... names) throws IOException {
        for (String name : names) {
            if (!obj.has(name)) throw new MarkerIssue("Неизвестный формат позиции BookOrbit. Запись заблокирована.");
            if (!obj.isNull(name)) throw new MarkerIssue("На сервере есть " + label
                    + ". Отправка остановлена, чтобы сохранить эти данные.");
        }
    }

    private static String stamp(JSONObject obj) throws Exception {
        Object raw = obj.get("updatedAt");
        if (raw == JSONObject.NULL) return EMPTY;
        if (!(raw instanceof String)) throw new IOException(INVALID);
        String value=(String)raw;
        if (value.length()!=24) throw new IOException(INVALID);
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        iso.setLenient(false);
        iso.setTimeZone(TimeZone.getTimeZone("UTC"));
        java.util.Date parsed=iso.parse(value,new java.text.ParsePosition(0));
        if (parsed==null || !value.equals(iso.format(parsed)) || value.compareTo(EMPTY) <= 0)
            throw new IOException(INVALID);
        return value;
    }

    /** Independent, read-only snapshot. An older client can set just the seconds, even zero. */
    private static final class Narration {
        final Double seconds,sectionIndex,percentage;
        final String fragment,updated;

        Narration(JSONObject data) throws MarkerIssue {
            if (data==null || data.length()!=5) throw invalid();
            seconds=number(data,"seconds",Float.MAX_VALUE);
            percentage=number(data,"percentage",100);
            sectionIndex=number(data,"sectionIndex",Integer.MAX_VALUE);
            if (sectionIndex!=null && sectionIndex!=Math.rint(sectionIndex)) throw invalid();
            Object value=data.opt("fragment");
            if (value!=JSONObject.NULL && (!(value instanceof String) || ((String)value).length()>4096))
                throw invalid();
            fragment=value==JSONObject.NULL ? null : (String)value;
            try { updated=stamp(data); }
            catch (Exception malformed) { throw invalid(); }
        }

        private static Double number(JSONObject data,String key,double max) throws MarkerIssue {
            Object raw=data.opt(key);
            if (raw==JSONObject.NULL) return null;
            if (!(raw instanceof Number)) throw invalid();
            double value=((Number)raw).doubleValue();
            if (!(value>=0 && value<=max)) throw invalid();
            return value;
        }

        private static MarkerIssue invalid() {
            return new MarkerIssue("Неизвестный формат позиции прослушивания. Запись заблокирована.");
        }

        boolean present() {
            return seconds!=null || fragment!=null || sectionIndex!=null || percentage!=null || !EMPTY.equals(updated);
        }

        boolean same(Narration other) {
            return Objects.equals(seconds,other.seconds) && Objects.equals(fragment,other.fragment)
                    && Objects.equals(sectionIndex,other.sectionIndex) && Objects.equals(percentage,other.percentage)
                    && updated.equals(other.updated);
        }
    }

    private static final class Remote {
        final String cfi, updated, textUpdated, revision;
        final Narration narration;
        final double percentage;

        Remote(JSONObject item, int id) throws Exception {
            checkId(item, id);
            JSONObject text = item.getJSONObject("text");
            requireEmpty(text, "номер страницы другого клиента", "page");
            requireEmpty(item, "метка KOReader", "koreader");
            requireEmpty(item.getJSONObject("kobo"), "метка Kobo", "source", "type", "value", "contentPercent");
            narration=new Narration(item.optJSONObject("narration"));
            if (!(item.get("percentage") instanceof Number)) throw new IOException(INVALID);
            percentage = item.getDouble("percentage");
            if (!(percentage >= 0 && percentage <= 100)) throw new IOException(INVALID);
            updated = stamp(item);
            textUpdated = stamp(text);
            revision = updated.compareTo(textUpdated) >= 0 ? updated : textUpdated;
            cfi = text.get("cfi") == JSONObject.NULL ? null : text.getString("cfi");
            if (cfi==null && narration.present()) throw new MarkerIssue(
                    "Есть позиция прослушивания без точного CFI текста. Сохрани место в текстовой читалке BookOrbit и сравни позиции заново.");
            if (cfi == null && (percentage != 0 || !EMPTY.equals(revision)))
                throw new IOException("У сервера уже есть данные без точного CFI. Запись заблокирована.");
            if (cfi != null && EMPTY.equals(revision)) throw new IOException(INVALID);
        }

        boolean sameText(Remote other) {
            return percentage == other.percentage && updated.equals(other.updated)
                    && textUpdated.equals(other.textUpdated) && Objects.equals(cfi, other.cfi);
        }
    }
}
