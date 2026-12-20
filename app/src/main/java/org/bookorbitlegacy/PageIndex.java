package org.bookorbitlegacy;

import java.util.Arrays;
import java.util.concurrent.CancellationException;

/** Page numbers for a forward traversal from the start, in visual UTF-16 coordinates.
 * Retain a sparse set of checkpoints and expand only the requested block. */
final class PageIndex {
    interface Measure { int end(int start); }

    private static final int MAX_CHECKPOINTS=2048;
    private final Measure measure;
    private final int length;
    private int[] starts=new int[64];
    private int count, stride=8;
    final int total;

    PageIndex(int length,Measure measure) {
        this.length=length;
        this.measure=measure;
        int pages=0;
        for (int at=0;at<length;at=next(at)) {
            if (pages%stride==0) {
                if (count==MAX_CHECKPOINTS) {
                    count/=2;
                    for (int i=1;i<count;i++) starts[i]=starts[2*i];
                    stride*=2;
                }
                if (count==starts.length) starts=Arrays.copyOf(starts,count*2);
                starts[count++]=at;
            }
            pages++;
        }
        total=pages;
    }

    private int next(int start) {
        if (Thread.currentThread().isInterrupted()) throw new CancellationException();
        int end=measure.end(start);
        if (end<=start || end>length) throw new IllegalStateException("Invalid page boundary");
        return end;
    }

    Block block(int at) {
        int i=Arrays.binarySearch(starts,0,count,at);
        if (i<0) i=-i-2;
        int first=i*stride;
        int[] offsets=new int[Math.min(stride,total-first)];
        offsets[0]=starts[i];
        for (int j=1;j<offsets.length;j++) offsets[j]=next(offsets[j-1]);
        return new Block(first,offsets,i+1<count ? starts[i+1] : length);
    }

    static final class Block {
        private final int first,end;
        private final int[] offsets;

        Block(int first,int[] offsets,int end) {
            this.first=first;
            this.offsets=offsets;
            this.end=end;
        }

        // Zero means that a different block is needed.
        int number(int at) {
            if (at<offsets[0] || at>=end) return 0;
            int i=Arrays.binarySearch(offsets,at);
            return first+(i<0 ? -i-1 : i+1);
        }
    }
}
