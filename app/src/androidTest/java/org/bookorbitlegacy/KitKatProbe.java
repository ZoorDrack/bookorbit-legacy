package org.bookorbitlegacy;

import android.app.Instrumentation;
import android.content.SharedPreferences;
import android.os.Bundle;
import java.io.InputStream;
import java.net.URL;
import java.net.Socket;
import javax.net.ssl.SSLSocket;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLException;

/** CI only. No test authority or endpoint is included in the application APK. */
public final class KitKatProbe extends Instrumentation {
    private String phase;

    @Override public void onCreate(Bundle args) {
        phase=args==null ? null : args.getString("cold");
        super.onCreate(args);
        start();
    }

    private String connect(LegacyTrust trust) throws Exception {
        KitKatTls factory = KitKatTls.create("10.0.2.2", trust);
        HttpsURLConnection c = (HttpsURLConnection)new URL("https://10.0.2.2:18443/ip").openConnection();
        c.setConnectTimeout(5000);
        c.setReadTimeout(5000);
        c.setSSLSocketFactory(factory);
        try {
            if (c.getResponseCode() != 200) throw new AssertionError("Unexpected HTTPS response");
            String cipher = c.getCipherSuite();
            if (!cipher.contains("GCM")) throw new AssertionError(cipher);
            return cipher;
        } finally {
            c.disconnect();
        }
    }

    private void checkSni(LegacyTrust trust) throws Exception {
        String host = "reader.example.org";
        KitKatTls factory = KitKatTls.create(host, trust);
        try (Socket plain = new Socket("10.0.2.2", 18443);
             SSLSocket tls = (SSLSocket)factory.createSocket(plain, host, 18443, true)) {
            tls.setSoTimeout(5000);
            tls.startHandshake();
            if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, tls.getSession())) {
                throw new AssertionError("Test certificate hostname failed");
            }
            tls.getOutputStream().write(("GET /sni HTTP/1.0\r\nHost: " + host + "\r\n\r\n").getBytes("US-ASCII"));
            String response = new BufferedReader(new InputStreamReader(tls.getInputStream(), "US-ASCII")).readLine();
            if (response == null || !response.contains(" 200 ")) throw new AssertionError("No SNI: " + response);
        }
    }

    private void checkListening(Api demo) throws Exception {
        org.json.JSONObject marker = demo.readingProgress(42).getJSONArray("items").getJSONObject(0)
                .getJSONObject("narration");
        if (marker.getDouble("seconds") != 17.25 || marker.getInt("sectionIndex") != 0
                || marker.getDouble("percentage") != 75 || !"part#sentence".equals(marker.getString("fragment"))
                || !"2024-12-31T23:59:59.000Z".equals(marker.getString("updatedAt")))
            throw new AssertionError("Listening marker changed");
    }

    private Fb2 checkProgress() throws Exception {
        Api demo = new Api("http://10.0.2.2:18097");
        demo.login("demo", "demo");
        java.io.File file = new java.io.File(getTargetContext().getCacheDir(), "probe.fb2");
        Fb2 book = demo.openFb2(42, file, android.util.Xml.newPullParser()).book;
        // A visible page from the Android reader can start at the title element.
        if (book.positions.resolve("epubcfi(/6/2!/4/2,/2,/8/1:173)", book.text) != book.chapters.get(0).offset
                || book.positions.resolve("epubcfi(/6/4!/4/2/4,,/1:5)", book.text) != book.text.indexOf("Глава 2, абзац 01")
                || book.positions.resolve("epubcfi(/6/4!/4/2,/4,/6/1:99999)", book.text) != -1)
            throw new AssertionError("Android page CFI failed");
        int offset = book.text.indexOf("Глава 4, абзац 01") + 5;
        if (offset < 5) throw new AssertionError("Missing test paragraph");
        checkListening(demo);
        ProgressSync plan = ProgressSync.prepare(demo, 42, book, offset, file);
        if (!plan.description().contains("прослушивания")) throw new AssertionError("Missing Listening notice");
        plan.confirm();
        checkListening(demo);
        String cfi = demo.progress(42).getString("cfi");
        if (!"epubcfi(/6/8!/4/2/4/1:5)".equals(cfi) || book.positions.resolve(cfi, book.text) != offset)
            throw new AssertionError("CFI read-back failed");
        try {
            ProgressSync.prepare(demo, 42, book, book.text.indexOf("Глава 3, абзац 01"), file);
            throw new AssertionError("Accepted a backwards move");
        } catch (java.io.IOException expected) {
            if (!expected.getMessage().contains("впереди")) throw expected;
        }
        checkAutomatic(demo,book,file,offset);
        checkListening(demo);
        checkSessions(demo);
        checkReadingShelf(demo);
        return book;
    }

    private void checkReadingShelf(Api demo) throws Exception {
        SharedPreferences prefs=getTargetContext().getSharedPreferences("probe-shelf",0);
        prefs.edit().putInt("one_42_bookId",7).putInt("one_42_offset",123).apply();
        ReadingShelf.Cards cards=ReadingShelf.parse(demo.continueReading());
        ReadingShelf.remember(prefs,"one",42,"Test",99.95);
        for (int i=0;i<2;i++) {
            java.util.List<ReadingShelf.Item> visible=ReadingShelf.update(prefs,"one",cards);
            if (visible.size()!=1 || visible.get(0).fileId!=43 ||
                    ReadingShelf.decode(prefs.getString("one_readingShelf","[]")).books.size()!=1)
                throw new AssertionError("Finished book returned to shelf");
        }
        if (ReadingShelf.update(prefs,"two",cards).size()!=2 || prefs.getInt("one_42_offset",0)!=123)
            throw new AssertionError("Shelf changed another profile or offset");
        ReadingShelf.remember(prefs,"one",42,"Test",80);
        if (ReadingShelf.update(prefs,"one",cards).get(0).percent!=80)
            throw new AssertionError("Missing restarted book");
        ReadingShelf.remember(prefs,"one",42,"Test",100);
        ReadingShelf.update(prefs,"one",ReadingShelf.parse(new org.json.JSONArray()));
        if (ReadingShelf.update(prefs,"one",cards).size()!=2)
            throw new AssertionError("Missing new server reading");
    }

    private void checkSessions(Api demo) throws Exception {
        String scope = "test-stats";
        SessionQueue offline = new SessionQueue(getTargetContext(), scope, null);
        double[] progress = {37.2};
        ReadingSession session = new ReadingSession(42, offline, () -> progress[0]);
        session.resume(0, System.currentTimeMillis() - 150000);
        progress[0] = 40;
        session.checkpoint(60000);
        progress[0] = 42.8;
        session.pause(90000);
        offline.flush();
        if (offline.count() != 1) throw new AssertionError("Offline checkpoint duplication");
        String before = demo.progress(42).getString("cfi");
        java.util.concurrent.atomic.AtomicIntegerArray sent = new java.util.concurrent.atomic.AtomicIntegerArray(2);
        SessionQueue online = new SessionQueue(getTargetContext(), scope, snapshot -> {
            demo.sendSession(snapshot);
            if (sent.get(0) == 0) {
                // Simulate closing the book after a POST but before its acknowledgement.
                offline.save(new ReadingSession.Snapshot(snapshot.id,42,snapshot.start,snapshot.end+30000,120,31.0,-6.2));
                sent.set(0, snapshot.endProgress==42.8 && snapshot.progressDelta==5.6 ? snapshot.seconds : -1);
            } else sent.set(1, snapshot.endProgress==31.0 && snapshot.progressDelta==-6.2 ? snapshot.seconds : -1);
        });
        online.flush();
        for (int i=0; i<100 && sent.get(0)==0; i++) android.os.SystemClock.sleep(50);
        online.flush();
        for (int i=0; i<100 && online.count()!=0; i++) android.os.SystemClock.sleep(50);
        if (sent.get(0) != 90 || sent.get(1) != 120) throw new AssertionError("Lost newer snapshot");
        if (online.count()!=0 || !before.equals(demo.progress(42).getString("cfi")))
            throw new AssertionError("Session upload failed or changed position: " + online.status());
    }

    private void checkAutomatic(Api demo, Fb2 book, java.io.File file, int start) throws Exception {
        ProgressSync.Session session = new ProgressSync.Session(demo,42,book,file);
        java.util.concurrent.LinkedBlockingQueue<String> results = new java.util.concurrent.LinkedBlockingQueue<>();
        AutoSender auto = new AutoSender(session,start,(saved,error) ->
                results.add(error == null && saved ? "saved" : "failed " + error));
        int page = book.text.indexOf("Глава 5, абзац 01");
        runOnMainSync(() -> {
            for (int i=0; i<10; i++) auto.moved(page+i);
        });
        if (results.poll(4,java.util.concurrent.TimeUnit.SECONDS) != null)
            throw new AssertionError("Premature automatic save");
        String status = results.poll(10,java.util.concurrent.TimeUnit.SECONDS);
        if (!"saved".equals(status) ||
                book.positions.resolve(demo.progress(42).getString("cfi"),book.text) != page+9)
            throw new AssertionError("Expected last page only: " + status);
        runOnMainSync(() -> {
            auto.moved(page+12);
            auto.flush();
        });
        status = results.poll(4,java.util.concurrent.TimeUnit.SECONDS);
        if (!"saved".equals(status) ||
                book.positions.resolve(demo.progress(42).getString("cfi"),book.text) != page+12)
            throw new AssertionError("Exit save failed: " + status);
        runOnMainSync(auto::stop);
    }

    @Override public void onStart() {
        Bundle report = new Bundle();
        try {
            if (android.os.Build.VERSION.SDK_INT != 19) throw new AssertionError("Expected API 19");
            if (phase!=null) {
                AuthProbe.process(this,phase);
                report.putString("result","COLD_SESSION_OK "+phase);
                finish(-1,report);
                return;
            }
            KeyStore ca = KeyStore.getInstance(KeyStore.getDefaultType());
            ca.load(null, null);
            try (InputStream input = getContext().getAssets().open("probe-ca.pem")) {
                ca.setCertificateEntry("test", CertificateFactory.getInstance("X.509").generateCertificate(input));
            }
            LegacyTrust trust = new LegacyTrust(LegacyTrust.manager(null), LegacyTrust.manager(ca));
            String cipher = connect(trust);
            checkSni(trust);
            try {
                connect(LegacyTrust.create());
                throw new AssertionError("Production accepted a test CA");
            } catch (SSLException expected) {
                if (!LegacyTrust.describe(expected).startsWith("TLS-CERT")) throw expected;
            }
            Fb2 fixture = checkProgress();
            AuthProbe.check(getTargetContext());
            report.putString("pictures",new ReaderProbe(this).checkIllustrations(report));
            new ReaderProbe(this).checkNotes();
            new ReaderProbe(this).check(new java.io.File(getTargetContext().getCacheDir(), "probe.fb2"), fixture, report);
            report.putString("result", "KITKAT_TLS_OK KITKAT_CFI_OK LISTENING_OK SESSIONS_OK SESSION_PROGRESS_OK NAVIGATION_OK NOTES_OK IMAGES_OK TYPOGRAPHY_OK KITKAT_READER_OK LAYOUTS_24_OK PAGES_100_OK AUTO_5S_OK IME_RESIZE_OK LOGIN_UI_OK LAUNCHER_OK STYLE_OK JUSTIFY_OK SLIDER_OK SETTINGS_SLIDERS_OK TURN_MENU_OK HYPHENS_OK CHAPTER_BREAK_OK SCREEN_OK AUTO_DEFAULT_OK AUTH_RESTORE_OK OFFLINE_SYNC_OK SWIPE_OK READING_TIME_OK COMPACT_TIME_OK HOME_ACTIONS_OK RELATIVE_LIGHT_OK APP_THEME_OK STATS_OK HOME_OK SHELVES_OK " + cipher + " SNI verified, untrusted CA rejected");
            finish(-1, report);
        } catch (Throwable ex) {
            report.putString("failure", android.util.Log.getStackTraceString(ex));
            finish(0, report);
        }
    }
}
