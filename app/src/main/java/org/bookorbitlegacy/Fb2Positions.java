package org.bookorbitlegacy;

import java.util.Arrays;
import java.util.HashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Foliate FB2 point paths. One node per container or plain paragraph, no per-character map. */
final class Fb2Positions {
    private static final Pattern POINT = Pattern.compile("epubcfi\\(/6/([0-9]{1,8})!/4(/.+)/1:([0-9]{1,8})\\)");
    private static final Pattern STEP = Pattern.compile("/([0-9]{1,8})(?:\\[([\\w.:-]{1,64})\\])?");
    // Parent index, even child step (spine step for roots), start and end in UTF-16.
    private int[] nodes = new int[256];
    private int used;
    private final int[] parent = new int[129], count = new int[129];
    private final boolean[] title = new boolean[129];
    private final HashMap<Integer,String> ids = new HashMap<>();
    private boolean validBody = true;
    private int candidate = -1, candidateDepth;

    void startTag(int d, String tag, int offset, boolean prefixed, String id) {
        candidate = parent[d] = -1;
        count[d] = 0;
        title[d] = "title".equals(tag);
        int step = count[d-1] += 2;
        if (d == 3) {
            validBody &= !prefixed && ("section".equals(tag) || title[d]
                    || "image".equals(tag) || "epigraph".equals(tag));
            if (!validBody || "image".equals(tag)) return;
        } else {
            if (parent[d-1] < 0) return;
            boolean known = title[d-1] ? "p".equals(tag) || "empty-line".equals(tag) : knownChild(tag);
            if (prefixed || !known) {
                parent[d-1] = -1; // Dropped elements can shift subsequent siblings.
                return;
            }
        }
        boolean paragraph = "p".equals(tag);
        if (!paragraph && !title[d] && !"section".equals(tag) && !"epigraph".equals(tag)) return;
        if (used == 131072) return;
        if (used == nodes.length) nodes = Arrays.copyOf(nodes, used * 2);
        int node = used;
        nodes[used++] = d == 3 ? -1 : parent[d-1];
        nodes[used++] = step;
        nodes[used++] = offset;
        nodes[used++] = -1;
        if (id != null && id.length() <= 64 && ids.size() < 1024) ids.put(node, id);
        if (paragraph) {
            candidate = node;
            candidateDepth = d;
        } else parent[d] = node;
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
        candidate = -1;
    }

    void endTag(int depth, int end) {
        if (candidate < 0 || depth != candidateDepth) return;
        if (end > nodes[candidate+2]) nodes[candidate+3] = end;
        candidate = -1;
    }

    String encode(int at, String text) {
        if (at < 0 || at >= text.length() || isLowSurrogate(text.charAt(at))) return null;
        for (int i = 0; i < used; i += 4) {
            if (nodes[i+2] > at) break;
            if (nodes[i+3] < at) continue;
            StringBuilder path = new StringBuilder();
            int root = i;
            while (nodes[root] >= 0) {
                path.insert(0, "/" + nodes[root+1]);
                root = nodes[root];
            }
            String cfi = "epubcfi(/6/" + nodes[root+1] + "!/4/2" + path + "/1:" + (at-nodes[i+2]) + ")";
            return resolve(cfi, text) == at ? cfi : null;
        }
        return null;
    }

    int resolve(String cfi, String text) {
        if (cfi == null || cfi.length() > 2000) return -1;
        Matcher point = POINT.matcher(cfi);
        if (!point.matches()) return -1;
        int spine = Integer.parseInt(point.group(1));
        String path = point.group(2);
        Matcher step = STEP.matcher(path);
        int node = -1, cursor = 0;
        while (cursor < path.length()) {
            if (!step.find(cursor) || step.start() != cursor) return -1;
            int index = Integer.parseInt(step.group(1));
            if (cursor == 0 && index != 2) return -1;
            int target = cursor == 0 ? spine : index;
            int i = node < 0 ? 0 : node + 4;
            while (i < used && (nodes[i] != node || nodes[i+1] != target)) i += 4;
            if (i == used || (step.group(2) != null && !step.group(2).equals(ids.get(i)))) return -1;
            node = i;
            cursor = step.end();
        }
        if (node < 0) return -1;
        int at = nodes[node+2] + Integer.parseInt(point.group(3));
        if (at > nodes[node+3] || at > text.length()) return -1;
        if (at < text.length() && isLowSurrogate(text.charAt(at))) return -1;
        return at;
    }

    static boolean isLowSurrogate(char c) {
        return c >= '\udc00' && c <= '\udfff';
    }
}
