package org.bookorbitlegacy;

import java.util.Arrays;
import java.util.HashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Converted Foliate elements (even steps) and text runs (odd steps). */
final class Fb2Positions {
    private static final Pattern POINT = Pattern.compile("/6/([0-9]{1,8})!/4(/.+?)(?::([0-9]{1,8}))?");
    private static final Pattern STEP = Pattern.compile("/([0-9]{1,8})(?:\\[((?:\\^.|[^\\[\\]^,;]){1,128})\\])?");
    private static final Pattern SPACES = Pattern.compile("[\\t\\r\\n ]{2,}");
    // Parent, step, start and exclusive end. Only text nodes have an end.
    private int[] nodes = new int[256];
    private int used;
    private final int[] parent = new int[129], count = new int[129];
    private enum Kind { SECTION, TITLE, INLINE, TABLE, ROW, LEAF, SKIP }
    private final Kind[] kind = new Kind[129];
    private final HashMap<Integer,String> ids = new HashMap<>();
    private boolean validBody = true, full;
    // Pairs of normalized boundary and cumulative number of omitted XML spaces.
    private int[] gaps = new int[32];
    private int gapCount;

    private int add(int owner,int step,int offset) {
        if (full || used == 262144) { full=true; return -1; }
        if (used == nodes.length) nodes = Arrays.copyOf(nodes, used * 2);
        int node = used;
        nodes[used++] = owner;
        nodes[used++] = step;
        nodes[used++] = offset;
        nodes[used++] = -1;
        return node;
    }

    void startTag(int d, String tag, int offset, boolean prefixed, String id) {
        parent[d] = -1;
        count[d] = 0;
        kind[d] = Kind.SKIP;
        int step = count[d-1] += 2;
        if (d == 3) {
            validBody &= !prefixed && ("section".equals(tag) || "title".equals(tag)
                    || "image".equals(tag) || "epigraph".equals(tag));
            if (!validBody) return;
        } else {
            if (parent[d-1] < 0) return;
            if (prefixed || !allowed(kind[d-1], tag)) {
                parent[d-1] = -1;
                return;
            }
        }
        switch (tag) {
            case "image":
                id = null; // Foliate creates a new img without copying the FB2 id.
                kind[d] = Kind.LEAF;
                break;
            case "empty-line": kind[d] = Kind.LEAF; break;
            case "title": kind[d] = Kind.TITLE; break;
            case "section": case "epigraph": case "cite": kind[d] = Kind.SECTION; break;
            case "table": kind[d] = Kind.TABLE; break;
            case "tr": kind[d] = Kind.ROW; break;
            case "annotation": case "poem": return;
            default: kind[d] = Kind.INLINE;
        }
        int node = parent[d] = add(d == 3 ? -1 : parent[d-1],step,offset);
        if (node>=0 && id != null && id.length() <= 128 && ids.size() < 4096) ids.put(node, id);
    }

    private static boolean allowed(Kind parent, String tag) {
        switch (parent) {
            case TITLE: return "p".equals(tag) || "empty-line".equals(tag);
            case TABLE: return "tr".equals(tag);
            case ROW: return "td".equals(tag) || "th".equals(tag);
            case INLINE:
                switch (tag) {
                    case "strong": case "emphasis": case "style": case "a": case "strikethrough":
                    case "sub": case "sup": case "code": case "image": return true;
                    default: return false;
                }
            case SECTION: return knownChild(tag);
            default: return false;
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

    void text(int depth, int at, String raw, String value) {
        int owner=parent[depth];
        if (full || owner<0 || kind[depth]!=Kind.INLINE || value.isEmpty()) return;
        int step=count[depth]+1;
        // Entity references, comments and CDATA do not start a new CFI chunk.
        int node=used-4;
        if (node<0 || nodes[node]!=owner || nodes[node+1]!=step || nodes[node+3]!=at)
            node=add(owner,step,at);
        if (node<0) return;
        if (raw.length()!=value.length()) {
            Matcher m=SPACES.matcher(raw);
            int removed=0;
            while (m.find()) {
                if (gapCount==65536) { full=true; return; }
                if (gapCount==gaps.length) gaps=Arrays.copyOf(gaps,gapCount*2);
                int extra=m.end()-m.start()-1;
                gaps[gapCount]=at+m.start()-removed+1;
                gaps[gapCount+1]=(gapCount==0 ? 0 : gaps[gapCount-1])+extra;
                gapCount+=2;
                removed+=extra;
            }
        }
        nodes[node+3]=at+value.length();
    }

    private int original(int at) {
        int lo=0, hi=gapCount/2;
        while (lo<hi) {
            int mid=(lo+hi)>>>1;
            if (gaps[mid*2]<=at) lo=mid+1; else hi=mid;
        }
        return at+(lo==0 ? 0 : gaps[lo*2-1]);
    }

    String encode(int at, String text) {
        if (at < 0 || at >= text.length() || isLowSurrogate(text.charAt(at))) return null;
        int chosen=-1;
        for (int i=0;i<used && nodes[i+2]<=at;i+=4)
            if (nodes[i+3]>=at) chosen=i;
        if (chosen<0) return null;
        StringBuilder path=new StringBuilder();
        int root=chosen;
        while (nodes[root]>=0) {
            path.insert(0,"/"+nodes[root+1]);
            root=nodes[root];
        }
        int offset=original(at)-original(nodes[chosen+2]);
        String cfi="epubcfi(/6/"+nodes[root+1]+"!/4/2"+path+":"+offset+")";
        return resolve(cfi,text)==at ? cfi : null;
    }

    int resolve(String cfi, String text) {
        if (cfi==null || cfi.length()>2000 || !cfi.startsWith("epubcfi(") || !cfi.endsWith(")")) return -1;
        String body=cfi.substring(8,cfi.length()-1);
        int first=-1,last=-1;
        for (int i=0;i<body.length();i++) {
            if (body.charAt(i)=='^') i++;
            else if (body.charAt(i)==',') {
                if (first<0) first=i;
                else if (last<0) last=i;
                else return -1;
            }
        }
        if (first<0) {
            Point single=point(body,text);
            return single==null ? -1 : single.offset;
        }
        // Foliate may put the entire starting element in the common path (,,/1:...).
        if (last<0 || (last!=first+1 && !body.startsWith("/",first+1))
                || !body.startsWith("/",last+1)) return -1;
        String base=body.substring(0,first);
        if (!base.contains("!/4")) return -1;
        Point start=point(base+body.substring(first+1,last),text);
        Point end=point(base+body.substring(last+1),text);
        if (start==null || end==null || end.node<start.node || end.offset<start.offset) return -1;
        return start.offset;
    }

    // A paragraph and its first text node share an offset but have distinct DOM order.
    private static final class Point {
        final int node, offset;
        Point(int node,int offset) { this.node=node; this.offset=offset; }
    }

    private Point point(String body,String text) {
        Matcher point=POINT.matcher(body);
        if (!point.matches()) return null;
        int spine=Integer.parseInt(point.group(1));
        String path=point.group(2);
        Matcher step=STEP.matcher(path);
        int node=-1, cursor=0;
        while (cursor<path.length()) {
            if (!step.region(cursor,path.length()).lookingAt()) return null;
            int index=Integer.parseInt(step.group(1));
            if (cursor==0 && index!=2) return null;
            int target=cursor==0 ? spine : index;
            int i=node<0 ? 0 : node+4;
            while (i<used && (nodes[i]!=node || nodes[i+1]!=target)) i+=4;
            if (i==used) return null;
            String id=step.group(2);
            if (id!=null && !id.replaceAll("\\^([\\^\\[\\](),;=])","$1").equals(ids.get(i))) return null;
            node=i;
            cursor=step.end();
        }
        if (node<0) return null;
        int lo=nodes[node+2],hi=nodes[node+3];
        String offset=point.group(3);
        // An element starts at child zero. Text steps always need an explicit UTF-16 offset.
        if (hi<0) {
            if (offset!=null || (nodes[node+1]&1)!=0) return null;
        } else {
            if (offset==null) return null;
            int target=original(lo)+Integer.parseInt(offset);
            while (lo<hi) {
                int mid=(lo+hi)>>>1;
                if (original(mid)<target) lo=mid+1; else hi=mid;
            }
            if (original(lo)!=target) return null;
        }
        if (lo>text.length() || (lo<text.length() && isLowSurrogate(text.charAt(lo)))) return null;
        return new Point(node,lo);
    }

    static boolean isLowSurrogate(char c) {
        return c >= '\udc00' && c <= '\udfff';
    }

    // Display only numeric path steps. Assertions can contain IDs or quotations from a book.
    static String diagnostic(String cfi) {
        if (cfi==null || cfi.isEmpty()) return "нет CFI";
        if (cfi.length()>2000) return "превышена длина CFI";
        String invalid="неизвестный формат";
        if (!cfi.startsWith("epubcfi(") || !cfi.endsWith(")")) return invalid;
        StringBuilder safe=new StringBuilder("epubcfi(");
        boolean inside=false;
        for (int i=8;i<cfi.length()-1;i++) {
            char c=cfi.charAt(i);
            if (inside) {
                if (c=='^') i++;
                else if (c==']') inside=false;
                else if (c=='[') return invalid;
            } else if (c=='[') {
                inside=true;
                safe.append("[…]");
            } else if ("0123456789/!:,".indexOf(c)>=0) safe.append(c);
            else return invalid;
        }
        return inside ? invalid : safe.append(')').toString();
    }
}
