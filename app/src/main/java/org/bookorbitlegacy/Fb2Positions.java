package org.bookorbitlegacy;

import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Only unambiguous point CFIs for plain direct paragraphs in the first FB2 body. */
final class Fb2Positions {
    private static final Pattern POINT = Pattern.compile(
            "epubcfi\\(/6/([0-9]{1,8})!/4/2/([0-9]{1,8})/1:([0-9]{1,8})\\)");
    // Four ints per entry. Stop indexing at 512 KiB, but continue reading.
    private int[] entries = new int[256];
    private int used;
    private int spine, child, start;
    private boolean section, candidate, validBody = true;

    void startTag(int depth, String tag, int offset, boolean prefixed) {
        if (depth == 3) {
            // Foliate creates one XHTML document per converted body child.
            validBody &= !prefixed && ("section".equals(tag) || "title".equals(tag)
                    || "image".equals(tag) || "epigraph".equals(tag));
            section = validBody && "section".equals(tag);
            spine += 2;
            child = 0;
        } else if (depth == 4) {
            // Unknown tags can be dropped during conversion, shifting later paths.
            section &= !prefixed && knownChild(tag);
            child += 2;
            candidate = section && "p".equals(tag);
            start = offset;
        } else if (depth > 4) {
            candidate = false;
        }
    }

    private static boolean knownChild(String tag) {
        switch (tag) {
            case "title": case "epigraph": case "image": case "annotation":
            case "section": case "p": case "poem": case "subtitle": case "cite":
            case "empty-line": case "table": case "text-author":
                return true;
            default:
                return false;
        }
    }

    void normalizedText() {
        candidate = false;
    }

    void endTag(int depth, int end) {
        if (depth != 4 || !candidate || end <= start || used == 131072) return;
        if (used == entries.length) entries = Arrays.copyOf(entries, used * 2);
        entries[used++] = spine;
        entries[used++] = child;
        entries[used++] = start;
        entries[used++] = end;
    }

    int resolve(String cfi, String text) {
        if (cfi == null || cfi.length() > 96) return -1;
        Matcher match = POINT.matcher(cfi);
        if (!match.matches()) return -1;
        int targetSpine = Integer.parseInt(match.group(1));
        int targetChild = Integer.parseInt(match.group(2));
        int within = Integer.parseInt(match.group(3));
        for (int i = 0; i < used; i += 4) {
            if (entries[i] != targetSpine || entries[i+1] != targetChild) continue;
            int at = entries[i+2] + within;
            if (at > entries[i+3] || at > text.length()) return -1;
            if (at < text.length() && isLowSurrogate(text.charAt(at))) return -1;
            return at;
        }
        return -1;
    }

    static boolean isLowSurrogate(char c) {
        return c >= '\udc00' && c <= '\udfff';
    }
}
