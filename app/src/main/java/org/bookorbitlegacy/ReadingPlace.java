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

    static int pageGesture(float x, float dx, float dy, int width, int minimum, boolean tap, boolean mirror) {
        int direction = 0;
        if (tap) {
            if (x < width * .30f) direction = -1;
            if (x > width * .70f) direction = 1;
        } else if (Math.abs(dx) >= minimum && Math.abs(dx) > Math.abs(dy) * 1.5f) {
            direction = dx < 0 ? 1 : -1;
        }
        return mirror ? -direction : direction;
    }

    static boolean center(float x, float y, int width, int height) {
        return width > 0 && height > 0 && x >= .30f * width && x <= .70f * width
                && y >= .20f * height && y <= .80f * height;
    }
}
