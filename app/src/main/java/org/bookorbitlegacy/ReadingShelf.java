package org.bookorbitlegacy;

import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** BookOrbit's continue-reading scroller, plus progress reached on this device. */
final class ReadingShelf {
    interface Open { void read(int bookId,int fileId,String label); }

    static final class Item {
        final int bookId,fileId;
        final String label;
        final double percent;
        final boolean local;
        Item(int id,int file,String label,double percent,boolean local) {
            this.bookId=id;
            this.fileId=file;
            this.label=label;
            this.percent=percent;
            this.local=local;
        }
    }

    static final class Cards {
        final LinkedHashMap<Integer,Item> active=new LinkedHashMap<>();
        final Set<Integer> finished=new HashSet<>();
    }

    private static final int LIMIT=50;
    private static long generation;
    private final ShelfView view;
    private final SharedPreferences prefs;
    private final Api client;
    private final String scope;
    private final Open open;

    private ReadingShelf(ShelfView view,Api client,SharedPreferences prefs,String scope,Open open) {
        this.view=view;
        this.prefs=prefs;
        this.scope=scope;
        this.client=client;
        this.open=open;
    }

    static void attach(ShelfView view,Api client,SharedPreferences prefs,String scope,Open open) {
        ReadingShelf shelf=new ReadingShelf(view,client,prefs,scope,open);
        view.homeActions(shelf::refresh);
        shelf.refresh();
    }

    private void refresh() {
        long request=++generation;
        display(load(prefs,scope).books,true,false);
        Handler ui=new Handler(Looper.getMainLooper());
        new Thread(() -> {
            try {
                Cards result=parse(client.continueReading());
                ui.post(() -> {
                    if (request!=generation || !scope.equals(prefs.getString("scope",""))) return;
                    display(update(prefs,scope,result),false,false);
                });
            } catch (Exception unavailable) {
                ui.post(() -> {
                    if (request==generation) display(load(prefs,scope).books,false,true);
                });
            }
        },"reading-shelf").start();
    }

    private void display(List<Item> list,boolean loading,boolean offline) {
        List<ShelfView.Entry> books=new ArrayList<>();
        for (Item item:list) {
            String[] parts=item.label.split("\n",2);
            long value=tenths(item.percent);
            String percentage=(value/10)+","+(value%10);
            String caption=percentage+" %"+(item.local ? " · На устройстве" : offline ? " · Сохранено" : " · BookOrbit");
            books.add(new ShelfView.Entry(0,parts[0],parts.length>1 ? parts[1] : "",caption,
                    () -> open.read(item.bookId,item.fileId,item.label),value/10.0));
        }
        view.updateReading(books,loading,offline);
    }

    private static String clean(String s) {
        return s.replace('\n',' ').replace('\r',' ').trim();
    }

    // Use the precision of the home card only. Keep the original value for comparisons.
    private static long tenths(double percent) {
        return Math.round(percent*10);
    }

    private static boolean finished(double percent) {
        return tenths(percent)>=1000;
    }

    static Cards parse(JSONArray cards) {
        Cards result=new Cards();
        for (int i=0;i<cards.length() && result.active.size()<LIMIT;i++) {
            JSONObject card=cards.optJSONObject(i);
            if (card==null) continue;
            int id=card.optInt("id");
            double percent=card.optDouble("readingProgress",Double.NaN);
            JSONArray files=card.optJSONArray("files");
            if (files==null || id<=0) continue;
            // BookCard.readingProgress always belongs to the primary file.
            int file=0;
            for (int j=0;j<files.length();j++) {
                JSONObject f=files.optJSONObject(j);
                if (f!=null && "primary".equals(f.optString("role")) && "fb2".equalsIgnoreCase(f.optString("format"))) {
                    file=f.optInt("id");
                    break;
                }
            }
            if (file<=0 || result.finished.contains(file)) continue;
            JSONObject status=card.optJSONObject("readStatus");
            if ((status!=null && "read".equals(status.optString("status"))) || finished(percent)) {
                result.finished.add(file);
                result.active.remove(file);
                continue;
            }
            if (!(percent>0) || result.active.containsKey(file)) continue;
            String title=card.isNull("title") ? "" : clean(card.optString("title"));
            StringBuilder label=new StringBuilder(title.isEmpty() ? "Без названия" : title);
            JSONArray authors=card.optJSONArray("authors");
            boolean first=true;
            for (int j=0;authors!=null && j<authors.length() && label.length()<400;j++) {
                Object author=authors.opt(j);
                if (!(author instanceof String)) continue;
                String name=clean((String)author);
                if (name.isEmpty()) continue;
                label.append(first ? "\n" : ", ").append(name);
                first=false;
            }
            result.active.put(file,new Item(id,file,label.toString(),percent,false));
        }
        return result;
    }

    static List<Item> update(SharedPreferences prefs,String scope,Cards remote) {
        Cache result=merge(load(prefs,scope),remote);
        save(prefs,scope,result);
        return result.books;
    }

    // Only unsuperseded local readings survive a successful server refresh.
    static Cache merge(Cache cached,Cards remote) {
        LinkedHashMap<Integer,Item> byFile=new LinkedHashMap<>(remote.active);
        Cache result=new Cache();
        for (Item local:cached.books) {
            if (!local.local || remote.finished.contains(local.fileId)) continue;
            Item server=byFile.get(local.fileId);
            if (server==null) result.books.add(local);
            else if (server.percent<local.percent) {
                result.books.add(new Item(server.bookId,server.fileId,server.label,local.percent,true));
                byFile.remove(local.fileId);
            }
        }
        // Hide an older dashboard entry until it disappears or reading restarts locally.
        for (Item item:byFile.values()) {
            String file=String.valueOf(item.fileId);
            if (cached.pending.contains(file)) result.pending.add(file);
            else result.books.add(item);
        }
        return result;
    }

    static void remember(SharedPreferences prefs,String scope,int fileId,String label,double percent) {
        if (scope.isEmpty() || fileId<=0 || !(percent>=0 && percent<=100)) return;
        Cache cached=load(prefs,scope);
        List<Item> books=cached.books;
        int id=prefs.getInt(scope+"_"+fileId+"_bookId",0);
        for (int i=0;i<books.size();i++) {
            if (books.get(i).fileId!=fileId) continue;
            if (id<=0) id=books.get(i).bookId;
            books.remove(i);
            break;
        }
        if (finished(percent)) cached.pending.add(String.valueOf(fileId));
        else {
            cached.pending.remove(String.valueOf(fileId));
            if (percent>0 && (id>0 || prefs.contains(scope+"_"+fileId+"_name")))
                books.add(0,new Item(id,fileId,label,percent,true));
        }
        save(prefs,scope,cached);
    }

    static String encode(List<Item> books) throws JSONException {
        JSONArray values=new JSONArray();
        for (Item item:books) {
            if (values.length()==LIMIT) break;
            String name=item.label;
            if (name.length()>512) name=name.substring(0,Navigation.boundary(name,512));
            values.put(new JSONArray().put(item.bookId).put(item.fileId).put(name).put(item.percent).put(item.local));
        }
        return values.toString();
    }

    static final class Cache {
        final List<Item> books=new ArrayList<>();
        final Set<String> pending=new HashSet<>();
    }

    static Cache decode(String value) throws JSONException {
        JSONArray data=new JSONArray(value);
        Cache cached=new Cache();
        for (int i=0;i<data.length() && i<LIMIT;i++) {
            JSONArray row=data.getJSONArray(i);
            int id=row.getInt(0),file=row.getInt(1);
            double percent=row.getDouble(3);
            if (id<0 || file<=0 || !(percent>0 && percent<=100)) continue;
            boolean local=row.getBoolean(4);
            // Older versions kept local rows that rounded to 100.0 on screen.
            if (finished(percent)) {
                if (local) cached.pending.add(String.valueOf(file));
            } else cached.books.add(new Item(id,file,row.getString(2),percent,local));
        }
        return cached;
    }

    private static void save(SharedPreferences prefs,String scope,Cache cached) {
        try {
            prefs.edit().putString(scope+"_readingShelf",encode(cached.books))
                    .putStringSet(scope+"_finishedShelf",cached.pending).apply();
        } catch (JSONException invalid) {
            // A shelf preview must never block closing the reader.
        }
    }

    private static Cache load(SharedPreferences prefs,String scope) {
        Cache cached;
        try {
            cached=decode(prefs.getString(scope+"_readingShelf","[]"));
        } catch (JSONException invalid) {
            cached=new Cache();
        }
        cached.pending.addAll(prefs.getStringSet(scope+"_finishedShelf",Collections.emptySet()));
        return cached;
    }
}
