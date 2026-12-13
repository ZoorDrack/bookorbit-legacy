package org.bookorbitlegacy;

import java.io.*;
import java.util.*;
import org.xmlpull.v1.XmlPullParser;

/** Compact insertion map. Text positions and CFI never include a picture or its line break. */
final class Fb2Pictures {
    static final int MAX_BYTES = 2*1024*1024, BUDGET = 4*1024*1024, MAX_ITEMS = 2048;
    static final class Resource {
        final String id;
        byte[] bytes;
        int width, height;
        boolean deferred, seen;
        Resource(String id) { this.id = id; }
        void reject() { bytes = null; width = height = 0; deferred = false; }
    }

    static final class Item {
        final int at, visual;
        final boolean inline;
        final Resource resource;
        final String alt;
        Item(int at, int visual, boolean inline, Resource resource, String alt) {
            this.at = at;
            this.visual = visual;
            this.inline = inline;
            this.resource = resource;
            this.alt = alt;
        }
        int size() { return inline ? 1 : 2; }
    }

    final List<Item> items = new ArrayList<>();
    final Map<String,Resource> byId = new LinkedHashMap<>();
    private int added;
    private Resource cover;

    void image(XmlPullParser p, int at, boolean inline, boolean isCover) {
        if (items.size() >= MAX_ITEMS || (isCover && cover != null)) return;
        String link = p.getAttributeValue("http://www.w3.org/1999/xlink","href");
        if (link == null) link = p.getAttributeValue("","href");
        String id = link != null && link.startsWith("#") && link.length()>1 && link.length()<=129
                ? link.substring(1) : null;
        Resource resource = byId.get(id);
        if (resource == null) {
            resource = new Resource(id);
            if (id != null) byId.put(id,resource);
        }
        if (isCover && id==null) return;
        if (isCover) cover = resource;
        else if (at == 0 && resource == cover) return;
        String alt = p.getAttributeValue("","alt");
        if (alt == null || alt.trim().isEmpty()) alt = isCover ? "Обложка" : "Иллюстрация";
        if (alt.length()>120) alt = alt.substring(0,Navigation.boundary(alt,120));
        Item item = new Item(at, at+added, inline, resource, alt);
        items.add(item);
        added += item.size();
    }

    int length(String source) { return source.length()+added; }

    int first(int pos) {
        int lo=0, hi=items.size();
        while (lo<hi) {
            int m=(lo+hi)>>>1;
            Item item=items.get(m);
            if (item.visual+item.size()<=pos) lo=m+1;
            else hi=m;
        }
        return lo;
    }

    int source(int visual) {
        int index=first(visual);
        if (index==items.size()) return visual-added;
        Item item=items.get(index);
        return item.at+Math.min(0,visual-item.visual);
    }

    int visual(int at) { return visual(at,false); }
    int visual(int at, boolean after) {
        int lo=0, hi=items.size();
        while (lo<hi) {
            int m=(lo+hi)>>>1;
            int pos=items.get(m).at;
            if (pos<at || (after && pos==at)) lo=m+1;
            else hi=m;
        }
        if (lo==0) return at;
        Item prev=items.get(lo-1);
        return at+prev.visual-prev.at+prev.size();
    }

    char character(String text,int pos) {
        int i=first(pos);
        if (i<items.size() && items.get(i).visual<=pos)
            return pos==items.get(i).visual ? '\ufffc' : '\n';
        return text.charAt(source(pos));
    }

    String slice(String text,int from,int end) {
        int i=first(from);
        if (i==items.size() || items.get(i).visual>=end) return text.substring(source(from),source(end));
        StringBuilder out=new StringBuilder(end-from);
        int cursor=from;
        for (; i<items.size(); i++) {
            Item item=items.get(i);
            if (item.visual>=end) break;
            if (cursor<item.visual) out.append(text,source(cursor),item.at);
            if (cursor<=item.visual) out.append('\ufffc');
            if (!item.inline && item.visual+1<end) out.append('\n');
            cursor=item.visual+item.size();
        }
        if (cursor<end) out.append(text,source(cursor),source(end));
        return out.toString();
    }

    void collect(XmlPullParser parser, BinaryChunks stream) throws Exception {
        if (byId.isEmpty()) return;
        int budget=BUDGET;
        for (int e=parser.getEventType(); e!=XmlPullParser.END_DOCUMENT; e=parser.nextToken()) {
            if (parser.getDepth()>128 || e==XmlPullParser.DOCDECL) throw new IOException("Недопустимая структура FB2");
            if (e!=XmlPullParser.START_TAG || parser.getDepth()!=2 || !"binary".equals(parser.getName())) continue;
            stream.enable();
            Resource r=byId.get(parser.getAttributeValue("","id"));
            if (r==null) continue;
            if (r.seen) { r.reject(); continue; }
            r.seen=true;
            String mime=parser.getAttributeValue("","content-type");
            if (!"image/png".equalsIgnoreCase(mime) && !"image/jpeg".equalsIgnoreCase(mime)
                    && !"image/jpg".equalsIgnoreCase(mime)) continue;
            Decoder decoder=new Decoder();
            for (int event=parser.nextToken(); event!=XmlPullParser.END_DOCUMENT; event=parser.nextToken()) {
                if (event==XmlPullParser.END_TAG && parser.getDepth()==2) break;
                if (event==XmlPullParser.TEXT || event==XmlPullParser.CDSECT) decoder.append(parser.getText());
                else if (event!=XmlPullParser.COMMENT && event!=XmlPullParser.IGNORABLE_WHITESPACE)
                    decoder.bad=true;
            }
            if (decoder.bad || decoder.bits>=6 || decoder.size()<12) continue;
            decoder.dimensions(r);
            if (r.width<=0 || r.height<=0 || r.width>16384 || r.height>16384
                    || (long)r.width*r.height>48_000_000L) { r.reject(); continue; }
            if (decoder.size()<=budget) {
                r.bytes=decoder.toByteArray();
                budget-=r.bytes.length;
            } else r.deferred=true;
        }
    }

    static byte[] readOne(InputStream input, XmlPullParser parser, String id) throws Exception {
        Fb2Pictures pics=new Fb2Pictures();
        Resource wanted=new Resource(id);
        pics.byId.put(id,wanted);
        BinaryChunks stream=new BinaryChunks(new LimitedInput(input,Api.BOOK_LIMIT));
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES,true);
        if (parser.getFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL)) parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL,false);
        parser.setInput(stream,null);
        pics.collect(parser,stream);
        return wanted.bytes;
    }

    // Decode one quartet at a time. Never allocate raw pixels on the parsing thread.
    private static final class Decoder extends ByteArrayOutputStream {
        boolean bad;
        int bits, value, padding;
        void append(String s) {
            if (bad) return;
            for (int i=0;i<s.length();i++) {
                char c=s.charAt(i);
                if (c==' ' || c=='\n' || c=='\r' || c=='\t') continue;
                if (c=='=' && ++padding<=2) continue;
                int digit=c>='A' && c<='Z' ? c-'A' : c>='a' && c<='z' ? c-'a'+26 :
                        c>='0' && c<='9' ? c-'0'+52 : c=='+' ? 62 : c=='/' ? 63 : -1;
                if (padding>0 || digit<0 || count>=MAX_BYTES) { bad=true; return; }
                value=(value<<6)|digit;
                bits+=6;
                if (bits>=8) {
                    bits-=8;
                    write(value>>>bits);
                }
            }
        }
        int word(int p) { return (buf[p]&255)*256+(buf[p+1]&255); }
        void dimensions(Resource r) {
            if (count>=24 && word(0)==0x8950 && word(2)==0x4e47 && word(4)==0x0d0a && word(6)==0x1a0a
                    && word(12)==0x4948 && word(14)==0x4452 && word(16)==0 && word(20)==0) {
                r.width=word(18);
                r.height=word(22);
            } else if (word(0)==0xffd8) {
                int p=2;
                while (p+8<count && (buf[p]&255)==255) {
                    int marker=buf[p+1]&255;
                    if (marker==255) { p++; continue; }
                    int len=word(p+2);
                    if (len<2 || p+2+len>count || marker==0xda) break;
                    if (marker>=0xc0 && marker<=0xc3 && len>=8) {
                        r.height=word(p+5);
                        r.width=word(p+7);
                        return;
                    }
                    p+=2+len;
                }
            }
        }
    }
}
