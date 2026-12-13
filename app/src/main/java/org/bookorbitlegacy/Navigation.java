package org.bookorbitlegacy;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

/** All anchors address the UTF-16 text used by PageFlow and CFI resolution. */
final class Navigation {
    static final int BATCH = 40, LABEL_LIMIT = 80, QUERY_LIMIT = 128;

    // Fingerprint the exact text that offsets address, including paragraph breaks.
    // Called on the parsing thread, even when /serve stops at the end of the first body.
    static String revision(String text) {
        MessageDigest hash;
        try {
            hash = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException(missing);
        }
        byte[] buffer = new byte[8192];
        int n = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            buffer[n++] = (byte)(c >>> 8);
            buffer[n++] = (byte)c;
            if (n == buffer.length) {
                hash.update(buffer);
                n = 0;
            }
        }
        hash.update(buffer, 0, n);
        StringBuilder id = new StringBuilder(64);
        for (byte b : hash.digest()) {
            id.append(Character.forDigit((b & 255) >>> 4, 16));
            id.append(Character.forDigit(b & 15, 16));
        }
        return id.toString();
    }

    static int boundary(String text, int at) {
        at = Math.max(0, Math.min(text.length(), at));
        return at > 0 && at < text.length() && Fb2Positions.isLowSurrogate(text.charAt(at)) ? at-1 : at;
    }

    static String context(String text, int at, int length) {
        int start = boundary(text, at - 24);
        int end = boundary(text, at + length + 52);
        return (start > 0 ? "…" : "") + text.substring(start, end).replace('\n',' ').trim()
                + (end < text.length() ? "…" : "");
    }

    // Only the user-supplied label and offset are stored. Never persist excerpts.
    static SortedMap<Integer,String> marks(Set<String> saved, String text) {
        SortedMap<Integer,String> result = new TreeMap<>();
        for (String item : saved) {
            int split = item.indexOf(':');
            if (split <= 0 || item.length() - split - 1 > LABEL_LIMIT) continue;
            try {
                int at = Integer.parseInt(item.substring(0, split));
                if (boundary(text, at) == at) result.put(at, item.substring(split+1));
            } catch (NumberFormatException ignored) {
                // A damaged entry must not make other bookmarks inaccessible.
            }
        }
        return result;
    }

    static Set<String> encode(Map<Integer,String> marks) {
        Set<String> saved = new HashSet<>();
        for (Map.Entry<Integer,String> item : marks.entrySet())
            saved.add(item.getKey() + ":" + item.getValue());
        return saved;
    }

    // Knuth-Morris-Pratt keeps scans linear even for repeated text. One extra
    // result gives the next batch an exact starting point, including overlaps.
    static List<Integer> find(String text, String query, int from) {
        List<Integer> hits = new ArrayList<>();
        if (query.isEmpty() || query.length() > QUERY_LIMIT) return hits;
        char[] pattern = query.toCharArray();
        int[] prefix = new int[pattern.length];
        for (int i = 0; i < pattern.length; i++) pattern[i] = Character.toLowerCase(pattern[i]);
        for (int i = 1, n = 0; i < pattern.length; i++) {
            while (n > 0 && pattern[n] != pattern[i]) n = prefix[n-1];
            if (pattern[n] == pattern[i]) n++;
            prefix[i] = n;
        }
        for (int i = boundary(text, from), n = 0; i < text.length(); i++) {
            char c = Character.toLowerCase(text.charAt(i));
            while (n > 0 && pattern[n] != c) n = prefix[n-1];
            if (pattern[n] == c) n++;
            if (n == pattern.length) {
                int at = i + 1 - n;
                if (boundary(text, at) == at && boundary(text, i+1) == i+1) hits.add(at);
                if (hits.size() > BATCH) break;
                n = prefix[n-1];
            }
        }
        return hits;
    }
}
