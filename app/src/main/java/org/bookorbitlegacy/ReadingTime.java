package org.bookorbitlegacy;

import java.util.List;

/** Foliate's default rate, applied to extracted text instead of generated HTML. */
final class ReadingTime {
    private static final int RATE=1600, STEP=256;
    private final String text;
    private final int[] prefix;
    private final int total;

    ReadingTime(String text) {
        this.text=text;
        prefix=new int[text.length()/STEP+1];
        int bytes=0;
        for (int i=0;i<text.length();i++) {
            bytes+=width(i);
            if ((i+1)%STEP==0) prefix[(i+1)/STEP]=bytes;
        }
        total=bytes;
    }

    private static boolean high(char c) { return c>='\ud800' && c<='\udbff'; }

    // Count each valid surrogate pair once, even across a checkpoint.
    private int width(int i) {
        char c=text.charAt(i);
        if (c<128) return 1;
        if (c<2048) return 2;
        if (high(c) && i+1<text.length()
                && Fb2Positions.isLowSurrogate(text.charAt(i+1))) return 4;
        if (Fb2Positions.isLowSurrogate(c) && i>0 && high(text.charAt(i-1))) return 0;
        return 3;
    }

    private int before(int at) {
        if (at<=0) return 0;
        if (at>=text.length()) return total;
        int block=at/STEP, bytes=prefix[block];
        for (int i=block*STEP;i<at;i++) bytes+=width(i);
        return bytes;
    }

    int remaining(int at) { return total-before(at); }

    String book(int at) { return format(remaining(at)); }

    String chapter(List<Fb2.Chapter> chapters,int at) {
        int i=ReadingPlace.chapter(chapters,at);
        if (i<0) return "";
        int end=i+1<chapters.size() ? chapters.get(i+1).offset : text.length();
        return format(before(end)-before(at));
    }

    static String format(int bytes) {
        if (bytes<=0) return "0 мин";
        if (bytes<RATE) return "< 1 мин";
        int minutes=(bytes+RATE/2)/RATE;
        if (minutes<60) return "≈ "+minutes+" мин";
        return "≈ "+minutes/60+" ч"+(minutes%60==0 ? "" : " "+minutes%60+" мин");
    }
}
