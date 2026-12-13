package org.bookorbitlegacy;

import java.util.List;

/** Positions refer to the original extracted text, never to the overlay or pixel coordinates. */
final class ReadingPlace {
    static int chapter(List<Fb2.Chapter> chapters, int at) {
        int lo = 0, hi = chapters.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (chapters.get(mid).offset <= at) lo = mid + 1;
            else hi = mid;
        }
        return lo - 1;
    }

    static int chapterProgress(List<Fb2.Chapter> chapters, int at, int length) {
        int chapter = chapter(chapters, at);
        int start = chapter < 0 ? 0 : chapters.get(chapter).offset;
        int end = chapter + 1 < chapters.size() ? chapters.get(chapter+1).offset : length;
        if (end <= start) return 1000;
        return (int)(1000L * (at - start) / (end - start));
    }

    static boolean center(float x, float y, int width, int height) {
        return width > 0 && height > 0 && x >= .30f * width && x <= .70f * width
                && y >= .20f * height && y <= .80f * height;
    }
}
