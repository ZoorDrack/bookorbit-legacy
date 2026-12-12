package org.bookorbitlegacy;

import org.json.*;
import java.io.*;
import java.net.*;
import java.util.*;

/**
 * BookOrbit REST client. No app impersonation, no TLS bypass, no stored password.
 */
final class Api {
    static final int BOOK_LIMIT = 16 * 1024 * 1024;
    final String base;
    private String token;
    private final CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ORIGINAL_SERVER);
    int userId;

    Api(String address) throws Exception {
        String s = address.trim().replaceAll("/+$", "");
        if (s.endsWith("/api/v1")) s = s.substring(0, s.length() - 7);
        URI u = new URI(s);
        if (!("http".equalsIgnoreCase(u.getScheme()) || "https".equalsIgnoreCase(u.getScheme())) || u.getHost() == null || u.getUserInfo() != null || u.getQuery() != null || u.getFragment() != null) throw new IOException("Укажи адрес вида http://server:8096");
        base = s;
    }

    JSONObject login(String user, String password) throws Exception {
        JSONObject r = object(call("POST", "auth/login", new JSONObject().put("username", user).put("password", password), false, false));
        token = r.getString("accessToken");
        userId = r.getJSONObject("user").getInt("id");
        return r;
    }

    JSONArray libraries() throws Exception {
        return new JSONArray(string(call("GET", "libraries", null, true, true)));
    }

    JSONObject books(int id, int page) throws Exception {
        JSONObject q = new JSONObject().put("sort", new JSONArray()).put("pagination", new JSONObject().put("page", page).put("size", 50));
        return object(call("POST", "libraries/" + id + "/books", q, true, true));
    }

    JSONObject book(int id) throws Exception {
        return object(call("GET", "books/" + id, null, true, true));
    }

    JSONObject progress(int id) throws Exception {
        byte[] raw = call("GET", "books/files/" + id + "/progress", null, true, true);
        if (raw.length == 0 || "null".equals(string(raw).trim())) return null;
        JSONObject data = object(raw);
        double value = data.optDouble("percentage", Double.NaN);
        if (!(value >= 0 && value <= 100)) throw new IOException("Некорректный процент чтения");
        if (value == 0 && data.isNull("cfi") && data.isNull("textUpdatedAt")) return null;
        return data;
    }

    void download(int id, File target) throws Exception {
        call("GET", "books/files/" + id + "/download", null, true, true, target);
    }

    private byte[] call(String method, String path, JSONObject body, boolean auth, boolean retry) throws Exception {
        return call(method, path, body, auth, retry, null);
    }

    private byte[] call(String method, String path, JSONObject body, boolean auth, boolean retry, File target) throws Exception {
        if (path.endsWith("/progress") && !"GET".equals(method)) {
            throw new IOException("Запись прогресса отключена");
        }
        try {
            return request(method, path, body, auth, target);
        } catch (HttpError e) {
            if (e.code == 401 && auth && retry) {
                try {
                    token = object(request("POST", "auth/refresh", new JSONObject(), false, null)).getString("accessToken");
                } catch (Exception ex) {
                    throw new IOException("Сессия истекла. Войди снова (меню подключения).", ex);
                }
                return request(method, path, body, true, target);
            }
            throw e;
        }
    }

    private byte[] request(String method, String path, JSONObject body, boolean auth, File target) throws Exception {
        URL url = new URL(base + "/api/v1/" + path);
        URI uri = url.toURI();
        HttpURLConnection c = (HttpURLConnection)url.openConnection();
        try {
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(12000);
            c.setReadTimeout(30000);
            c.setRequestMethod(method);
            c.setRequestProperty("Accept", "*/*");
            if (auth && token != null) c.setRequestProperty("Authorization", "Bearer " + token);
            for (Map.Entry<String, List<String>> h : cookies.get(uri, Collections.<String, List<String>>emptyMap()).entrySet()) for (String v : h.getValue()) c.addRequestProperty(h.getKey(), v);
            if (body != null) {
                byte[] b = body.toString().getBytes("UTF-8");
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                c.setFixedLengthStreamingMode(b.length);
                OutputStream out = c.getOutputStream();
                try {
                    out.write(b);
                } finally {
                    out.close();
                }
            }
            int code = c.getResponseCode();
            cookies.put(uri, c.getHeaderFields());
            if (code < 200 || code >= 300) throw new HttpError(code, method, path);
            if (target != null) {
                if (code != 200) throw new HttpError(code, method, path);
                int length = c.getContentLength();
                if (length > BOOK_LIMIT) throw new IOException("FB2 больше 16 МБ");
                try (InputStream input = c.getInputStream();
                     FileOutputStream output = new FileOutputStream(target)) {
                    int count = copy(input, output, BOOK_LIMIT);
                    if (length >= 0 && length != count) throw new IOException("Неполная загрузка FB2");
                }
                return null;
            }
            if (code == 204) return new byte[0];
            int limit = 2 * 1024 * 1024;
            if (c.getContentLength() > limit) throw new IOException("Превышен лимит размера ответа: " + (limit / 1024 / 1024) + " МБ");
            InputStream in = c.getInputStream();
            try {
                return read(in, limit);
            } finally {
                in.close();
            }
        } finally {
            c.disconnect();
        }
    }

    static byte[] read(InputStream in, int max) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        copy(in, out, max);
        return out.toByteArray();
    }

    static int copy(InputStream in, OutputStream out, int max) throws IOException {
        byte[] buffer = new byte[8192];
        int total = 0;
        for (int n; (n = in.read(buffer)) != -1; ) {
            if (n > max - total) throw new IOException("Превышен лимит загрузки");
            out.write(buffer, 0, n);
            total += n;
        }
        return total;
    }

    static String string(byte[] b) throws Exception {
        return new String(b, "UTF-8");
    }

    static JSONObject object(byte[] b) throws Exception {
        return new JSONObject(string(b));
    }

    static final class HttpError extends IOException {
        final int code;

        HttpError(int code, String method, String path) {
            super("HTTP " + code + " — " + method + " /api/v1/" + path);
            this.code = code;
        }
    }
}
