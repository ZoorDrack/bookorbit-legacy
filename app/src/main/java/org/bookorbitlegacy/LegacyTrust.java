package org.bookorbitlegacy;

import java.io.IOException;
import java.io.InputStream;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.*;
import java.util.Locale;
import javax.net.ssl.*;

/** Extra public roots for KitKat, local to this client. HTTPS still checks the hostname. */
final class LegacyTrust implements X509TrustManager {
    volatile String stage = "INIT";
    private final X509TrustManager system;
    private final X509TrustManager isrg;

    LegacyTrust(X509TrustManager system, X509TrustManager isrg) {
        this.system = system;
        this.isrg = isrg;
    }

    static LegacyTrust create() throws GeneralSecurityException, IOException {
        return new LegacyTrust(manager(null), manager(roots()));
    }

    static KeyStore roots() throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance(KeyStore.getDefaultType());
        store.load(null, null);
        CertificateFactory factory = CertificateFactory.getInstance("X.509");
        for (String file : new String[]{"isrgrootx1.pem", "isrg-root-x2.pem"}) {
            try (InputStream in = LegacyTrust.class.getResourceAsStream("/legacy-ca/" + file)) {
                if (in == null) throw new IOException("В APK отсутствует корневой сертификат ISRG");
                X509Certificate root = (X509Certificate)factory.generateCertificate(in);
                if (root.getBasicConstraints() < 0) throw new CertificateException("Ожидался сертификат УЦ");
                root.verify(root.getPublicKey());
                store.setCertificateEntry(file, root);
            }
        }
        return store;
    }

    static X509TrustManager manager(KeyStore store) throws GeneralSecurityException {
        TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init(store);
        for (TrustManager tm : factory.getTrustManagers()) {
            if (tm instanceof X509TrustManager) return (X509TrustManager)tm;
        }
        throw new GeneralSecurityException("Недоступна проверка сертификатов X.509");
    }

    @Override public void checkServerTrusted(X509Certificate[] chain, String authType)
            throws CertificateException {
        try {
            stage = "CERT";
            system.checkServerTrusted(chain, authType);
            stage = "SYSTEM";
        } catch (CertificateException systemFailure) {
            // Validate the full path again against the two ISRG roots. No trust-all path.
            if (chain == null || chain.length == 0) throw systemFailure;
            chain[0].checkValidity();
            try {
                isrg.checkServerTrusted(chain, authType);
                stage = "ISRG";
            } catch (CertificateException rejected) {
                throw systemFailure;
            }
        }
    }

    @Override public void checkClientTrusted(X509Certificate[] chain, String authType)
            throws CertificateException {
        system.checkClientTrusted(chain, authType);
    }

    @Override public X509Certificate[] getAcceptedIssuers() {
        X509Certificate[] a = system.getAcceptedIssuers();
        X509Certificate[] b = isrg.getAcceptedIssuers();
        X509Certificate[] all = new X509Certificate[a.length + b.length];
        System.arraycopy(a, 0, all, 0, a.length);
        System.arraycopy(b, 0, all, a.length, b.length);
        return all;
    }

    // Only show classified reasons. Exception messages may contain private server details.
    static String describe(Throwable error) {
        boolean cert = false, protocol = false, handshake = false;
        String signal = null;
        for (int i = 0; i < 12 && error != null; i++, error = error.getCause()) {
            String detail = String.valueOf(error.getMessage()).toLowerCase(Locale.US);
            if ("tls-provider".equals(detail)) return "TLS-PROVIDER · Не удалось загрузить Conscrypt.";
            if (detail.contains("unrecognized_name") || detail.contains("unrecognized name")) {
                return "TLS-SNI · Сервер не принял указанное имя хоста.";
            }
            if (detail.contains("alert handshake failure") || detail.contains("handshake_failure")
                    || detail.contains("alert number 40")) signal = "ALERT-40";
            if (detail.contains("wrong version number") || detail.contains("unknown protocol")) signal = "NOT-TLS";
            if (detail.contains("connection reset")) signal = "RESET";
            if (error instanceof java.io.EOFException || detail.contains("closed by peer")
                    || detail.contains("unexpected eof") || detail.contains("connection closed")) signal = "EOF";
            if (error instanceof CertificateExpiredException || error instanceof CertificateNotYetValidException
                    || detail.contains("not yet valid") || detail.contains("certificate expired")) {
                return "TLS-DATE · Проверь дату и время на планшете и срок действия сертификата.";
            }
            if (error instanceof SSLPeerUnverifiedException || detail.contains("hostname")
                    || detail.contains("subject alternative")) {
                return "TLS-NAME · Проверь имя сервера в адресе и в сертификате.";
            }
            cert |= error instanceof CertificateException || error instanceof CertPathValidatorException
                    || detail.contains("trust anchor") || detail.contains("certification path");
            protocol |= detail.contains("cipher") || detail.contains("protocol version")
                    || detail.contains("protocol_version") || detail.contains("no protocols");
            handshake |= error instanceof SSLHandshakeException;
        }
        if (cert) return "TLS-CERT · Не удалось проверить цепочку сертификатов. Проверь промежуточные сертификаты на сервере.";
        if (protocol) return "TLS-PROTOCOL · Проверь совместимость протоколов и шифров TLS с Android 4.4.";
        if ("ALERT-40".equals(signal)) return "TLS-ALERT-40 · Сервер отклонил параметры TLS.";
        if ("NOT-TLS".equals(signal)) return "TLS-PORT · Проверь порт HTTPS на сервере.";
        if (signal != null) return "TLS-" + signal + " · Соединение прервано во время обмена TLS.";
        if (handshake) return "TLS-HANDSHAKE · Защищённое соединение не установлено.";
        return "TLS-IO · Ошибка защищённого соединения.";
    }
}
