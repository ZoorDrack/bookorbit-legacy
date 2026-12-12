package org.bookorbitlegacy;

import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.cert.*;
import javax.net.ssl.*;
import okhttp3.tls.HeldCertificate;
import org.junit.Test;
import static org.junit.Assert.*;

public class TrustTest {
    private static String hash(KeyStore roots, String alias) throws Exception {
        byte[] der = roots.getCertificate(alias).getEncoded();
        StringBuilder text = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(der)) text.append(String.format("%02x", b & 255));
        return text.toString();
    }

    @Test public void exactOfficialRootsAndProductionFactory() throws Exception {
        KeyStore roots = LegacyTrust.roots();
        assertEquals(2, roots.size());
        assertEquals("96bcec06264976f37460779acf28c5a7cfe8a3c0aae11a8ffcee05c0bddf08c6", hash(roots, "isrgrootx1.pem"));
        assertEquals("69729b8e15a86efc177a57afb7171dfc64add28c2fca8cf1507e34453ccb1470", hash(roots, "isrg-root-x2.pem"));
        assertEquals("INIT", LegacyTrust.create().stage);
    }

    @Test public void bothTrustPathsRequireAValidChain() throws Exception {
        HeldCertificate ca = new HeldCertificate.Builder().certificateAuthority(1).rsa2048().build();
        HeldCertificate leaf = new HeldCertificate.Builder().commonName("books.example.org")
                .rsa2048().signedBy(ca).build();
        X509Certificate[] chain = {leaf.certificate(), ca.certificate()};
        KeyStore local = KeyStore.getInstance(KeyStore.getDefaultType());
        local.load(null, null);
        local.setCertificateEntry("test", ca.certificate());
        X509TrustManager test = LegacyTrust.manager(local);
        X509TrustManager system = LegacyTrust.manager(null);
        X509TrustManager isrg = LegacyTrust.manager(LegacyTrust.roots());
        new LegacyTrust(test, isrg).checkServerTrusted(chain, "RSA");
        new LegacyTrust(system, test).checkServerTrusted(chain, "RSA");
        LegacyTrust production = new LegacyTrust(system, isrg);
        assertThrows(CertificateException.class, () -> production.checkServerTrusted(chain, "RSA"));
    }

    @Test public void diagnosticsDoNotEchoSecrets() {
        assertTrue(LegacyTrust.describe(new SSLHandshakeException("sslv3 alert handshake failure"))
                .startsWith("TLS-ALERT-40"));
        assertTrue(LegacyTrust.describe(new SSLHandshakeException("unrecognized_name")).startsWith("TLS-SNI"));
        assertTrue(LegacyTrust.describe(new SSLHandshakeException("connection reset")).startsWith("TLS-RESET"));
        SSLHandshakeException outer = new SSLHandshakeException("private");
        outer.initCause(new CertificateExpiredException("private"));
        assertTrue(LegacyTrust.describe(outer).startsWith("TLS-DATE"));
        assertFalse(LegacyTrust.describe(outer).contains("private"));
        assertTrue(LegacyTrust.describe(new SSLHandshakeException("no shared cipher")).startsWith("TLS-PROTOCOL"));
        assertTrue(LegacyTrust.describe(new SSLPeerUnverifiedException("hostname")).startsWith("TLS-NAME"));
        assertTrue(LegacyTrust.describe(new SSLHandshakeException("Trust anchor")).startsWith("TLS-CERT"));
    }
}
