package org.bookorbitlegacy;

import java.util.ArrayList;

/** Ranges in the unchanged UTF-16 source, ordered by opening tag. */
final class Fb2Markup {
    static final int TITLE=1, SUBTITLE=2, BOLD=3, ITALIC=4, STRIKE=5, CODE=6, SUPER=7, SUB=8, UNDER=9;
    static final class Run {
        final int kind, start;
        int end;
        Run(int kind,int at) { this.kind=kind; start=end=at; }
    }

    final ArrayList<Run> runs=new ArrayList<>();
    private final Run[] open=new Run[129];
    private int[] maxEnds;

    void start(String tag,int depth,int at,boolean title) {
        if (runs.size()>=32768) return;
        int kind;
        switch(tag) {
            case "title": kind=TITLE; break;
            case "p":
                if (!title) return;
                // A multi-paragraph heading is centered and spaced per paragraph.
                if (depth>0 && open[depth-1]!=null && open[depth-1].kind==TITLE) open[depth-1]=null;
                kind=TITLE; break;
            case "subtitle": kind=SUBTITLE; break;
            case "strong": case "b": kind=BOLD; break;
            case "emphasis": case "i": case "em": kind=ITALIC; break;
            case "strikethrough": case "s": kind=STRIKE; break;
            case "code": kind=CODE; break;
            case "sup": kind=SUPER; break;
            case "sub": kind=SUB; break;
            case "u": kind=UNDER; break;
            default: return;
        }
        open[depth]=new Run(kind,at);
        runs.add(open[depth]);
    }

    void end(int depth,int at) {
        if (open[depth]!=null) open[depth].end=at;
        open[depth]=null;
    }

    void finish() {
        maxEnds=new int[runs.size()];
        for (int i=0;i<runs.size();i++) maxEnds[i]=Math.max(i==0 ? 0 : maxEnds[i-1],runs.get(i).end);
    }

    int first(int at) {
        int lo=0, hi=runs.size();
        while (lo<hi) {
            int m=(lo+hi)>>>1;
            if (maxEnds[m]<=at) lo=m+1;
            else hi=m;
        }
        return lo;
    }
}
