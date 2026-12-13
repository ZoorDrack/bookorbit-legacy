package org.bookorbitlegacy;

import android.graphics.*;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import java.util.*;
import java.util.concurrent.*;

/** Owned by one open book. Only visible spans ask for pixels, one decode at a time. */
final class PictureCache {
    interface Source { byte[] read(String id) throws Exception; }
    interface Ready { void show(Bitmap bitmap); }
    private static final ExecutorService WORKER=Executors.newSingleThreadExecutor();
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final Source file;
    private final Set<Fb2Pictures.Resource> pending=new HashSet<>(), failed=new HashSet<>();
    private final LruCache<Fb2Pictures.Resource,Bitmap> images=new LruCache<Fb2Pictures.Resource,Bitmap>(4*1024*1024) {
        @Override protected int sizeOf(Fb2Pictures.Resource key,Bitmap image) { return image.getByteCount(); }
    };
    private volatile int generation;
    private volatile boolean closed;
    private Runnable redraw;

    PictureCache(Source file) { this.file=file; }

    void viewport(Runnable redraw) {
        this.redraw=redraw;
        generation++;
        pending.clear();
    }

    void close() {
        closed=true;
        viewport(null);
        images.evictAll();
    }

    int bytes() { return images.size(); }

    boolean available(Fb2Pictures.Resource r) {
        return !failed.contains(r) && (r.bytes!=null || (file!=null && r.deferred));
    }

    Bitmap preview(Fb2Pictures.Resource r,int area) {
        Bitmap hit=images.get(r);
        if (hit!=null || closed || !available(r) || !pending.add(r)) return hit;
        int ticket=generation;
        WORKER.execute(() -> {
            if (ticket!=generation || closed) return;
            Bitmap bitmap=load(r,file,Math.min(320000,Math.max(4096,area)));
            ui.post(() -> {
                if (ticket!=generation || closed) return;
                pending.remove(r);
                if (bitmap==null) failed.add(r);
                else images.put(r,bitmap);
                if (redraw!=null) redraw.run();
            });
        });
        return null;
    }

    void full(Fb2Pictures.Resource r,Source remote,Ready ready) {
        WORKER.execute(() -> {
            if (closed) return;
            Bitmap image=load(r,remote==null ? file : remote,1300000);
            ui.post(() -> {
                if (!closed) ready.show(image==null ? images.get(r) : image);
            });
        });
    }

    private static Bitmap load(Fb2Pictures.Resource r,Source source,int limit) {
        try {
            byte[] data=r.bytes!=null ? r.bytes : source==null ? null : source.read(r.id);
            if (data==null) return null;
            BitmapFactory.Options options=new BitmapFactory.Options();
            options.inJustDecodeBounds=true;
            BitmapFactory.decodeByteArray(data,0,data.length,options);
            if (options.outWidth!=r.width || options.outHeight!=r.height || r.width<=0 || r.height<=0) return null;
            options.inJustDecodeBounds=false;
            options.inScaled=false;
            int n=1;
            while (((r.width+n-1)/n)*((long)(r.height+n-1)/n)>limit
                    || Math.max(r.width,r.height)/n>2048) n*=2;
            options.inSampleSize=n;
            return BitmapFactory.decodeByteArray(data,0,data.length,options);
        } catch (Exception | OutOfMemoryError unavailable) {
            return null;
        }
    }
}
