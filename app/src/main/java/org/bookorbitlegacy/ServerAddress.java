package org.bookorbitlegacy;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

/** Resolve the scheme before the UI decides whether to warn about cleartext. No DNS lookups. */
final class ServerAddress {
    private ServerAddress() {}

    static String normalize(String input) throws IOException {
        String value = input == null ? "" : input.trim();
        if (value.isEmpty()) throw new IOException("Введи адрес сервера BookOrbit");
        boolean explicit = value.contains("://");
        URI uri;
        try {
            uri = new URI(explicit ? value : "https://" + value).parseServerAuthority();
        } catch (URISyntaxException e) {
            throw invalid();
        }
        if (uri.getScheme() == null) throw invalid();
        String host = uri.getHost();
        String scheme = uri.getScheme().toLowerCase(Locale.US);
        int port = uri.getPort();
        if (host == null || host.isEmpty() || uri.getRawAuthority().endsWith(":")
                || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                || port == 0 || port > 65535 || !("http".equals(scheme) || "https".equals(scheme))) {
            throw invalid();
        }
        if (!explicit && port != 443 && port != 8443 && localHost(host)) scheme = "http";
        String path = uri.getRawPath();
        if (path == null) path = "";
        while (path.endsWith("/")) path = path.substring(0, path.length()-1);
        if (path.endsWith("/api/v1")) path = path.substring(0, path.length()-7);
        return scheme + "://" + uri.getRawAuthority() + path;
    }

    private static boolean localHost(String host) {
        if ("localhost".equalsIgnoreCase(host) || "[::1]".equals(host)) return true;
        String[] parts = host.split("\\.", -1);
        if (parts.length != 4) return false;
        int[] octets = new int[4];
        for (int i = 0; i < 4; i++) {
            if (!parts[i].matches("0|[1-9][0-9]{0,2}")) return false;
            octets[i] = Integer.parseInt(parts[i]);
            if (octets[i] > 255) return false;
        }
        int a = octets[0], b = octets[1];
        return a == 10 || a == 127 || (a == 172 && b >= 16 && b <= 31) || (a == 192 && b == 168);
    }

    private static IOException invalid() {
        return new IOException("Проверь адрес сервера. Примеры: books.example.org или 10.0.0.2:8096");
    }
}
