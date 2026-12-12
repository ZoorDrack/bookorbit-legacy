package org.bookorbitlegacy;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** On API 19 enable TLS 1.2 on the platform socket, keeping system trust and hostname checks. */
final class KitKatTls extends SSLSocketFactory {
    private final SSLSocketFactory delegate;

    KitKatTls(SSLSocketFactory delegate) {
        this.delegate = delegate;
    }

    private Socket configure(Socket socket) throws IOException {
        if (socket instanceof SSLSocket) {
            SSLSocket tls = (SSLSocket) socket;
            for (String protocol : tls.getSupportedProtocols()) {
                if ("TLSv1.2".equals(protocol)) {
                    tls.setEnabledProtocols(new String[]{protocol});
                    return tls;
                }
            }
        }
        socket.close();
        throw new IOException("На устройстве недоступен TLS 1.2");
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
