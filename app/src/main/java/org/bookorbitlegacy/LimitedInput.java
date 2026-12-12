package org.bookorbitlegacy;

import java.io.IOException;
import java.io.InputStream;

/** Limit the decoded stream even when the network response has no Content-Length. */
final class LimitedInput extends InputStream {
    private final InputStream source;
    private int remaining;

    LimitedInput(InputStream source, int limit) {
        this.source = source;
        this.remaining = limit;
    }

    @Override public int read() throws IOException {
        int value = source.read();
        if (value >= 0) {
            if (remaining == 0) throw new IOException("Превышен лимит размера FB2");
            remaining--;
        }
        return value;
    }

    @Override public int read(byte[] b, int off, int len) throws IOException {
        if (len == 0) return 0;
        if (remaining == 0) return read();
        int n = source.read(b, off, Math.min(len, remaining));
        if (n > 0) remaining -= n;
        return n;
    }

    @Override public void close() throws IOException { source.close(); }
}
