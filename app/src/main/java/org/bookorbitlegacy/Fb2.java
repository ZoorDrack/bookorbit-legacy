package org.bookorbitlegacy;

import android.util.Xml;
import org.xmlpull.v1.XmlPullParser;
import java.io.*;
import java.util.*;
import java.util.regex.Pattern;

/** Plain text and offsets from the first FB2 body. */
final class Fb2 {
    private static final Pattern SPACE = Pattern.compile("[\\t\\r\\n ]+");
    private static final int LIMIT = 4 * 1024 * 1024;

    static final class Chapter {
        final String title;
        final int offset, level;
        Chapter(String title, int offset) {
            this(title, offset, 0);
        }
        Chapter(String title, int offset, int level) {
            this.level = level;
            this.title = title;
            this.offset = offset;
        }
    }

    final String text, revision;
    final List<Chapter> chapters;
    final Fb2Positions positions;
    final Fb2Notes notes;

    private Fb2(String text, List<Chapter> chapters, Fb2Positions positions, Fb2Notes notes) {
        this.notes = notes;
        this.text = text;
        this.revision = Navigation.revision(text);
        this.chapters = chapters;
        this.positions = positions;
    }

    static Fb2 parse(File file) throws Exception {
        try (InputStream in = new BufferedInputStream(new FileInputStream(file))) {
            return parse(in, Xml.newPullParser());
        }
    }

    static Fb2 parse(InputStream in, XmlPullParser p) throws Exception {
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true);
        if (p.getFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL)) {
            p.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false);
        }
        p.setInput(in, null);
        StringBuilder text = new StringBuilder();
        List<Chapter> chapters = new ArrayList<>();
        Fb2Positions positions = new Fb2Positions();
        Fb2Notes notes = new Fb2Notes();
        int body = -1, title = -1, titleOffset = 0, paragraph = -1;
        int sections = 0, level = 0;
        boolean hasText = false, complete = false;
        StringBuilder titleText = new StringBuilder();
        for (int event = p.getEventType(); event != XmlPullParser.END_DOCUMENT; event = p.nextToken()) {
            int depth = p.getDepth();
            if (depth > 128) throw new IOException("Слишком глубокая вложенность FB2");
            if (event == XmlPullParser.DOCDECL) throw new IOException("DTD в FB2 не поддерживается");
            if (event == XmlPullParser.START_TAG) {
                String tag = p.getName();
                if (depth == 1 && !"FictionBook".equals(tag)) throw new IOException("Это не обычный FB2");
                if (body < 0 && depth == 2 && "body".equals(tag)) {
                    body = depth;
                    continue;
                }
                if (body < 0) continue;
                if ("section".equals(tag)) sections++;
                if ("title".equals(tag) && title < 0) {
                    level = Math.max(0, sections - 1);
                    newline(text);
                    title = depth;
                    titleOffset = text.length();
                    titleText.setLength(0);
                }
                if (isParagraph(tag)) {
                    newline(text);
                    paragraph = depth;
                }
                if ("empty-line".equals(tag)) text.append('\n');
                if ("a".equals(tag)) notes.start(p, text.length());
                String prefix = p.getPrefix();
                positions.startTag(depth, tag, text.length(), prefix != null && !prefix.isEmpty(), p.getAttributeValue("", "id"));
            } else if (event == XmlPullParser.TEXT || event == XmlPullParser.CDSECT
                    || event == XmlPullParser.ENTITY_REF) {
                if (body >= 0 && (paragraph >= 0 || title >= 0)) {
                    String raw = p.getText();
                    if (raw == null) throw new IOException("Неизвестная XML-сущность в FB2");
                    if (raw.length() > LIMIT) throw tooLarge();
                    String value = SPACE.matcher(raw).replaceAll(" ");
                    if (event == XmlPullParser.CDSECT || !value.equals(raw)) positions.normalizedText();
                    if (value.length() > LIMIT - text.length()) throw tooLarge();
                    text.append(value);
                    if (!hasText && !value.trim().isEmpty()) hasText = true;
                    if (title >= 0 && titleText.length() < 200) {
                        titleText.append(value, 0, Math.min(value.length(), 200-titleText.length()));
                    }
                }
            } else if (event == XmlPullParser.END_TAG && body >= 0) {
                if ("section".equals(p.getName())) sections--;
                if ("a".equals(p.getName())) notes.end(depth, text.length());
                positions.endTag(depth, text.length());
                if (depth == paragraph) {
                    newline(text);
                    paragraph = -1;
                    if (title >= 0 && titleText.length() < 200) titleText.append(' ');
                }
                if (depth == title) {
                    String name = titleText.toString().trim();
                    if (!name.isEmpty() && chapters.size() < 3000) chapters.add(new Chapter(name, titleOffset, level));
                    title = -1;
                    newline(text);
                }
                if (depth == body) {
                    complete = true;
                    break;
                }
            }
            if (text.length() > LIMIT) throw tooLarge();
        }
        if (!complete || !hasText) throw new IOException("В FB2 не найден текст основной части");
        notes.readBodies(p);
        return new Fb2(text.toString(), chapters, positions, notes);
    }

    private static IOException tooLarge() {
        return new IOException("Слишком много текста для этого устройства");
    }

    static boolean isParagraph(String s) {
        return "p".equals(s) || "v".equals(s) || "subtitle".equals(s) || "text-author".equals(s)
                || "date".equals(s) || "td".equals(s) || "th".equals(s);
    }

    private static void newline(StringBuilder s) {
        if (s.length() > 0 && s.charAt(s.length()-1) != '\n') s.append('\n');
    }
}
