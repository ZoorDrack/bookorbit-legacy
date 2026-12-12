package org.bookorbitlegacy;

import android.app.Instrumentation;
import android.os.Bundle;
import java.io.InputStream;
import java.net.URL;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLException;

/** CI only. No test authority or endpoint is included in the application APK. */
public final class KitKatProbe extends Instrumentation {
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        start();
    }

    private String connect(LegacyTrust trust) throws Exception {
        KitKatTls factory = KitKatTls.create("reader.example.org", trust);
        HttpsURLConnection c = (HttpsURLConnection)new URL("https://10.0.2.2:18443/").openConnection();
        c.setConnectTimeout(5000);
        c.setReadTimeout(5000);
        c.setSSLSocketFactory(factory);
        try {
            if (c.getResponseCode() != 200) throw new AssertionError("Server did not receive SNI");
            String cipher = c.getCipherSuite();
            if (!cipher.contains("GCM")) throw new AssertionError(cipher);
            return cipher;
        } finally {
            c.disconnect();
        }
    }

    @Override public void onStart() {
        Bundle report = new Bundle();
        try {
            if (android.os.Build.VERSION.SDK_INT != 19) throw new AssertionError("Expected API 19");
            KeyStore ca = KeyStore.getInstance(KeyStore.getDefaultType());
            ca.load(null, null);
            try (InputStream input = getContext().getAssets().open("probe-ca.pem")) {
                ca.setCertificateEntry("test", CertificateFactory.getInstance("X.509").generateCertificate(input));
            }
            String cipher = connect(new LegacyTrust(LegacyTrust.manager(null), LegacyTrust.manager(ca)));
            try {
                connect(LegacyTrust.create());
                throw new AssertionError("Production accepted a test CA");
            } catch (SSLException expected) {
                if (!LegacyTrust.describe(expected).startsWith("TLS-CERT")) throw expected;
            }
            report.putString("result", "KITKAT_TLS_OK " + cipher + " SNI verified, untrusted CA rejected");
            finish(-1, report);
        } catch (Throwable ex) {
            report.putString("failure", android.util.Log.getStackTraceString(ex));
            finish(0, report);
        }
    }
}
