package org.bookorbitlegacy;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Arrays;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import javax.net.ssl.TrustManager;
import org.conscrypt.Conscrypt;

/** One TLS context per KitKat API session. No change to global security providers. */
final class KitKatTls extends SSLSocketFactory {
    private final SSLSocketFactory delegate;
    private final LegacyTrust trust;
    private final String origin;

    static KitKatTls create(String host, LegacyTrust trust) throws IOException {
        try {
            SSLContext context = SSLContext.getInstance("TLS", Conscrypt.newProvider());
            context.init(null, new TrustManager[]{trust}, null);
            return new KitKatTls(context.getSocketFactory(), host, trust);
        } catch (GeneralSecurityException | LinkageError | RuntimeException e) {
            throw new SSLException("TLS-PROVIDER", e);
        }
    }

    KitKatTls(SSLSocketFactory delegate, String origin, LegacyTrust trust) {
        this.delegate = delegate;
        this.origin = origin;
        this.trust = trust;
    }

    String stage() {
        return trust.stage;
    }

    private Socket configure(Socket socket) throws IOException {
        if (socket instanceof SSLSocket) {
            SSLSocket tls = (SSLSocket) socket;
            trust.stage = "HELLO";
            ArrayList<String> supported = new ArrayList<>(Arrays.asList(tls.getSupportedProtocols()));
            supported.retainAll(Arrays.asList("TLSv1.2", "TLSv1.3"));
            if (!supported.isEmpty()) {
                tls.setEnabledProtocols(supported.toArray(new String[0]));
                // KitKat wraps the provider socket. Its adapter takes the peer name from
                // createSocket and forwards Android's own SNI setup to the delegate.
                if (origin != null && Conscrypt.isConscrypt(tls)) Conscrypt.setHostname(tls, origin);
                return tls;
            }
        }
        socket.close();
        throw new SSLException("No protocols: TLS 1.2+");
    }

    @Override public String[] getDefaultCipherSuites() { return delegate.getDefaultCipherSuites(); }
    @Override public String[] getSupportedCipherSuites() { return delegate.getSupportedCipherSuites(); }

    @Override public Socket createSocket() throws IOException {
        return configure(delegate.createSocket());
    }

    @Override public Socket createSocket(Socket socket, String host, int port, boolean close) throws IOException {
        return configure(delegate.createSocket(socket, host, port, close));
    }

    @Override public Socket createSocket(String host, int port) throws IOException {
        return configure(delegate.createSocket(host, port));
    }

    @Override public Socket createSocket(InetAddress host, int port) throws IOException {
        return configure(delegate.createSocket(host, port));
    }

    @Override public Socket createSocket(String host, int port, InetAddress local, int localPort) throws IOException {
        return configure(delegate.createSocket(host, port, local, localPort));
    }

    @Override public Socket createSocket(InetAddress host, int port, InetAddress local, int localPort) throws IOException {
        return configure(delegate.createSocket(host, port, local, localPort));
    }
}
