package org.bookorbitlegacy;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Locale;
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
            if (at < 0) throw new IOException("Не удалось сопоставить CFI сервера с этой книгой. Запись заблокирована.");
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
                + "\n\nBookOrbit может обновить статус книги и связанную аудиокнигу.";
    }

    JSONObject body() throws Exception {
        JSONObject write = new JSONObject().put("fileId", fileId).put("kind", "text")
                .put("percentage", percentage).put("editedAt", before.revision)
                .put("text", new JSONObject().put("cfi", cfi));
        return new JSONObject().put("writes", new JSONArray().put(write));
    }

    synchronized void confirm() throws Exception {
        if (consumed || api.userId != userId) throw new IOException(CHANGED);
        consumed = true;
        Remote fresh = read(api, fileId);
        if (!before.same(fresh) || api.userId != userId) throw new IOException(CHANGED);
        try {
            JSONObject result = single(api.sendPosition(this), "results", fileId);
            if ("superseded".equals(result.optString("status"))) throw new Conflict();
            if (!"saved".equals(result.optString("status"))) throw new IOException();
            Remote saved = new Remote(result.getJSONObject("progress"), fileId);
            if (!cfi.equals(saved.cfi) || !saved.same(read(api, fileId))) throw new IOException();
        } catch (Conflict conflict) {
            throw conflict;
        } catch (Exception unknown) {
            String code = unknown instanceof Api.HttpError ? " HTTP " + ((Api.HttpError)unknown).code + "." : "";
            throw new IOException("Сохранение не подтверждено." + code
                    + " Проверь «↓ С сервера». Автоповтора нет.", unknown);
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

    private static void requireEmpty(JSONObject obj, String... names) throws IOException {
        for (String name : names) {
            if (!obj.has(name) || !obj.isNull(name)) throw new IOException(
                    "Есть другие данные чтения или неизвестный формат. Запись заблокирована.");
        }
    }

    private static String stamp(JSONObject obj) throws Exception {
        if (obj.get("updatedAt") == JSONObject.NULL) return EMPTY;
        String value = obj.getString("updatedAt");
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        iso.setLenient(false);
        iso.setTimeZone(TimeZone.getTimeZone("UTC"));
        if (value.length() != 24 || !value.equals(iso.format(iso.parse(value))) || value.compareTo(EMPTY) <= 0)
            throw new IOException(INVALID);
        return value;
    }

    private static final class Remote {
        final String cfi, updated, textUpdated, revision;
        final double percentage;

        Remote(JSONObject item, int id) throws Exception {
            checkId(item, id);
            JSONObject text = item.getJSONObject("text");
            requireEmpty(text, "page");
            requireEmpty(item, "koreader");
            requireEmpty(item.getJSONObject("kobo"), "source", "type", "value", "contentPercent");
            requireEmpty(item.getJSONObject("narration"), "seconds", "fragment", "sectionIndex", "percentage", "updatedAt");
            if (!(item.get("percentage") instanceof Number)) throw new IOException(INVALID);
            percentage = item.getDouble("percentage");
            if (!(percentage >= 0 && percentage <= 100)) throw new IOException(INVALID);
            updated = stamp(item);
            textUpdated = stamp(text);
            revision = updated.compareTo(textUpdated) >= 0 ? updated : textUpdated;
            cfi = text.get("cfi") == JSONObject.NULL ? null : text.getString("cfi");
            if (cfi == null && (percentage != 0 || !EMPTY.equals(revision)))
                throw new IOException("У сервера уже есть данные без точного CFI. Запись заблокирована.");
            if (cfi != null && EMPTY.equals(revision)) throw new IOException(INVALID);
        }

        boolean same(Remote other) {
            return percentage == other.percentage && updated.equals(other.updated)
                    && textUpdated.equals(other.textUpdated)
                    && (cfi == null ? other.cfi == null : cfi.equals(other.cfi));
        }
    }
}
