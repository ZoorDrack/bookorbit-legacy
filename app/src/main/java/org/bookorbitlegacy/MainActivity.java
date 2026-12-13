package org.bookorbitlegacy;

import android.app.*;
import android.os.*;
import android.content.*;
import android.graphics.Color;
import android.text.InputType;
import android.view.*;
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
    private static final String DEFAULT_SERVER = "";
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
    private boolean showStatus;
    private int chunkStart;
    private int chunkEnd;
    private int offset;
    private boolean restoring;
    private int renderId;
    private ProgressDialog loading;
    private int fontSize = 22;
    private boolean night = false;

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("legacy", MODE_PRIVATE);
        scope = prefs.getString("scope", "");
        fontSize = prefs.getInt("font", 22);
        night = prefs.getBoolean("night", false);
        home();
    }

    @Override
    protected void onPause() {
        saveLocal();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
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

    private void reset(String name) {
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
        reset("home");
        heading("BookOrbit Legacy 0.0.7");
        info(api == null ? "Сервер не подключён. Скачанные книги доступны без сети." : "Подключено: " + api.base);
        addButton(api == null ? "Подключиться к BookOrbit" : "Библиотеки", () -> {
            if (api == null) loginScreen(); else libraries();
        });
        addButton("Скачанные книги", this::offline);
        if (api != null) addButton("Другое подключение", this::loginScreen);
        info("FB2 · Место чтения сохраняется на планшете. Отправка на сервер вручную, только вперёд и с подтверждением.");
    }

    private EditText field(String hint, String value, boolean password) {
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setHint(hint);
        e.setText(value);
        e.setInputType(password ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        root.addView(e, new LinearLayout.LayoutParams(-1, -2));
        return e;
    }

    private void loginScreen() {
        reset("login");
        heading("Подключение");
        EditText server = field("Адрес сервера", prefs.getString("server", DEFAULT_SERVER), false);
        server.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        info("Пример адреса: books.example.org или 10.0.0.2:8096. Для домена используется HTTPS.");
        EditText username = field("Имя пользователя", prefs.getString("username", ""), false);
        EditText password = field("Пароль", "", true);
        info("Пароль и токены не сохраняются после завершения процесса. HTTP не шифруется: используй только доверенную домашнюю сеть; для внешнего доступа — HTTPS или VPN.");
        addButton("Войти", () -> {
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
                message("Введи логин и пароль");
                return;
            }
            Runnable go = () -> async("Подключение…", () -> {
                connection.login(u, p);
                return connection;
            }, (a) -> {
                api = a;
                scope = scopeKey(a.base, a.userId);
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
        addButton("Проверить HTTPS без входа", () -> {
            String address = server.getText().toString();
            async("Проверка HTTPS…", () -> new Api(address).checkHttps(),
                    result -> new AlertDialog.Builder(this).setTitle("Проверка HTTPS")
                            .setMessage(result).setPositiveButton("ОК", null).show());
        });
        addButton("Назад", this::home);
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
                remote = api.progress(r.fileId);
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
        String k = key(o.record.fileId, "offset");
        int saved = prefs.getInt(k, 0);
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

    private void openReader(Opened o, int at) {
        readerOrigin = screen;
        returnOffset = -1;
        showStatus = prefs.getBoolean("readerStatus", true);
        current = o.record;
        if (current.onlineOnly) message("Книга открыта для чтения. Скачивание недоступно (HTTP 403).");
        book = o.book;
        offset = clamp(at);
        reader();
    }

    private int clamp(int at) {
        return Math.max(0, Math.min(book.text.length(), at));
    }

    private void fullscreen() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION);
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && pane != null) fullscreen();
    }

    @Override public boolean onKeyDown(int code, KeyEvent event) {
        if (code == KeyEvent.KEYCODE_MENU && pane != null) {
            if (!busy && event.getRepeatCount() == 0) pane.toggle();
            return true;
        }
        return super.onKeyDown(code, event);
    }

    private String mode() {
        return api == null ? "Офлайн" : current.onlineOnly ? "Без скачивания" : "На устройстве";
    }

    private void reader() {
        // Keep the originating list and its scroll position, detached while reading.
        screen = "reader";
        fullscreen();
        pane = new ReaderPane(this, current.name, night, fontSize, showStatus, mode(), new ReaderPane.Actions() {
            @Override public void leave() { closeBook(); }
            @Override public void contents() { toc(); }
            @Override public void appearance() { readerSettings(); }
            @Override public void sync() { comparePositions(); }
            @Override public void move(int direction) { moveWindow(direction); }
            @Override public void scrolled(ScrollView source) {
                if (scroll != source || restoring || pane == null) return;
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
                    pane.panels(false);
                    renderAt(target);
                }
            }
        });
        text = pane.text;
        scroll = pane.scroll;
        setContentView(pane);
        renderAt(offset);
        if (!prefs.getBoolean("readerHint", false)) {
            message("Коснись центра, чтобы открыть меню. В конце текста проведи вверх ещё раз.");
            prefs.edit().putBoolean("readerHint", true).apply();
        }
    }

    private void closeBook() {
        saveLocal();
        renderId++;
        screen = readerOrigin;
        current = null;
        book = null;
        scroll = null;
        text = null;
        pane = null;
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
        setContentView(root);
    }

    private AlertDialog.Builder readerDialog() {
        return new AlertDialog.Builder(this, night ? AlertDialog.THEME_HOLO_DARK : AlertDialog.THEME_HOLO_LIGHT);
    }

    private void readerSettings() {
        AlertDialog.Builder builder = readerDialog();
        Context themed = builder.getContext();
        LinearLayout form = new LinearLayout(themed);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(16), dp(8), dp(16), 0);
        LinearLayout sizes = new LinearLayout(themed);
        Button smaller = new Button(themed);
        smaller.setText("А−");
        smaller.setContentDescription("Уменьшить шрифт");
        Button larger = new Button(themed);
        larger.setText("А+");
        larger.setContentDescription("Увеличить шрифт");
        TextView value = new TextView(themed);
        value.setTextSize(20);
        value.setGravity(Gravity.CENTER);
        sizes.addView(smaller, new LinearLayout.LayoutParams(0, dp(48), 1));
        sizes.addView(value, new LinearLayout.LayoutParams(0, dp(48), 1));
        sizes.addView(larger, new LinearLayout.LayoutParams(0, dp(48), 1));
        form.addView(sizes);
        final int[] size = {fontSize};
        Runnable refresh = () -> {
            value.setText(String.valueOf(size[0]));
            smaller.setEnabled(size[0] > 14);
            larger.setEnabled(size[0] < 40);
        };
        refresh.run();
        smaller.setOnClickListener(v -> { size[0] -= 2; refresh.run(); });
        larger.setOnClickListener(v -> { size[0] += 2; refresh.run(); });
        CheckBox dark = new CheckBox(themed);
        dark.setText("Ночная тема");
        dark.setChecked(night);
        form.addView(dark, new LinearLayout.LayoutParams(-1, dp(48)));
        CheckBox status = new CheckBox(themed);
        status.setText("Строка прогресса");
        status.setChecked(showStatus);
        form.addView(status, new LinearLayout.LayoutParams(-1, dp(48)));
        ScrollView container = new ScrollView(themed);
        container.addView(form);
        builder.setTitle("Оформление").setView(container).setNegativeButton("Отмена", null)
                .setPositiveButton("Применить", (d,w) -> {
                    fontSize = size[0];
                    night = dark.isChecked();
                    showStatus = status.isChecked();
                    prefs.edit().putInt("font", fontSize).putBoolean("night", night)
                            .putBoolean("readerStatus", showStatus).apply();
                    reader();
                }).show();
    }

    private void jump(int at) {
        if (pane == null || restoring) return;
        pane.panels(false);
        if (offset == at) return;
        returnOffset = offset;
        renderAt(at);
    }

    private void moveWindow(int direction) {
        if (restoring || busy) return;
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

    private void renderAt(int at, boolean tail) {
        offset = clamp(at);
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
        tv.setText(book.text.substring(chunkStart, chunkEnd));
        updateIndicator();
        if (!tail) persistOffset();
        // A posted callback can run before the TextView has been measured on KitKat.
        tv.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                tv.getViewTreeObserver().removeOnPreDrawListener(this);
                if (render != renderId || scroll != active || !"reader".equals(screen)) return true;
                if (tv.getLayout() != null) {
                    int within = Math.max(0, Math.min(tv.length(), wanted - chunkStart));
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
        return clamp(chunkStart + text.getLayout().getLineStart(line));
    }

    private void updateIndicator() {
        if (pane != null) pane.update(book, offset, mode(), chunkStart > 0 || offset > 0, returnOffset >= 0);
    }

    private void persistOffset() {
        if (current != null && book != null) prefs.edit().putInt(key(current.fileId, "offset"), offset).apply();
    }

    private void saveLocal() {
        if (!"reader".equals(screen) || book == null || current == null) return;
        persistOffset();
    }

    private void toc() {
        if (book.chapters.isEmpty()) {
            message("Оглавление не найдено");
            return;
        }
        String[] titles = new String[book.chapters.size()];
        for (int i = 0; i < titles.length; i++) titles[i] = book.chapters.get(i).title;
        readerDialog().setTitle("Оглавление").setItems(titles, (d,i) -> jump(book.chapters.get(i).offset)).setNegativeButton("Закрыть", null).show();
    }

    private void push() {
        if (api == null || restoring || current == null) return;
        saveLocal();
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
                        async("Проверка и сохранение…", () -> {
                            plan.confirm();
                            return String.format(Locale.US, "Сервер подтвердил %.2f%% · по CFI", plan.percentage);
                        }, status -> {
                            pane.panels(false);
                            message(status);
                        });
                    }).show();
        });
    }

    private void comparePositions() {
        if (restoring) return;
        if (api == null) {
            showPositions(null);
            return;
        }
        final int id = current.fileId;
        async("Сравнение позиций…", () -> api.progress(id), this::showPositions);
    }

    private void showPositions(JSONObject data) {
        Position remote = data == null ? null : new Position(book, data);
        String local = book.positions.encode(offset, book.text) == null ? "нет точного CFI" : "по CFI";
        String server = api == null ? "Офлайн. Для обмена войди в BookOrbit."
                : remote == null ? "На сервере нет позиции." : "Сервер · " + remote.description();
        String summary = String.format(Locale.US, "Планшет · %.2f%% · %s\n\n%s", percent(book, offset), local, server);
        AlertDialog.Builder dialog = readerDialog().setTitle("Синхронизация")
                .setMessage(summary).setNegativeButton("Закрыть", null);
        if (remote != null) dialog.setNeutralButton("↓ С сервера", (d,w) ->
                readerDialog().setTitle("Перейти к позиции сервера?")
                        .setMessage(remote.description() + "\nИзменится только место на планшете.")
                        .setPositiveButton("Перейти", (confirm,button) -> {
                            jump(remote.offset);
                            message("С сервера " + remote.description());
                        }).setNegativeButton("Отмена", null).show());
        if (api != null) dialog.setPositiveButton("↑ На сервер", (d,w) -> push());
        dialog.show();
    }

    @Override
    public void onBackPressed() {
        if (busy) return;
        if (pane != null) {
            if (pane.isOpen()) pane.panels(false);
            else closeBook();
        } else if ("catalog".equals(screen)) {
            libraries();
        } else if (!"home".equals(screen)) {
            home();
        } else super.onBackPressed();
    }
}
