package org.bookorbitlegacy;

import java.io.*;
import java.util.*;
import org.xmlpull.v1.XmlPullParser;

/** Ranges in the original body. Only referenced sections in later bodies are collected. */
final class Fb2Notes {
    static final int MAX_LINKS = 8192, MAX_IDS = 2048, MAX_NOTE = 32768, TOTAL = 262144;
    private static final String XLINK = "http://www.w3.org/1999/xlink";

    static final class Target {
        final String id;
        boolean seen, ambiguous, named, deferred;
        String value;

        Target(String id) { this.id = id; }
        String text() { return ambiguous ? null : value; }
    }

    static final class Link {
        final int start, end;
        final Target target;
        final boolean explicit;

        Link(int start, int end, Target target, boolean explicit) {
            this.start = start;
            this.end = end;
            this.target = target;
            this.explicit = explicit;
        }

        boolean visible() { return explicit || (target.named && !target.ambiguous); }

        String label(String source) {
            int stop = Navigation.boundary(source, Math.min(end,start+32));
            String label = source.substring(start,stop).trim();
            if (label.startsWith("[") && label.endsWith("]") && label.length()>2)
                label = label.substring(1,label.length()-1);
            return label;
        }
    }

    final List<Link> links = new ArrayList<>();
    private final Map<String,Target> targets = new HashMap<>();
    private int anchorDepth = -1, anchorStart;
    private Target pending;
    private boolean explicit;

    void start(XmlPullParser p, int at) {
        if (anchorDepth != -1 || links.size() >= MAX_LINKS) return;
        String type = p.getAttributeValue("", "type");
        explicit = "note".equals(type);
        if (!explicit && type != null && !type.isEmpty()) return;
        String ref = p.getAttributeValue(XLINK,"href");
        if (ref == null) ref = p.getAttributeValue("", "href");
        if (ref == null || !ref.startsWith("#")) return;
        pending = null;
        if (ref.length() > 1 && ref.length() <= 129) {
            String id = ref.substring(1);
            pending = targets.get(id);
            if (pending == null && targets.size() < MAX_IDS) {
                pending = new Target(id);
                targets.put(id,pending);
            }
        }
        anchorStart = at;
        anchorDepth = p.getDepth();
    }

    void end(int depth, int at) {
        if (anchorDepth != depth) return;
        if (at > anchorStart && (pending != null || explicit))
            links.add(new Link(anchorStart, at, pending, explicit));
        anchorDepth = -1;
        pending = null;
    }

    int firstOverlapping(int at) {
        int lo = 0, hi = links.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (links.get(mid).end <= at) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    // Enter at </body> of the main text. In FB2 all bodies precede binary resources.
    void readBodies(XmlPullParser p) throws Exception {
        if (targets.isEmpty()) return;
        boolean body = false, named = false;
        int remaining = TOTAL;
        ArrayDeque<Section> sections = new ArrayDeque<>();
        for (int e = p.nextToken(); e != XmlPullParser.END_DOCUMENT; e = p.nextToken()) {
            int depth = p.getDepth();
            check(e,depth);
            if (e == XmlPullParser.START_TAG) {
                String name = p.getName();
                if (depth == 2 && "binary".equals(name)) break;
                if (depth == 2 && "body".equals(name)) {
                    body = true;
                    String kind = p.getAttributeValue("", "name");
                    named = "notes".equalsIgnoreCase(kind) || "comments".equalsIgnoreCase(kind);
                } else if (body && "section".equals(name)) {
                    Target target = targets.get(p.getAttributeValue("", "id"));
                    if (target != null) {
                        if (target.seen) {
                            target.ambiguous = true;
                            target.value = null;
                            target.deferred = false;
                            target = null;
                        } else {
                            target.seen = true;
                            target.named = named;
                        }
                    }
                    sections.push(new Section(target));
                } else if (!sections.isEmpty() && (Fb2.isParagraph(name) || "empty-line".equals(name))) {
                    sections.peek().newline();
                }
            } else if (e == XmlPullParser.END_TAG) {
                if (body && "section".equals(p.getName()) && !sections.isEmpty()) {
                    Section section = sections.pop();
                    Target t = section.target;
                    if (t != null && !t.ambiguous && section.buffer != null) {
                        String value = section.buffer.toString().trim();
                        if (!value.isEmpty() && value.length() <= remaining) {
                            t.value = value;
                            remaining -= value.length();
                        } else if (!value.isEmpty()) t.deferred = true;
                    }
                }
                if (depth == 2) body = false;
            } else if (!sections.isEmpty() && (e == XmlPullParser.TEXT || e == XmlPullParser.CDSECT
                    || e == XmlPullParser.ENTITY_REF)) {
                Section active = sections.peek();
                if (active.buffer != null) active.append(p.getText());
            }
        }
    }

    private static void check(int event, int depth) throws IOException {
        if (depth > 128 || event == XmlPullParser.DOCDECL)
            throw new IOException("Недопустимая структура FB2");
    }

    private static final class Section {
        final Target target;
        StringBuilder buffer;
        Section(Target target) {
            this.target = target;
            if (target != null) buffer = new StringBuilder();
        }
        void newline() {
            if (buffer == null || buffer.length() == 0) return;
            if (buffer.charAt(buffer.length()-1) == ' ') buffer.setLength(buffer.length()-1);
            if (buffer.length() > 0 && buffer.charAt(buffer.length()-1) != '\n') buffer.append('\n');
        }
        void append(String text) {
            if (text == null) { buffer = null; return; }
            for (int i=0; i<text.length(); i++) {
                char c = text.charAt(i);
                int n = buffer.length();
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                    if (n == 0 || buffer.charAt(n-1) == ' ' || buffer.charAt(n-1) == '\n') continue;
                    c = ' ';
                }
                if (n >= MAX_NOTE) { buffer = null; return; }
                buffer.append(c);
            }
        }
    }

    // A cached book can be scanned again for just one target if the total budget was exhausted.
    static String fromCache(File file, String id, XmlPullParser p) throws Exception {
        Fb2Notes single = new Fb2Notes();
        Target target = new Target(id);
        single.targets.put(id,target);
        try (InputStream in = new LimitedInput(new BufferedInputStream(new FileInputStream(file)), Api.BOOK_LIMIT)) {
            p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES,true);
            if (p.getFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL))
                p.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL,false);
            p.setInput(in,null);
            for (int e=p.getEventType(); e!=XmlPullParser.END_DOCUMENT; e=p.nextToken()) {
                check(e,p.getDepth());
                if (e == XmlPullParser.END_TAG && p.getDepth()==2 && "body".equals(p.getName())) {
                    single.readBodies(p);
                    break;
                }
            }
        }
        return target.text();
    }
}
