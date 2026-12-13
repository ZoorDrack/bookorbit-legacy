package org.bookorbitlegacy;

import android.app.*;
import android.os.*;
import android.content.*;
import android.graphics.Color;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.content.res.Configuration;
import android.widget.*;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;
import org.json.*;

/**
 * A deliberately small, native API-19 proof of concept.
 */
public final class MainActivity extends Activity {
    private LoginView login;
    private static final int CHUNK = 9000;
    private SharedPreferences prefs;
    private Api api;
    private String scope = "";
    private LinearLayout root;
    private boolean busy;
    private boolean destroyed;
    private String screen = "";
    private int libraryId;
    private int page;
    private int total;
    private String libraryName = "";
    private Record current;
    private Fb2 book;
    private ScrollView scroll;
    private TextView text;
    private ReaderPane pane;
    private String readerOrigin;
    private int returnOffset = -1;
    private ReaderNavigation navigation;
    private String positionKey;
    private ReaderStyle style;
    private PageFlow pages;
    private PictureCache pictures;
    private int visualStart = -1;
    private AutoSender sender;
    private boolean closing;
    private String autoStatus;
    private int volumeDown;
    private int chunkStart;
    private int chunkEnd;
    private int offset;
    private boolean restoring;
    private int renderId;
    private ProgressDialog loading;
    private final Handler timer = new Handler(Looper.getMainLooper());
    private SessionQueue sessions;
    private ReadingSession reading;
    private boolean resumed;
    private final Runnable checkpoint = new Runnable() {
        @Override public void run() {
            if (!resumed) return;
            if (reading != null) reading.checkpoint(SystemClock.elapsedRealtime());
            if (sessions != null) sessions.flush();
            timer.postDelayed(this, 60_000L);
        }
    };

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("legacy", MODE_PRIVATE);
        scope = prefs.getString("scope", "");
        bindSessions();
        home();
    }

    private boolean tracking() {
        return !scope.isEmpty() && prefs.getBoolean(scope + "_readingTime", true);
    }

    private void bindSessions() {
        if (sessions != null) sessions.stop();
        sessions = tracking() ? new SessionQueue(getApplicationContext(), scope, api == null ? null : api::sendSession) : null;
        if (sessions != null) sessions.flush();
    }

    private void startReading() {
        if (sessions == null || current == null) return;
        reading = new ReadingSession(current.fileId, sessions);
        updateClock(hasWindowFocus());
    }

    private void updateClock(boolean focused) {
        if (reading == null) return;
        long now = SystemClock.elapsedRealtime();
        KeyguardManager guard = (KeyguardManager)getSystemService(KEYGUARD_SERVICE);
        if (resumed && focused && !closing && !guard.isKeyguardLocked())
            reading.resume(now, System.currentTimeMillis());
        else reading.pause(now);
    }

    private void finishReading() {
        if (reading == null) return;
        reading.pause(SystemClock.elapsedRealtime());
        reading = null;
        sessions.flush();
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        updateClock(hasWindowFocus());
        timer.post(checkpoint);
    }

    @Override public void onUserInteraction() {
        super.onUserInteraction();
        if (reading != null && resumed && hasWindowFocus())
            reading.activity(SystemClock.elapsedRealtime(), System.currentTimeMillis());
    }

    @Override
    protected void onPause() {
        resumed = false;
        if (login != null) login.reveal(false);
        timer.removeCallbacks(checkpoint);
        updateClock(false);
        if (sessions != null) sessions.flush();
        saveLocal();
        super.onPause();
    }

    @Override protected void onStop() {
        if (sender != null && !isChangingConfigurations()) sender.flush();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        timer.removeCallbacks(checkpoint);
        finishReading();
        if (sender != null) sender.stop();
        destroyed = true;
        if (pictures!=null) pictures.close();
        if (loading != null) loading.dismiss();
        super.onDestroy();
    }

    @Override
    public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        if (book != null && "reader".equals(screen)) renderAt(offset);
    }

    private int dp(int n) {
        return (int)(n * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void hideKeyboard() {
        View decor = getWindow().getDecorView();
        View focused = getCurrentFocus();
        IBinder token = focused == null ? decor.getWindowToken() : focused.getWindowToken();
        if (focused instanceof EditText) {
            root.setFocusableInTouchMode(true);
            root.requestFocus();
        }
        InputMethodManager keyboard = (InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
        if (keyboard != null && token != null) keyboard.hideSoftInputFromWindow(token, 0);
    }

    private void reset(String name) {
        if (login != null) {
            hideKeyboard();
            login.password.setText("");
            login = null;
        }
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | ("login".equals(name) ? WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN
                : WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN));
        screen = name;
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(12), dp(8), dp(12), dp(8));
        root.setBackgroundColor(Color.rgb(246, 242, 232));
        if ("login".equals(name) || "home".equals(name)) {
            ScrollView form = new ScrollView(this);
            form.setFillViewport(true);
            form.addView(root);
            setContentView(form);
        } else setContentView(root);
    }

    private TextView label(String s, int size) {
        TextView v = new TextView(this);
        v.setText(s);
        v.setTextSize(size);
        v.setTextColor(Color.rgb(35, 32, 28));
        v.setPadding(dp(4), dp(5), dp(4), dp(5));
        return v;
    }

    private Button btn(String s, Runnable action) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setOnClickListener((v) -> {
            if (!busy) action.run();
        });
        return b;
    }

    private void addButton(String s, Runnable r) {
        root.addView(btn(s, r), new LinearLayout.LayoutParams(-1, -2));
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(r, new LinearLayout.LayoutParams(-1, -2));
        return r;
    }

    private void rowButton(LinearLayout row, String s, Runnable r) {
        row.addView(btn(s, r), new LinearLayout.LayoutParams(0, -2, 1));
    }

    private void heading(String s) {
        root.addView(label(s, 23));
    }

    private void info(String s) {
        root.addView(label(s, 15));
    }

    private void message(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    private void error(Exception e) {
        String msg = e instanceof JSONException ? "Неожиданный формат ответа BookOrbit" : e.getMessage();
        if (e instanceof javax.net.ssl.SSLException) {
            msg = LegacyTrust.describe(e);
        } else if (e instanceof java.net.UnknownHostException) {
            msg = "Не найден сервер. Проверь имя и подключение к сети.";
        } else if (e instanceof Api.HttpError && ((Api.HttpError)e).code == 403
                && ((Api.HttpError)e).path.endsWith("/serve")) {
            msg = "Сервер запретил и чтение, и скачивание (HTTP 403). Проверь доступ к книге и библиотеке.";
        } else if (e instanceof Api.HttpError && ((Api.HttpError)e).code == 401) {
            msg = "Сервер отклонил вход. Проверь логин и пароль (HTTP 401).";
        }
        if (msg == null) msg = e.getClass().getSimpleName();
        new AlertDialog.Builder(this).setTitle("Ошибка").setMessage(msg).setPositiveButton("OK", null).show();
    }

    private interface Job<T> {

        T run() throws Exception;
    }

    private interface Result<T> {

        void accept(T result) throws Exception;
    }

    private <T> void async(String title, Job<T> job, Result<T> result) {
        if (busy) return;
        busy = true;
        ProgressDialog dialog = loading = ProgressDialog.show(this, "BookOrbit Legacy", title, true, false);
        new Thread(() -> {
            try {
                T v = job.run();
                runOnUiThread(() -> {
                    if (destroyed) return;
                    busy = false;
                    dialog.dismiss();
                    loading = null;
                    try {
                        result.accept(v);
                    } catch (Exception e) {
                        error(e);
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (destroyed) return;
                    busy = false;
                    dialog.dismiss();
                    loading = null;
                    error(e);
                });
            }
        }).start();
    }

    private void home() {
        saveLocal();
        current = null;
        book = null;
        scroll = null;
        text = null;
        pane = null;
        if (api == null) {
            loginScreen();
            return;
        }
        reset("home");
        heading("BookOrbit Legacy 0.0.15");
        info("Подключено: " + api.base);
        addButton("Библиотеки", this::libraries);
        addButton("Скачанные книги", this::offline);
        addButton("Другое подключение", this::loginScreen);
        info("FB2 · Обмен позициями — в меню «Синхронизация». Там же можно отключить учёт времени чтения в BookOrbit.");
        if (sessions != null) info("Статистика чтения · " + sessions.status());
    }

    private void loginScreen() {
        reset("login");
        root.setPadding(0,0,0,0);
        String status = sessions == null || sessions.count() == 0 ? "" : "Статистика чтения · " + sessions.status();
        login = new LoginView(this, prefs.getString("server",""), prefs.getString("username",""), api != null, status);
        root.addView(login, new LinearLayout.LayoutParams(-1,-1));
        login.requestFocus();
        EditText server = login.server;
        EditText username = login.username;
        EditText password = login.password;
        login.enter.setOnClickListener(v -> {
            if (busy) return;
            login.reveal(false);
            final Api connection;
            try {
                connection = new Api(server.getText().toString());
            } catch (IOException e) {
                server.setError(e.getMessage());
                server.requestFocus();
                return;
            }
            server.setText(connection.base);
            String u = username.getText().toString().trim();
            String p = password.getText().toString();
            if (u.isEmpty() || p.isEmpty()) {
                EditText missing = u.isEmpty() ? username : password;
                missing.setError(u.isEmpty() ? "Введи логин" : "Введи пароль");
                missing.requestFocus();
                return;
            }
            hideKeyboard();
            Runnable go = () -> async("Подключение…", () -> {
                connection.login(u, p);
                return connection;
            }, (a) -> {
                hideKeyboard();
                api = a;
                scope = scopeKey(a.base, a.userId);
                bindSessions();
                prefs.edit().putString("scope", scope).putString("server", a.base).putString("username", u).apply();
                password.setText("");
                libraries();
            });
            if (connection.base.startsWith("http://")) {
                new AlertDialog.Builder(this).setTitle("Незашифрованный HTTP")
                        .setMessage(connection.base + "\nЛогин и пароль передаются открыто. "
                                + "Продолжить в доверенной локальной сети?")
                        .setNegativeButton("Отмена", null)
                        .setPositiveButton("Продолжить", (d,w) -> go.run()).show();
            } else {
                go.run();
            }
        });
        login.testHttps.setOnClickListener(v -> {
            if (busy) return;
            login.reveal(false);
            final String address;
            try {
                address = ServerAddress.normalize(server.getText().toString());
            } catch (IOException e) {
                server.setError(e.getMessage());
                server.requestFocus();
                return;
            }
            server.setText(address);
            hideKeyboard();
            async("Проверка HTTPS…", () -> new Api(address).checkHttps(),
                    result -> new AlertDialog.Builder(this).setTitle("Проверка HTTPS")
                            .setMessage(result).setPositiveButton("ОК", null).show());
        });
        login.other.setOnClickListener(v -> {
            if (busy) return;
            if (api == null) offline(); else home();
        });
    }

    private String scopeKey(String base, int user) throws Exception {
        byte[] hash = MessageDigest.getInstance("SHA-256").digest((base + "\n" + user).getBytes("UTF-8"));
        StringBuilder s = new StringBuilder();
        for (byte b : hash) s.append(String.format(Locale.US, "%02x", b & 255));
        return s.toString();
    }

    private void libraries() {
        if (api == null) {
            loginScreen();
            return;
        }
        async("Получение библиотек…", () -> api.libraries(), (list) -> {
            reset("libraries");
            heading("Библиотеки");
            addButton("← Главное меню", this::home);
            if (list.length() == 0) info("Вход выполнен. Нет доступных библиотек. Проверь права пользователя на сервере.");
            ArrayList<String> names = new ArrayList<>();
            ArrayList<Integer> ids = new ArrayList<>();
            for (int i = 0; i < list.length(); i++) {
                JSONObject l = list.getJSONObject(i);
                names.add(l.optString("name", "Библиотека"));
                ids.add(l.getInt("id"));
            }
            list(names, (index) -> {
                libraryId = ids.get(index);
                libraryName = names.get(index);
                loadPage(0);
            });
        });
    }

    private interface Selected {

        void choose(int index);
    }

    private void list(ArrayList<String> items, Selected choice) {
        ListView lv = new ListView(this);
        lv.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, items));
        lv.setOnItemClickListener((parent,v,pos,id) -> {
            if (!busy) choice.choose(pos);
        });
        root.addView(lv, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    private void loadPage(int target) {
        async("Загрузка каталога…", () -> api.books(libraryId, target), (data) -> {
            page = target;
            total = data.optInt("total", 0);
            JSONArray items = data.getJSONArray("items");
            reset("catalog");
            heading(libraryName);
            LinearLayout nav = row();
            rowButton(nav, "← Библиотеки", this::libraries);
            rowButton(nav, "Скачанные", this::offline);
            info("Страница " + (page + 1) + " · книг: " + total);
            ArrayList<String> names = new ArrayList<>();
            ArrayList<Integer> ids = new ArrayList<>();
            for (int i = 0; i < items.length(); i++) {
                JSONObject b = items.getJSONObject(i);
                names.add(title(b));
                ids.add(b.getInt("id"));
            }
            list(names, (i) -> openServer(ids.get(i)));
            LinearLayout pages = row();
            if (page > 0) rowButton(pages, "Предыдущая", () -> loadPage(page - 1));
            if ((page + 1) * 50 < total) rowButton(pages, "Следующая", () -> loadPage(page + 1));
        });
    }

    private String title(JSONObject b) {
        String s = b.isNull("title") ? "Без названия" : b.optString("title", "Без названия");
        JSONArray authors = b.optJSONArray("authors");
        if (authors != null && authors.length() > 0) {
            StringBuilder a = new StringBuilder();
            for (int i = 0; i < authors.length(); i++) {
                Object item = authors.opt(i);
                String n = item instanceof JSONObject ? ((JSONObject)item).optString("name") : authors.optString(i);
                if (!n.isEmpty()) {
                    if (a.length() > 0) a.append(", ");
                    a.append(n);
                }
            }
            if (a.length() > 0) s += "\n" + a;
        }
        return s;
    }

    private static final class Record {
        int fileId;
        boolean onlineOnly;
        ProgressSync.Session session;
        String syncWarning;
        String name;

        Record(int i, String n) {
            fileId = i;
            name = n;
        }
    }

    private File directory() throws IOException {
        if (scope.isEmpty()) throw new IOException("Сначала подключись к серверу");
        File f = new File(getFilesDir(), scope);
        if (!f.isDirectory() && !f.mkdirs()) throw new IOException("Не удалось создать каталог книг");
        return f;
    }

    private File file(int id) throws IOException {
        return new File(directory(), id + ".fb2");
    }

    private String key(int id, String suffix) {
        return scope + "_" + id + "_" + suffix;
    }

    private void openServer(int bookId) {
        async("Получение FB2…", () -> {
            JSONObject detail = api.book(bookId);
            JSONArray files = detail.getJSONArray("files");
            JSONObject chosen = null;
            for (int i = 0; i < files.length(); i++) {
                JSONObject f = files.getJSONObject(i);
                if ("fb2".equalsIgnoreCase(f.optString("format"))) {
                    if (chosen == null || "primary".equals(f.optString("role"))) chosen = f;
                    if ("primary".equals(f.optString("role"))) break;
                }
            }
            if (chosen == null) throw new IOException("У книги нет файла FB2. Другие форматы в прототипе не поддерживаются.");
            Record r = new Record(chosen.getInt("id"), title(detail));
            Api.Reading reading = api.openFb2(r.fileId, file(r.fileId), android.util.Xml.newPullParser());
            r.onlineOnly = reading.onlineOnly;
            if (!r.onlineOnly) prefs.edit().putString(key(r.fileId, "name"), r.name).apply();
            JSONObject remote = null;
            String warning = null;
            try {
                if (autoEnabled()) {
                    try {
                        r.session = new ProgressSync.Session(api, r.fileId, reading.book,
                                r.onlineOnly ? null : file(r.fileId));
                        remote = r.session.position();
                    } catch (Exception unavailable) {
                        r.syncWarning = "Автоотправка приостановлена. Проверь позицию вручную.";
                    }
                }
                if (r.session == null) remote = api.progress(r.fileId);
            } catch (Exception e) {
                warning = e.getMessage();
            }
            return new Opened(r, reading.book, remote, warning);
        }, this::chooseInitial);
    }

    private static final class Opened {
        Record record;
        Fb2 book;
        JSONObject remote;
        String warning;

        Opened(Record r, Fb2 b, JSONObject p, String w) {
            record = r;
            book = b;
            remote = p;
            warning = w;
        }
    }

    private void offline() {
        saveLocal();
        current = null;
        book = null;
        scroll = null;
        text = null;
        pane = null;
        reset("offline");
        heading("Скачанные книги");
        addButton("← Главное меню", this::home);
        ArrayList<Record> records = new ArrayList<>();
        ArrayList<String> names = new ArrayList<>();
        if (!scope.isEmpty()) try {
            File[] files = directory().listFiles();
            if (files != null) {
                Arrays.sort(files);
                for (File f : files) {
                    String n = f.getName();
                    if (n.endsWith(".fb2")) {
                        try {
                            int id = Integer.parseInt(n.substring(0, n.length() - 4));
                            String title = prefs.getString(key(id, "name"), "FB2 #" + id);
                            records.add(new Record(id, title));
                            names.add(title);
                        } catch (NumberFormatException ignored) {
                        }
                    }
                }
            }
        } catch (IOException e) {
            error(e);
        }
        if (names.isEmpty()) info("Пока нет скачанных книг. Открой FB2 в каталоге сервера.");
        list(names, (i) -> {
            Record r = records.get(i);
            async("Открытие книги…", () -> {
                Fb2 b = Fb2.parse(file(r.fileId));
                return new Opened(r, b, null, null);
            }, this::chooseInitial);
        });
    }

    private static final class Position {
        final double percent;
        final boolean matched;
        final int offset;

        Position(Fb2 book, JSONObject remote) {
            percent = remote.optDouble("percentage", 0);
            int point = book.positions.resolve(remote.optString("cfi", ""), book.text);
            matched = point >= 0;
            offset = matched ? point : fromPercent(book, percent);
        }

        String description() {
            return String.format(Locale.US, "%.2f%% · %s", percent, matched ? "по CFI" : "приблизительно по проценту");
        }
    }

    private void chooseInitial(Opened o) {
        String k = positionKey(o);
        int saved = Navigation.boundary(o.book.text, prefs.getInt(k, 0));
        if (o.warning != null) message("Позиция сервера недоступна. Используется место на планшете.");
        if (o.remote == null) {
            openReader(o, saved);
            return;
        }
        Position remote = new Position(o.book, o.remote);
        if (prefs.contains(k) && saved != remote.offset) {
            new AlertDialog.Builder(this).setTitle("Откуда продолжить?").setMessage(String.format(Locale.US, "Планшет %.2f%%\nСервер %s", percent(o.book, saved), remote.description())).setPositiveButton("Планшет", (d,w) -> openReader(o, saved)).setNegativeButton("Сервер", (d,w) -> openReader(o, remote.offset)).setNeutralButton("Отмена", null).show();
        } else {
            openReader(o, remote.offset);
            if (remote.offset > 0) message("С сервера " + remote.description());
        }
    }

    private static double percent(Fb2 b, int at) {
        return Math.max(0, Math.min(100, 100.0 * at / b.text.length()));
    }

    private static int fromPercent(Fb2 b, double p) {
        if (Double.isNaN(p) || Double.isInfinite(p)) p = 0;
        return (int)Math.round(Math.max(0, Math.min(100, p)) * b.text.length() / 100.0);
    }

    // Keep pre-0.0.11 offsets under the original key, tied to the first text
    // seen after updating. A replacement under the same fileId gets its own key.
    private String positionKey(Opened o) {
        String first = prefs.getString(key(o.record.fileId, "firstText"), o.book.revision);
        return key(o.record.fileId, first.equals(o.book.revision) ? "offset" : "offset_" + o.book.revision);
    }

    private void openReader(Opened o, int at) {
        readerOrigin = screen;
        style = ReaderStyle.read(prefs);
        current = o.record;
        if (current.onlineOnly) message("Книга открыта для чтения. Скачивание недоступно (HTTP 403).");
        book = o.book;
        final int openedId=current.fileId;
        final File localFile=current.onlineOnly ? null : new File(new File(getFilesDir(),scope),openedId+".fb2");
        pictures=new PictureCache(localFile==null ? null : id -> {
            try (InputStream input=new BufferedInputStream(new FileInputStream(localFile))) {
                return Fb2Pictures.readOne(input,android.util.Xml.newPullParser(),id);
            }
        });
        positionKey = positionKey(o);
        String first = key(current.fileId, "firstText");
        if (!prefs.contains(first)) prefs.edit().putString(first, book.revision).apply();
        navigation = new ReaderNavigation(book, prefs, key(current.fileId, "marks"), new ReaderNavigation.Actions() {
            @Override public AlertDialog.Builder dialog() { return readerDialog(); }
            @Override public void go(int target, int length) {
                if (book == o.book) jump(target, length);
            }
            @Override public void find(String query, int from) {
                Fb2 source = o.book;
                async("Поиск по книге…", () -> Navigation.find(source.text, query, from), hits -> {
                    if (book == source && navigation != null) navigation.results(query, hits);
                });
            }
        });
        returnOffset = navigation.previous();
        offset = clamp(at);
        int savedVisual=prefs.getInt(positionKey+"_visual",-1);
        visualStart=savedVisual>=0 && savedVisual<book.pictures.length(book.text)
                && book.pictures.source(savedVisual)==offset ? savedVisual : -1;
        autoStatus = current.syncWarning;
        if (current.session != null) {
            attachSender(current.session);
            current.session = null;
        } else if (autoEnabled() && autoStatus == null) {
            autoStatus = "Открыто из скачанных. Возобнови автоотправку вручную для этой книги.";
        }
        reader();
        startReading();
        if (autoStatus != null) message(autoStatus);
    }

    private int clamp(int at) {
        return Navigation.boundary(book.text, at);
    }

    private void fullscreen() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION);
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        updateClock(focused);
        if (focused && !"login".equals(screen)) {
            hideKeyboard();
            if (pane != null) fullscreen();
        }
    }

    @Override public boolean onKeyDown(int code, KeyEvent event) {
        if (code == KeyEvent.KEYCODE_MENU && pane != null) {
            if (!busy && event.getRepeatCount() == 0) pane.toggle();
            return true;
        }
        if (pane != null && style.paged && style.volume && !pane.overlay() && !pane.isOpen() && !busy
                && (code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_VOLUME_UP)) {
            volumeDown = code;
            if (event.getRepeatCount() == 0) moveWindow(code == KeyEvent.KEYCODE_VOLUME_DOWN ? 1 : -1);
            return true;
        }
        return super.onKeyDown(code, event);
    }

    @Override public boolean onKeyUp(int code, KeyEvent event) {
        if (volumeDown != 0 && volumeDown == code) {
            volumeDown = 0;
            return true;
        }
        return super.onKeyUp(code, event);
    }

    private String mode() {
        return api == null ? "Офлайн" : current.onlineOnly ? "Без скачивания" : "На устройстве";
    }

    private void reader() {
        // Keep the originating list and its scroll position, detached while reading.
        hideKeyboard();
        screen = "reader";
        fullscreen();
        ReaderStyle.light(getWindow(), style.brightness);
        pane = new ReaderPane(this, current.name, style, mode(), new ReaderPane.Actions() {
            @Override public void light(int value, boolean save) {
                ReaderStyle.light(getWindow(), value);
                if (save) {
                    style.brightness = value;
                    prefs.edit().putInt("brightness", value).apply();
                }
            }
            @Override public void leave() { closeBook(); }
            @Override public void contents() { navigation.contents(offset); }
            @Override public void bookmarks() { navigation.bookmarks(offset); }
            @Override public void search() { navigation.search(); }
            @Override public void seek(int target) { jump(target); }
            @Override public void picture(Fb2Pictures.Item item) { openPicture(item); }
            @Override public void readNote(Fb2Notes.Link link, int bottom) { openNote(link,bottom); }
            @Override public void appearance() { readerSettings(); }
            @Override public void sync() { comparePositions(); }
            @Override public void move(int direction) { moveWindow(direction); }
            @Override public void scrolled(ScrollView source) {
                if (style.paged || scroll != source || restoring || pane == null || pane.overlay()) return;
                int next = visibleOffset();
                if (offset != next) {
                    offset = next;
                    updateIndicator();
                }
            }
            @Override public void undo() {
                if (returnOffset >= 0 && !restoring) {
                    int target = returnOffset;
                    returnOffset = -1;
                    visualStart=-1;
                    navigation.select(0, 0);
                    if (sender != null) sender.cancelPending();
                    pane.panels(false);
                    renderAt(target);
                }
            }
        });
        pane.pages(style.paged, style.mirror);
        text = pane.text;
        scroll = pane.scroll;
        scroll.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (v != scroll || restoring || oldBottom <= oldTop || oldRight <= oldLeft) return;
            if (right-left == oldRight-oldLeft && bottom-top == oldBottom-oldTop) return;
            // A late IME resize can arrive after the initial page was already measured.
            if (right > left && bottom > top) renderAt(offset);
        });
        pane.setFocusableInTouchMode(true);
        setContentView(pane);
        pane.requestFocus();
        renderAt(offset);
        if (style.paged && !prefs.getBoolean("pageHint", false)) {
            message("Коснись края или проведи вбок, чтобы листать. Меню открывается по центру.");
            prefs.edit().putBoolean("pageHint", true).apply();
        } else if (!style.paged && !prefs.getBoolean("readerHint", false)) {
            message("Коснись центра, чтобы открыть меню. В конце текста проведи вверх ещё раз.");
            prefs.edit().putBoolean("readerHint", true).apply();
        }
    }

    private void openPicture(Fb2Pictures.Item item) {
        if (busy || restoring || pane==null || pane.overlay()) return;
        if (current.onlineOnly && item.resource.deferred && api!=null) {
            Api connection=api;
            int id=current.fileId;
            readerDialog().setTitle("Загрузить иллюстрацию?")
                    .setMessage("Для просмотра нужно повторно прочитать FB2 с сервера. Файл не сохранится на устройстве.")
                    .setNegativeButton("Отмена",null)
                    .setPositiveButton("Загрузить",(d,w) -> pane.zoom(item,pictures,key -> connection.readPicture(id,key))).show();
        } else if (pictures.available(item.resource)) pane.zoom(item,pictures,null);
        else message("Иллюстрация недоступна");
    }

    private void openNote(Fb2Notes.Link link, int bottom) {
        if (busy || restoring || pane == null || pane.overlay()) return;
        Fb2Notes.Target target = link.target;
        String label = link.label(book.text);
        if (target != null && target.deferred && !current.onlineOnly) {
            ReaderPane owner = pane;
            int id = current.fileId;
            async("Открытие сноски…", () -> {
                try { return Fb2Notes.fromCache(file(id),target.id,android.util.Xml.newPullParser()); }
                catch (Exception unavailable) { return null; }
            }, value -> {
                if (pane == owner) showNote(label,value,bottom);
            });
        } else showNote(label, target == null ? null : target.text(), bottom);
    }

    private void showNote(String label, String value, int bottom) {
        if (value == null) message("Сноска недоступна");
        else pane.note(label,value,bottom);
    }

    private boolean autoEnabled() {
        return api != null && prefs.getBoolean(scope + "_autoPage", false);
    }

    private void attachSender(ProgressSync.Session session) {
        if (sender != null) sender.stop();
        autoStatus = null;
        sender = new AutoSender(session, offset, (saved, error) -> {
            if (destroyed) return;
            if (error != null) {
                sender = null;
                autoStatus = "Автоотправка приостановлена. Место сохранено на планшете.";
                if (error instanceof IOException && error.getMessage() != null
                        && error.getMessage().contains("CFI")) autoStatus = "Нет точного CFI. Автоотправка приостановлена.";
                message(autoStatus + " Проверь «Синхронизация».");
            } else if (saved) {
                autoStatus = "Последняя отправка подтверждена сервером.";
            }
            if (closing && (sender == null || !sender.sending())) finishClosing();
        });
    }

    private void closeBook() {
        if (closing) return;
        finishReading();
        saveLocal();
        if (sender != null && sender.flush()) {
            closing = busy = true;
            loading = ProgressDialog.show(this, "BookOrbit Legacy", "Отправка позиции…", true, false);
            return;
        }
        finishClosing();
    }

    private void finishClosing() {
        if (closing) {
            loading.dismiss();
            loading = null;
            busy = closing = false;
        }
        if (sender != null) sender.stop();
        sender = null;
        renderId++;
        pages = null;
        screen = readerOrigin;
        if (pictures!=null) pictures.close();
        pictures=null;
        navigation = null;
        current = null;
        book = null;
        scroll = null;
        text = null;
        pane = null;
        ReaderStyle.light(getWindow(), -1);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
        setContentView(root);
    }

    private AlertDialog.Builder readerDialog() {
        return new AlertDialog.Builder(this, style.theme == ReaderStyle.NIGHT ? AlertDialog.THEME_HOLO_DARK : AlertDialog.THEME_HOLO_LIGHT);
    }

    private void readerSettings() {
        new ReaderSettings(this, prefs, chosen -> {
            if (sender != null && !chosen.paged) sender.cancelPending();
            style = chosen;
            style.save(prefs);
            reader();
        }).show();
    }

    private void jump(int at) { jump(at, 0); }

    private void jump(int at, int highlightLength) {
        if (pane == null || restoring) return;
        at = clamp(at);
        pane.panels(false);
        visualStart=highlightLength>0 ? book.pictures.visual(at,true) : -1;
        navigation.select(at, highlightLength);
        if (sender != null) sender.cancelPending();
        if (offset != at) returnOffset = offset;
        renderAt(at);
    }

    private void moveWindow(int direction) {
        if (restoring || busy || pane.overlay()) return;
        if (style.paged) {
            if (pages == null) return;
            pane.panels(false);
            if (!pages.turn(direction)) {
                message(direction > 0 ? "Конец книги" : "Начало книги");
                return;
            }
            int previousOffset=offset;
            showPage();
            if (sender != null && previousOffset!=offset) sender.moved(offset);
            return;
        }
        if (direction > 0) {
            if (chunkEnd < book.text.length()) jump(chunkEnd);
            else {
                pane.panels(false);
                scroll.fullScroll(View.FOCUS_DOWN);
                message("Конец книги");
            }
        } else if (chunkStart > 0) {
            pane.panels(false);
            returnOffset = offset;
            renderAt(chunkStart - 1, true);
        } else {
            jump(0);
        }
    }

    private void renderAt(int at) {
        renderAt(at, false);
    }

    private BookLayout bookLayout(int w,int h) {
        return new BookLayout(book,pictures,w-text.getPaddingLeft()-text.getPaddingRight(),
                h-text.getPaddingTop()-text.getPaddingBottom(),Math.round(text.getTextSize()),dp(style.indent));
    }

    private void showPage() {
        visualStart=pages.start();
        offset=book.pictures.source(visualStart);
        pictures.viewport(text::invalidate);
        pane.display(book, navigation.highlight(pages.displayed(), visualStart, style.theme == ReaderStyle.NIGHT),visualStart);
        scroll.scrollTo(0, 0);
        persistOffset();
        updateIndicator();
    }

    private void repaginate() {
        restoring = true;
        int render = ++renderId;
        ScrollView target = scroll;
        target.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                target.getViewTreeObserver().removeOnPreDrawListener(this);
                if (render != renderId || scroll != target || !style.paged) return true;
                int anchor=visualStart>=0 && book.pictures.source(visualStart)==offset ?
                        visualStart : book.pictures.visual(offset);
                pages = new PageFlow(book.text, anchor, text, target.getWidth(), target.getHeight(), dp(style.indent),
                        bookLayout(target.getWidth(),target.getHeight()));
                showPage();
                restoring = false;
                return false;
            }
        });
        target.requestLayout();
    }

    private void renderAt(int at, boolean tail) {
        offset = clamp(at);
        pages = null;
        if (style.paged) {
            repaginate();
            return;
        }
        int anchor = Math.min(offset, book.text.length() - 1);
        // Keep the entire surrogate pair in the following block at a split.
        if (anchor + 1 < book.text.length() && (anchor + 1) % CHUNK == 0
                && Fb2Positions.isLowSurrogate(book.text.charAt(anchor + 1))) anchor++;
        int chunkIndex = anchor / CHUNK;
        chunkStart = chunkIndex * CHUNK;
        chunkEnd = Math.min(book.text.length(), (chunkIndex + 1) * CHUNK);
        if (chunkStart > 0 && Fb2Positions.isLowSurrogate(book.text.charAt(chunkStart))) {
            if (offset == chunkStart) offset--;
            chunkStart--;
        }
        if (chunkEnd < book.text.length() && Fb2Positions.isLowSurrogate(book.text.charAt(chunkEnd))) chunkEnd--;
        restoring = true;
        final int render = ++renderId;
        final int wanted = offset;
        final ScrollView active = scroll;
        final TextView tv = text;
        int from=book.pictures.visual(chunkStart);
        int to=book.pictures.visual(chunkEnd,chunkEnd==book.text.length());
        pictures.viewport(tv::invalidate);
        int width=active.getWidth()>0 ? active.getWidth() : getResources().getDisplayMetrics().widthPixels;
        int height=active.getHeight()>0 ? active.getHeight() : getResources().getDisplayMetrics().heightPixels;
        pane.display(book, navigation.highlight(bookLayout(width,height).format(from,to),
                from, style.theme == ReaderStyle.NIGHT),from);
        updateIndicator();
        if (!tail) persistOffset();
        // A posted callback can run before the TextView has been measured on KitKat.
        tv.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                tv.getViewTreeObserver().removeOnPreDrawListener(this);
                if (render != renderId || scroll != active || !"reader".equals(screen)) return true;
                if (tv.getLayout() != null) {
                    int visual=visualStart>=0 && book.pictures.source(visualStart)==wanted ? visualStart : book.pictures.visual(wanted);
                    int within = Math.max(0, Math.min(tv.length(), visual - from));
                    int line = tv.getLayout().getLineForOffset(within);
                    active.scrollTo(0, tail ? tv.getHeight()
                            : tv.getLayout().getLineTop(line) + tv.getTotalPaddingTop());
                }
                active.post(() -> {
                    if (render == renderId && scroll == active) {
                        restoring = false;
                        offset = tail ? visibleOffset() : wanted;
                        if (tail) persistOffset();
                        updateIndicator();
                    }
                });
                return true;
            }
        });
    }

    private int visibleOffset() {
        if (scroll == null || text == null || text.getLayout() == null) return offset;
        int y = Math.max(0, scroll.getScrollY() - text.getTotalPaddingTop());
        int line = text.getLayout().getLineForVertical(y);
        visualStart=book.pictures.visual(chunkStart)+text.getLayout().getLineStart(line);
        return clamp(book.pictures.source(visualStart));
    }

    private void updateIndicator() {
        if (pane == null) return;
        pane.update(book, offset, mode(), pages==null ? offset>0 : pages.start()>0, returnOffset >= 0);
        if (pages != null) pane.lastPage(pages.end() == book.pictures.length(book.text));
    }

    private void persistOffset() {
        if (current == null || book == null || navigation == null) return;
        SharedPreferences.Editor editor = prefs.edit().putInt(positionKey, offset);
        if (!book.pictures.items.isEmpty()) editor.putInt(positionKey+"_visual",visualStart);
        navigation.saveHistory(editor, returnOffset);
        editor.apply();
    }

    private void saveLocal() {
        if (!"reader".equals(screen) || book == null || current == null) return;
        persistOffset();
    }

    private void push() {
        if (api == null || restoring || current == null) return;
        saveLocal();
        if (sender != null) sender.cancelPending();
        final Record record = current;
        final Api client = api;
        final Fb2 opened = book;
        final int at = offset;
        async("Проверка позиции и файла…", () -> ProgressSync.prepare(client, record.fileId,
                opened, at, record.onlineOnly ? null : file(record.fileId)), plan -> {
            readerDialog().setTitle("Отправить место на сервер?")
                    .setMessage(plan.description())
                    .setNegativeButton("Отмена", null)
                    .setPositiveButton("Отправить", (d, w) -> {
                        if (current != record || api != client || offset != at || book != opened) {
                            message("Место на планшете изменилось. Сравни позиции заново.");
                            return;
                        }
                        if (sender != null) {
                            sender.stop();
                            sender = null;
                            autoStatus = "Автоотправка приостановлена до подтверждения позиции.";
                        }
                        async("Проверка и сохранение…", () -> {
                            plan.confirm();
                            return String.format(Locale.US, "Сервер подтвердил %.2f%% · по CFI", plan.percentage);
                        }, status -> {
                            if (autoEnabled()) attachSender(new ProgressSync.Session(plan, opened));
                            pane.panels(false);
                            message(status);
                        });
                    }).show();
        });
    }

    private void enableAuto() {
        readerDialog().setTitle("Автоотправка страниц")
                .setMessage("Для этого профиля — через 5 секунд после перелистывания или сразу при выходе. "
                        + "Только вперёд по CFI. Первая отправка сверит скачанную книгу с сервером. "
                        + "Проверка файла выполняется один раз за сеанс.\n\n"
                        + "BookOrbit может обновить статус книги и связанную аудиопозицию.")
                .setNegativeButton("Отмена", null).setPositiveButton("Включить", (d,w) ->
                    async("Проверка позиции…", () -> new ProgressSync.Session(api, current.fileId, book,
                            current.onlineOnly ? null : file(current.fileId)), session -> {
                        prefs.edit().putBoolean(scope + "_autoPage", true).apply();
                        attachSender(session);
                        pane.panels(false);
                        message(style.paged ? "Автоотправка включена со следующей страницы."
                                : "Для автоотправки выбери «Аа» → «Страницы».");
                    })).show();
    }

    private void comparePositions() {
        if (restoring) return;
        if (api == null) {
            showPositions(null, false);
            return;
        }
        if (sender != null) {
            if (sender.sending()) {
                message("Идёт отправка позиции. Дождись завершения.");
                return;
            }
            sender.pause();
        }
        final int id = current.fileId;
        async("Сравнение позиций…", () -> {
            try { return new JSONObject[]{api.progress(id)}; }
            catch (Exception unavailable) { return new JSONObject[0]; }
        }, result -> showPositions(result.length == 0 ? null : result[0], result.length == 0));
    }

    private void showPositions(JSONObject data, boolean failed) {
        if (failed && sender != null) {
            sender.stop();
            sender = null;
            autoStatus = "Автоотправка приостановлена. Проверь подключение.";
        }
        Position remote = data == null ? null : new Position(book, data);
        String local = book.positions.encode(offset, book.text) == null ? "нет точного CFI" : "по CFI";
        String server = api == null ? "Офлайн. Для обмена войди в BookOrbit."
                : failed ? "Позиция сервера недоступна. Проверь сеть и вход."
                : remote == null ? "На сервере нет позиции." : "Сервер · " + remote.description();
        String summary = String.format(Locale.US, "Планшет · %.2f%% · %s\n\n%s", percent(book, offset), local, server);
        AlertDialog.Builder builder = readerDialog().setTitle("Синхронизация").setNegativeButton("Закрыть", null);
        Context themed = builder.getContext();
        LinearLayout form = new LinearLayout(themed);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(16), dp(8), dp(16), dp(8));
        TextView info = new TextView(themed);
        info.setTextSize(16);
        info.setText(summary);
        form.addView(info);
        CheckBox automatic = new CheckBox(themed);
        automatic.setMinHeight(dp(48));
        automatic.setText("Автоотправка страниц · 5 с");
        automatic.setChecked(autoEnabled());
        automatic.setEnabled(api != null);
        form.addView(automatic);
        if (autoEnabled()) {
            TextView detail = new TextView(themed);
            detail.setText(!style.paged ? "Доступно в режиме «Страницы»." :
                    autoStatus == null ? "Только вперёд. При выходе — сразу." : autoStatus);
            form.addView(detail);
        }
        CheckBox stats = new CheckBox(themed);
        stats.setMinHeight(dp(48));
        stats.setText("Учитывать время в BookOrbit");
        stats.setChecked(tracking());
        form.addView(stats);
        TextView summaryTime = new TextView(themed);
        summaryTime.setText(sessions == null ? "Учёт и отправка сеансов выключены." :
                "Сеанс: " + reading.seconds(SystemClock.elapsedRealtime()) + " с · " + sessions.status()
                + "\nОт 10 с. Пауза через 5 минут без действий. Позиция не отправляется со статистикой.");
        form.addView(summaryTime);
        ScrollView container = new ScrollView(themed);
        container.addView(form);
        AlertDialog dialog = builder.setView(container).create();
        stats.setOnClickListener(v -> {
            if (reading != null) reading.pause(SystemClock.elapsedRealtime());
            reading = null;
            prefs.edit().putBoolean(scope + "_readingTime", stats.isChecked()).apply();
            bindSessions();
            startReading();
            dialog.dismiss();
            message(stats.isChecked() ? "Учёт времени включён." :
                    "Учёт и отправка приостановлены. Очередь останется до повторного включения.");
        });
        automatic.setOnClickListener(v -> {
            if (!automatic.isChecked()) {
                if (sender != null) sender.stop();
                sender = null;
                autoStatus = null;
                prefs.edit().putBoolean(scope + "_autoPage", false).apply();
                message("Автоотправка выключена.");
            } else enableAuto();
            dialog.dismiss();
        });
        if (autoEnabled() && sender == null) {
            addSyncButton(form, dialog, "Возобновить для этой книги", this::enableAuto);
        }
        if (remote != null) addSyncButton(form, dialog, "↓ С сервера", () ->
                readerDialog().setTitle("Перейти к позиции сервера?")
                        .setMessage(remote.description() + "\nИзменится только место на планшете.")
                        .setPositiveButton("Перейти", (confirm,button) -> {
                            jump(remote.offset);
                            message("С сервера " + remote.description());
                        }).setNegativeButton("Отмена", null).show());
        if (api != null) addSyncButton(form, dialog, "↑ На сервер", this::push);
        dialog.setOnDismissListener(d -> { if (sender != null) sender.resume(); });
        dialog.show();
    }

    private void addSyncButton(LinearLayout form, AlertDialog dialog, String label, Runnable action) {
        Button button = new Button(form.getContext());
        button.setAllCaps(false);
        button.setText(label);
        button.setMinHeight(dp(48));
        button.setOnClickListener(v -> {
            if (sender != null) sender.cancelPending();
            dialog.dismiss();
            action.run();
        });
        form.addView(button);
    }

    @Override
    public void onBackPressed() {
        if (busy) return;
        if (pane != null) {
            if (pane.closePicture()) return;
            if (pane.showingNote()) pane.closeNote();
            else if (pane.isOpen()) pane.panels(false);
            else closeBook();
        } else if ("catalog".equals(screen)) {
            libraries();
        } else if (!"home".equals(screen) && !(login != null && api == null)) {
            home();
        } else super.onBackPressed();
    }
}
