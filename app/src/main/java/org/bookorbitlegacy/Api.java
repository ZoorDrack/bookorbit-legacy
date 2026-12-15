package org.bookorbitlegacy;

import android.os.Build;
import android.content.Context;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;
import org.xmlpull.v1.XmlPullParser;
import java.io.*;
import java.net.*;
import java.util.*;

/**
 * BookOrbit REST client. No app impersonation, no TLS bypass, no stored password.
 */
final class Api {
    static final int BOOK_LIMIT = 16 * 1024 * 1024;
    final String base;
    // A single shared instance also serializes refreshes across Activity recreation.
    private static Api live;
    private SessionVault vault;
    private Context storage;
    private long cookieUntil;
    private HttpCookie persistentCookie;
    private volatile String persistenceProblem;
    private volatile boolean retired, rejected;
    private volatile String token;
    private volatile String refreshToken;
    private final Object refreshLock = new Object();
    private KitKatTls kitKatTls;
    private final CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ORIGINAL_SERVER);
    int userId;

    Api(String address) throws IOException {
        base = ServerAddress.normalize(address);
    }

    Api(String base,int userId,String secret,SessionVault vault) throws Exception {
        this(base);
        this.userId=userId;
        this.vault=vault;
        if (!secret.startsWith("{")) {
            refreshToken=secret; // Earlier native session.
            return;
        }
        JSONObject value=new JSONObject(secret);
        if (value.has("native")) {
            refreshToken=value.getString("native");
            return;
        }
        cookieUntil=value.getLong("until");
        long seconds=(cookieUntil-System.currentTimeMillis())/1000;
        if (seconds<=0) {
            rejected=true;
            return;
        }
        HttpCookie cookie=new HttpCookie("refresh_token",value.getString("cookie"));
        cookie.setSecure(value.getBoolean("secure"));
        cookie.setPath(value.getString("path"));
        cookie.setVersion(0);
        cookie.setMaxAge(seconds);
        persistentCookie=cookie;
    }

    private static boolean validCookieValue(String value) {
        for (int i=0;i<value.length();i++) {
            char c=value.charAt(i);
            if (c<0x21 || c>0x7e || c=='"' || c==',' || c==';' || c=='\\') return false;
        }
        return !value.isEmpty();
    }

    private HttpCookie refreshCookie() throws Exception {
        URI target=new URI(base+"/api/v1/auth/refresh");
        for (HttpCookie cookie:cookies.getCookieStore().get(target)) {
            String path=cookie.getPath();
            if ("refresh_token".equals(cookie.getName()) && !cookie.hasExpired()
                    && (!cookie.getSecure() || "https".equals(target.getScheme()))
                    && path!=null && target.getPath().startsWith(path)
                    && cookie.getMaxAge()>0 && !cookie.getDiscard()) return cookie;
        }
        return null;
    }

    private String credential() throws Exception {
        if (refreshToken!=null) return new JSONObject().put("native",refreshToken).toString();
        HttpCookie cookie=persistentCookie;
        if (cookie==null || cookieUntil<=System.currentTimeMillis()) return null;
        return new JSONObject().put("cookie",cookie.getValue()).put("until",cookieUntil)
                .put("path",cookie.getPath()).put("secure",cookie.getSecure()).toString();
    }

    String persistenceProblem() { return persistenceProblem; }

    boolean canRetrySave() {
        return !expired() && (refreshToken!=null || cookieUntil>System.currentTimeMillis());
    }

    // Same lock order as refresh(). Retry only local storage, never the login request.
    boolean retrySave() {
        synchronized (refreshLock) {
            synchronized (Api.class) {
                if (live!=this || storage==null || !canRetrySave()) return false;
                return (vault!=null && persistenceProblem==null) || persist();
            }
        }
    }

    // No network on startup. A cold session refreshes on its first authenticated call.
    static synchronized Api restore(Context context) {
        if (live == null) {
            try {
                SessionVault saved = SessionVault.load(context);
                if (saved != null) {
                    Api client=saved.client();
                    client.storage=context.getApplicationContext();
                    live=client;
                }
            } catch (Exception | LinkageError unavailable) {
                // A locked or temporarily unavailable keystore must not erase the session.
                return null;
            }
        }
        return live;
    }

    boolean remember(Context context) {
        synchronized (Api.class) {
            if (expired() || userId <= 0 || token == null) return false;
            if (live == this) return vault != null;
            if (live != null) live.logout();
            // A cold start may have left this profile's old key temporarily inaccessible.
            SessionVault.clearOtherProfile(context,base,userId);
            live=this;
            storage=context.getApplicationContext();
            return persist();
        }
    }

    // Only the active instance may replace an envelope. A failed write is retried
    // with a fresh key, then again at the next successful token rotation.
    private boolean persist() {
        try {
            String secret=credential();
            if (secret==null) {
                if (vault!=null) vault.clear();
                vault=null;
                persistenceProblem="Сервер не выдал постоянный токен продления. Вход действует до закрытия приложения.";
                return false;
            }
            if (vault!=null) {
                try {
                    if (vault.rotate(secret)) {
                        persistenceProblem=null;
                        return true;
                    }
                } catch (Exception | LinkageError unavailable) { /* Replace a broken key below. */ }
            }
            if (live!=this || storage==null) return false;
            vault=SessionVault.create(storage,base,userId,secret);
            persistenceProblem=null;
            return true;
        } catch (SessionVault.Failure failure) {
            persistenceProblem=failure.describe();
            return false;
        } catch (Exception | LinkageError unavailable) {
            persistenceProblem="Не удалось подготовить данные для сохранения входа. Код K0.";
            return false;
        }
    }

    boolean expired() { return rejected || retired; }

    void logout() {
        synchronized (Api.class) {
            if (retired) return;
            retired = true;
            if (live == this) {
                live = null;
                if (vault==null && storage!=null) SessionVault.clear(storage);
            }
            if (vault != null) vault.clear();
            vault = null;
        }
        // Never block the UI on a refresh or remote revocation. A rotation already
        // in flight can finish, but no longer owns the persistent session.
        new Thread(() -> {
            synchronized (refreshLock) {
                try {
                    JSONObject input = new JSONObject();
                    if (refreshToken != null) input.put("refreshToken", refreshToken);
                    request("POST", "auth/logout", input, false, JSON);
                } catch (Exception offline) {
                    // Local sign-out already completed.
                } finally {
                    token = refreshToken = null;
                    persistentCookie=null;
                    cookies.getCookieStore().removeAll();
                }
            }
        }).start();
    }

    JSONObject login(String user, String password) throws Exception {
        JSONObject credentials = new JSONObject().put("username", user).put("password", password)
                .put("clientKind", "native").put("deviceLabel", "BookOrbit Legacy");
        JSONObject r = object(call("POST", "auth/login", credentials, false, false));
        acceptTokens(r);
        userId = r.getJSONObject("user").getInt("id");
        return r;
    }

    private void acceptTokens(JSONObject response) throws Exception {
        String access = response.getString("accessToken");
        String next = response.isNull("refreshToken") ? null : response.getString("refreshToken");
        if (access.isEmpty() || (next != null && next.isEmpty()) || (refreshToken != null && next == null))
            throw new IOException("BookOrbit не вернул токены для продления входа.");
        refreshToken = next;
        token = access;
    }

    private void checkSession() throws IOException {
        if (retired) throw new IOException("Выполнен выход из BookOrbit.");
        if (rejected) throw new IOException("Сервер отклонил продление сеанса. Войди снова.");
    }

    private void refresh(String expired) throws Exception {
        synchronized (refreshLock) {
            checkSession();
            if (!Objects.equals(expired, token)) return;
            JSONObject input = new JSONObject();
            if (refreshToken != null) input.put("refreshToken", refreshToken);
            try {
                acceptTokens(object(request("POST", "auth/refresh", input, false, JSON)));
                synchronized (Api.class) {
                    checkSession();
                    if (live==this) persist();
                }
            } catch (HttpError refused) {
                if (refused.code != 401 && refused.code != 403) throw refused;
                rejected = true;
                throw new IOException("Сервер отклонил продление сеанса. Войди снова.", refused);
            }
        }
    }

    JSONArray libraries() throws Exception {
        return new JSONArray(string(call("GET", "libraries", null, true, true)));
    }

    JSONObject books(int id, int page) throws Exception {
        JSONObject q = new JSONObject().put("sort", new JSONArray()).put("pagination", new JSONObject().put("page", page).put("size", 50));
        return object(call("POST", "libraries/" + id + "/books", q, true, true));
    }

    JSONObject bookTotals() throws Exception {
        return object(call("GET","user-statistics/summary",null,true,true));
    }

    JSONArray dailyReading() throws Exception {
        // The server starts at UTC midnight. Include a spare day for the tablet's local date.
        return new JSONArray(string(call("GET","user-statistics/daily-reading?days=366",null,true,true)));
    }

    JSONArray continueReading() throws Exception {
        return object(call("GET", "dashboard/scrollers/continue-reading?limit=50", null, true, true))
                .getJSONArray("books");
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

    JSONObject readingProgress(int fileId) throws Exception {
        try {
            return object(call("GET", "reading-progress?fileId=" + fileId, null, true, true));
        } catch (HttpError e) {
            if (e.code == 404 || e.code == 405) {
                throw new IOException("Сервер не поддерживает проверку позиции или файл недоступен (HTTP "
                        + e.code + "). Запись отключена. Проверь версию BookOrbit.", e);
            }
            throw e;
        }
    }

    JSONObject sendPosition(ProgressSync plan) throws Exception {
        // Never replay a write after a refresh, redirect or ambiguous network failure.
        return object(call("PUT", "reading-progress", plan.body(), true, false));
    }

    void sendSession(ReadingSession.Snapshot s) throws Exception {
        JSONObject body = new JSONObject().put("sessionId", s.id)
                .put("startedAt", ReadingSession.Snapshot.utc(s.start))
                .put("endedAt", ReadingSession.Snapshot.utc(s.end))
                .put("durationSeconds", s.seconds).put("sessionType", "read").put("source", "android");
        if (s.endProgress != null) {
            body.put("endProgress", s.endProgress).put("progressDelta", s.progressDelta);
        }
        call("POST", "books/files/" + s.fileId + "/sessions", body, true, true);
    }

    byte[] readPicture(int fileId,String id) throws Exception {
        return call("GET","books/files/"+fileId+"/serve",null,true,true,
                (in,length) -> Fb2Pictures.readOne(in,android.util.Xml.newPullParser(),id));
    }

    void verifyCached(int fileId, File cached) throws Exception {
        byte[] local;
        try (InputStream input = new FileInputStream(cached)) {
            local = digest(input);
        }
        byte[] remote = call("GET", "books/files/" + fileId + "/serve", null, true, true,
                (in, length) -> digest(in));
        if (!Arrays.equals(local, remote)) throw new IOException(
                "Файл на сервере отличается от скачанного. Позиция не отправлена.");
    }

    private static byte[] digest(InputStream in) throws Exception {
        java.security.MessageDigest hash = java.security.MessageDigest.getInstance("SHA-256");
        byte[] block = new byte[8192];
        LimitedInput source = new LimitedInput(in, BOOK_LIMIT);
        for (int n; (n = source.read(block)) >= 0; ) hash.update(block, 0, n);
        return hash.digest();
    }

    void download(int id, File target) throws Exception {
        call("GET", "books/files/" + id + "/download", null, true, true, (in, length) -> {
            try (FileOutputStream out = new FileOutputStream(target)) {
                int count = copy(in, out, BOOK_LIMIT);
                if (length >= 0 && length != count) throw new IOException("Неполная загрузка FB2");
            }
            return null;
        });
    }

    static final class Reading {
        final Fb2 book;
        final boolean onlineOnly;

        Reading(Fb2 book, boolean onlineOnly) {
            this.book = book;
            this.onlineOnly = onlineOnly;
        }
    }

    Reading openFb2(int id, File cached, XmlPullParser parser) throws Exception {
        if (cached.isFile()) return new Reading(parseFile(cached, parser), false);
        File temp = File.createTempFile("fb2-", ".tmp", cached.getParentFile());
        try {
            try {
                download(id, temp);
            } catch (HttpError denied) {
                if (denied.code != 403) throw denied;
                // The inline endpoint authorizes reading separately. Never cache its bytes.
                return call("GET", "books/files/" + id + "/serve", null, true, true,
                        (in, length) -> new Reading(Fb2.parse(new LimitedInput(in, BOOK_LIMIT), parser), true));
            }
            Fb2 parsed = parseFile(temp, parser);
            if (!temp.renameTo(cached)) throw new IOException("Не удалось сохранить FB2");
            return new Reading(parsed, false);
        } finally {
            if (temp.exists()) temp.delete();
        }
    }

    private static Fb2 parseFile(File file, XmlPullParser parser) throws Exception {
        try (InputStream input = new BufferedInputStream(new FileInputStream(file))) {
            return Fb2.parse(input, parser);
        }
    }

    private interface Body<T> {
        T read(InputStream input, int length) throws Exception;
    }

    private byte[] call(String method, String path, JSONObject body, boolean auth, boolean retry) throws Exception {
        return call(method, path, body, auth, retry, JSON);
    }

    private <T> T call(String method, String path, JSONObject body, boolean auth, boolean retry,
                       Body<T> reader) throws Exception {
        if (path.endsWith("/progress") && !"GET".equals(method)) {
            throw new IOException("Запись прогресса отключена");
        }
        if (auth) {
            checkSession();
            if (token == null && (refreshToken != null || cookieUntil>0)) refresh(null);
        }
        String originalToken = token;
        try {
            return request(method, path, body, auth, reader);
        } catch (HttpError e) {
            if (e.code == 401 && auth && retry) {
                refresh(originalToken);
                return request(method, path, body, true, reader);
            }
            throw e;
        }
    }

    private static final int JSON_LIMIT = 2 * 1024 * 1024;
    private static final Body<byte[]> JSON = (in, length) -> read(in, JSON_LIMIT);

    private synchronized void configure(HttpURLConnection c) throws Exception {
        if (c instanceof HttpsURLConnection && Build.VERSION.SDK_INT < 20) {
            if (kitKatTls == null) kitKatTls = KitKatTls.create(c.getURL().getHost(), LegacyTrust.create());
            ((HttpsURLConnection)c).setSSLSocketFactory(kitKatTls);
        }
        c.setUseCaches(false);
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(12000);
        c.setReadTimeout(30000);
    }

    // Fresh Api from the login screen, no password, bearer, cookie or redirect.
    String checkHttps() throws Exception {
        if (!base.startsWith("https://")) throw new IOException("Для проверки укажи адрес HTTPS.");
        HttpsURLConnection c = (HttpsURLConnection)new URL(base + "/api/v1/auth/login-options").openConnection();
        try {
            configure(c);
            c.setRequestMethod("GET");
            int code = c.getResponseCode();
            return "HTTPS работает. HTTP " + code + "\n" + c.getCipherSuite()
                    + (kitKatTls == null ? "" : "\nConscrypt · " + kitKatTls.stage());
        } catch (javax.net.ssl.SSLException e) {
            throw tlsFailure(e);
        } finally {
            c.disconnect();
        }
    }

    private IOException tlsFailure(javax.net.ssl.SSLException error) {
        String stage = kitKatTls == null ? "" : "\nConscrypt · " + kitKatTls.stage();
        return new IOException(LegacyTrust.describe(error) + stage, error);
    }

    private <T> T request(String method, String path, JSONObject body, boolean auth, Body<T> reader) throws Exception {
        URL url = new URL(base + "/api/v1/" + path);
        URI uri = url.toURI();
        HttpURLConnection c = (HttpURLConnection)url.openConnection();
        try {
            configure(c);
            c.setRequestMethod(method);
            c.setRequestProperty("Accept", "*/*");
            if (auth) {
                checkSession();
                String bearer = token;
                if (bearer != null) c.setRequestProperty("Authorization", "Bearer " + bearer);
            }
            // Older servers can still issue a cookie instead of native credentials.
            boolean cookieAuth = refreshToken == null && path.startsWith("auth/");
            if (cookieAuth && persistentCookie!=null) {
                // A reconstituted host-only cookie can be dropped by KitKat's CookieManager.
                // This client builds URLs only from its bound base, with redirects disabled.
                String allowed=persistentCookie.getPath();
                String target=uri.getPath();
                if (("auth/refresh".equals(path) || "auth/logout".equals(path))
                        && (target.equals(allowed) || target.startsWith(allowed.endsWith("/") ? allowed : allowed+"/"))
                        && (!persistentCookie.getSecure() || "https".equals(uri.getScheme()))
                        && System.currentTimeMillis()<cookieUntil && !persistentCookie.hasExpired()) {
                    String value=persistentCookie.getValue();
                    if (value==null || !validCookieValue(value))
                        throw new IOException("Недопустимый формат cookie продления.");
                    c.setRequestProperty("Cookie","refresh_token="+value);
                }
            } else if (cookieAuth) {
                for (Map.Entry<String,List<String>> h : cookies.get(uri, Collections.<String,List<String>>emptyMap()).entrySet())
                    for (String v : h.getValue()) c.addRequestProperty(h.getKey(), v);
            }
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
            if (cookieAuth && code>=200 && code<300) {
                cookies.put(uri,c.getHeaderFields());
                for (Map.Entry<String,List<String>> h:c.getHeaderFields().entrySet()) {
                    if (!"Set-Cookie".equalsIgnoreCase(h.getKey())) continue;
                    for (String line:h.getValue()) {
                        if (!line.trim().startsWith("refresh_token=")) continue;
                        HttpCookie cookie=refreshCookie();
                        persistentCookie=cookie;
                        long now=System.currentTimeMillis();
                        cookieUntil=cookie==null ? 0 : now+1000*Math.min(cookie.getMaxAge(),(Long.MAX_VALUE-now)/1000);
                    }
                }
            }
            if (code < 200 || code >= 300) throw new HttpError(code, method, path);
            if (path.endsWith("/sessions") && code != 204) throw new HttpError(code, method, path);
            boolean book = path.endsWith("/download") || path.endsWith("/serve");
            if (book && code != 200) throw new HttpError(code, method, path);
            int length = c.getContentLength();
            int limit = book ? BOOK_LIMIT : JSON_LIMIT;
            if (length > limit) throw new IOException(book ? "FB2 больше 16 МБ" : "Ответ больше 2 МБ");
            try (InputStream input = c.getInputStream()) {
                return reader.read(input, length);
            }
        } catch (javax.net.ssl.SSLException e) {
            throw tlsFailure(e);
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
        final String path;

        HttpError(int code, String method, String path) {
            super("HTTP " + code + " — " + method + " /api/v1/" + path);
            this.code = code;
            this.path = path;
        }
    }
}
