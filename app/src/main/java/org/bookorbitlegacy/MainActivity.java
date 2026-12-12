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
    private TextView indicator;
    private TextView syncLabel;
    private int chunkStart;
    private int chunkEnd;
    private int offset;
    private int chunkIndex;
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
        indicator = null;
        syncLabel = null;
        reset("home");
        heading("BookOrbit Legacy 0.0.6");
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
        indicator = null;
        syncLabel = null;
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
            if (remote.offset > 0) syncLabel.setText("С сервера " + remote.description());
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
        current = o.record;
        if (current.onlineOnly) message("Книга открыта для чтения. Скачивание недоступно (HTTP 403).");
        book = o.book;
        offset = clamp(at);
        reader();
    }

    private int clamp(int at) {
        return Math.max(0, Math.min(book.text.length(), at));
    }

    private void reader() {
        reset("reader");
        root.setBackgroundColor(night ? 0xff171717 : 0xfff6f2e8);
        LinearLayout top = row();
        rowButton(top, "←", this::offline);
        rowButton(top, "Главы", this::toc);
        rowButton(top, "A−", () -> resize(-2));
        rowButton(top, "A+", () -> resize(2));
        rowButton(top, night ? "День" : "Ночь", () -> {
            saveLocal();
            night = !night;
            prefs.edit().putBoolean("night", night).apply();
            reader();
        });
        indicator = label("", 14);
        indicator.setTextColor(night ? 0xffdddddd : 0xff302a24);
        root.addView(indicator);
        scroll = new ScrollView(this);
        scroll.setFillViewport(false);
        text = new TextView(this);
        text.setTextColor(night ? 0xffd8d8d8 : 0xff251f19);
        text.setTextSize(fontSize);
        text.setTypeface(android.graphics.Typeface.SERIF);
        text.setLineSpacing(dp(5), 1.08F);
        text.setPadding(dp(6), dp(4), dp(6), dp(8));
        scroll.addView(text, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        final ScrollView source = scroll;
        scroll.getViewTreeObserver().addOnScrollChangedListener(() -> {
            if (scroll == source && !restoring && "reader".equals(screen) && scroll != null) {
                int next = visibleOffset();
                if (offset != next) {
                    offset = next;
                    updateIndicator();
                }
            }
        });
        LinearLayout nav = row();
        rowButton(nav, "‹ Назад", () -> {
            saveLocal();
            if (chunkIndex > 0) renderAt((chunkIndex - 1) * CHUNK);
        });
        rowButton(nav, "Далее ›", () -> {
            if (chunkEnd < book.text.length()) {
                renderAt(chunkEnd);
            } else {
                offset = book.text.length();
                updateIndicator();
                persistOffset();
                message("Конец книги");
            }
        });
        LinearLayout sync = row();
        rowButton(sync, "↓ С сервера", this::pull);
        if (api != null) rowButton(sync, "↑ На сервер", this::push);
        syncLabel = label(api == null ? "Офлайн · войди для синхронизации" : "Отправка вручную · только вперёд по CFI", 12);
        syncLabel.setTextColor(night ? 0xffdddddd : 0xff302a24);
        root.addView(syncLabel);
        renderAt(offset);
    }

    private void resize(int delta) {
        saveLocal();
        fontSize = Math.max(14, Math.min(40, fontSize + delta));
        prefs.edit().putInt("font", fontSize).apply();
        reader();
    }

    private void renderAt(int at) {
        offset = clamp(at);
        int anchor = Math.min(offset, book.text.length() - 1);
        // Keep the entire surrogate pair in the following block at a split.
        if (anchor + 1 < book.text.length() && (anchor + 1) % CHUNK == 0
                && Fb2Positions.isLowSurrogate(book.text.charAt(anchor + 1))) anchor++;
        chunkIndex = anchor / CHUNK;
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
        persistOffset();
        // A posted callback can run before the TextView has been measured on KitKat.
        tv.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                tv.getViewTreeObserver().removeOnPreDrawListener(this);
                if (render != renderId || scroll != active || !"reader".equals(screen)) return true;
                if (tv.getLayout() != null) {
                    int within = Math.max(0, Math.min(tv.length(), wanted - chunkStart));
                    int line = tv.getLayout().getLineForOffset(within);
                    active.scrollTo(0, tv.getLayout().getLineTop(line) + tv.getTotalPaddingTop());
                }
                active.post(() -> {
                    if (render == renderId && scroll == active) {
                        restoring = false;
                        offset = wanted;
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
        if (indicator != null && book != null) indicator.setText((current.onlineOnly ? "Без скачивания · " : "") + String.format(Locale.US, "%.2f%% · блок %d/%d", percent(book, offset), chunkIndex + 1, (book.text.length() + CHUNK - 1) / CHUNK));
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
        new AlertDialog.Builder(this).setTitle("Оглавление").setItems(titles, (d,i) -> renderAt(book.chapters.get(i).offset)).setNegativeButton("Закрыть", null).show();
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
            new AlertDialog.Builder(this).setTitle("Отправить место на сервер?")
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
                            syncLabel.setText(status);
                            message(status);
                        });
                    }).show();
        });
    }

    private void pull() {
        if (api == null) {
            message("Сначала войди на сервер");
            return;
        }
        final int id = current.fileId;
        async("Получение прогресса…", () -> api.progress(id), (data) -> {
            if (data == null) {
                message("На сервере нет позиции");
                return;
            }
            Position remote = new Position(book, data);
            new AlertDialog.Builder(this).setTitle("Перейти к позиции сервера?").setMessage(remote.description() + "\nИзменится только место на планшете.").setPositiveButton("Перейти", (d,w) -> {
                renderAt(remote.offset);
                syncLabel.setText("С сервера " + remote.description());
            }).setNegativeButton("Отмена", null).show();
        });
    }

    @Override
    public void onBackPressed() {
        if (busy) return;
        if ("reader".equals(screen)) {
            offline();
        } else if ("catalog".equals(screen)) {
            libraries();
        } else if (!"home".equals(screen)) {
            home();
        } else super.onBackPressed();
    }
}
