package org.bookorbitlegacy;

import java.util.Arrays;
import java.util.HashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Converted Foliate elements (even steps) and text runs (odd steps). */
final class Fb2Positions {
    private static final Pattern POINT = Pattern.compile("/6/([0-9]{1,8})!/4(/.+):([0-9]{1,8})");
    private static final Pattern STEP = Pattern.compile("/([0-9]{1,8})(?:\\[((?:\\^.|[^\\[\\]^,;]){1,128})\\])?");
    private static final Pattern SPACES = Pattern.compile("[\\t\\r\\n ]{2,}");
    // Parent, step, start and exclusive end. Only text nodes have an end.
    private int[] nodes = new int[256];
    private int used;
    private final int[] parent = new int[129], count = new int[129];
    private final boolean[] title = new boolean[129], inline = new boolean[129];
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
        title[d] = "title".equals(tag);
        inline[d] = false;
        int step = count[d-1] += 2;
        if (d == 3) {
            validBody &= !prefixed && ("section".equals(tag) || title[d]
                    || "image".equals(tag) || "epigraph".equals(tag));
            if (!validBody || "image".equals(tag)) return;
        } else {
            if (parent[d-1] < 0) return;
            boolean known = inline[d-1] ? style(tag) :
                    title[d-1] ? "p".equals(tag) || "empty-line".equals(tag) : knownChild(tag);
            if (prefixed || !known) {
                parent[d-1] = -1;
                return;
            }
        }
        if ("image".equals(tag) || "empty-line".equals(tag)) return;
        inline[d] = inline[d-1] || "p".equals(tag) || "subtitle".equals(tag) || "text-author".equals(tag);
        if (!inline[d] && !title[d] && !"section".equals(tag) && !"epigraph".equals(tag) && !"cite".equals(tag)) return;
        int node = parent[d] = add(d == 3 ? -1 : parent[d-1],step,offset);
        if (node>=0 && id != null && id.length() <= 128 && ids.size() < 4096) ids.put(node, id);
    }

    private static boolean style(String tag) {
        switch (tag) {
            case "strong": case "emphasis": case "style": case "a": case "strikethrough":
            case "sub": case "sup": case "code": case "image": return true;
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
        if (full || owner<0 || !inline[depth] || value.isEmpty()) return;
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
        if (first<0) return point(body,text);
        if (last<=first+1 || !body.startsWith("/",first+1) || !body.startsWith("/",last+1)) return -1;
        String base=body.substring(0,first);
        int start=point(base+body.substring(first+1,last),text);
        int end=point(base+body.substring(last+1),text);
        return start>=0 && end>=start ? start : -1;
    }

    private int point(String body,String text) {
        Matcher point=POINT.matcher(body);
        if (!point.matches()) return -1;
        int spine=Integer.parseInt(point.group(1));
        String path=point.group(2);
        Matcher step=STEP.matcher(path);
        int node=-1, cursor=0;
        while (cursor<path.length()) {
            if (!step.region(cursor,path.length()).lookingAt()) return -1;
            int index=Integer.parseInt(step.group(1));
            if (cursor==0 && index!=2) return -1;
            int target=cursor==0 ? spine : index;
            int i=node<0 ? 0 : node+4;
            while (i<used && (nodes[i]!=node || nodes[i+1]!=target)) i+=4;
            if (i==used) return -1;
            String id=step.group(2);
            if (id!=null && !id.replaceAll("\\^([\\^\\[\\](),;=])","$1").equals(ids.get(i))) return -1;
            node=i;
            cursor=step.end();
        }
        if (node<0 || nodes[node+3]<0) return -1;
        int lo=nodes[node+2],hi=nodes[node+3],target=original(lo)+Integer.parseInt(point.group(3));
        while (lo<hi) {
            int mid=(lo+hi)>>>1;
            if (original(mid)<target) lo=mid+1; else hi=mid;
        }
        if (original(lo)!=target || lo>text.length() || (lo<text.length() && isLowSurrogate(text.charAt(lo)))) return -1;
        return lo;
    }

    static boolean isLowSurrogate(char c) {
        return c >= '\udc00' && c <= '\udfff';
    }
}
