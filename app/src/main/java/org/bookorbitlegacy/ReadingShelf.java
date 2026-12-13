package org.bookorbitlegacy;

import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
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
        display(load(prefs,scope),true,false);
        Handler ui=new Handler(Looper.getMainLooper());
        new Thread(() -> {
            try {
                List<Item> result=parse(client.continueReading());
                ui.post(() -> {
                    if (request!=generation || !scope.equals(prefs.getString("scope",""))) return;
                    List<Item> books=merge(load(prefs,scope),result);
                    save(prefs,scope,books);
                    display(books,false,false);
                });
            } catch (Exception unavailable) {
                ui.post(() -> {
                    if (request==generation) display(load(prefs,scope),false,true);
                });
            }
        },"reading-shelf").start();
    }

    private void display(List<Item> list,boolean loading,boolean offline) {
        List<ShelfView.Entry> books=new ArrayList<>();
        for (Item item:list) {
            String[] parts=item.label.split("\n",2);
            String percentage=String.format(Locale.US,"%.1f",item.percent).replace('.',',');
            String caption=percentage+" %"+(item.local ? " · На устройстве" : offline ? " · Сохранено" : " · BookOrbit");
            books.add(new ShelfView.Entry(0,parts[0],parts.length>1 ? parts[1] : "",caption,
                    () -> open.read(item.bookId,item.fileId,item.label),item.percent));
        }
        view.updateReading(books,loading,offline);
    }

    private static String clean(String s) {
        return s.replace('\n',' ').replace('\r',' ').trim();
    }

    static List<Item> parse(JSONArray cards) {
        LinkedHashMap<Integer,Item> books=new LinkedHashMap<>();
        for (int i=0;i<cards.length() && books.size()<LIMIT;i++) {
            JSONObject card=cards.optJSONObject(i);
            if (card==null) continue;
            int id=card.optInt("id");
            double percent=card.optDouble("readingProgress",Double.NaN);
            JSONArray files=card.optJSONArray("files");
            if (files==null || id<=0 || !(percent>0 && percent<100)) continue;
            // BookCard.readingProgress always belongs to the primary file.
            int file=0;
            for (int j=0;j<files.length();j++) {
                JSONObject f=files.optJSONObject(j);
                if (f!=null && "primary".equals(f.optString("role")) && "fb2".equalsIgnoreCase(f.optString("format"))) {
                    file=f.optInt("id");
                    break;
                }
            }
            if (file<=0 || books.containsKey(file)) continue;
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
            books.put(file,new Item(id,file,label.toString(),percent,false));
        }
        return new ArrayList<>(books.values());
    }

    // Only unsuperseded local readings survive a successful server refresh.
    static List<Item> merge(List<Item> cached,List<Item> remote) {
        LinkedHashMap<Integer,Item> byFile=new LinkedHashMap<>();
        for (Item item:remote) byFile.put(item.fileId,item);
        List<Item> result=new ArrayList<>();
        for (Item local:cached) {
            if (!local.local) continue;
            Item server=byFile.get(local.fileId);
            if (server==null) result.add(local);
            else if (server.percent<local.percent) {
                result.add(new Item(server.bookId,server.fileId,server.label,local.percent,true));
                byFile.remove(local.fileId);
            }
        }
        result.addAll(byFile.values());
        return result;
    }

    static void remember(SharedPreferences prefs,String scope,int fileId,String label,double percent) {
        if (scope.isEmpty() || fileId<=0 || !(percent>=0 && percent<=100)) return;
        List<Item> books=load(prefs,scope);
        int id=prefs.getInt(scope+"_"+fileId+"_bookId",0);
        for (int i=0;i<books.size();i++) {
            if (books.get(i).fileId!=fileId) continue;
            if (id<=0) id=books.get(i).bookId;
            books.remove(i);
            break;
        }
        if (percent>0 && percent<100 && (id>0 || prefs.contains(scope+"_"+fileId+"_name")))
            books.add(0,new Item(id,fileId,label,percent,true));
        save(prefs,scope,books);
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

    static List<Item> decode(String value) throws JSONException {
        JSONArray data=new JSONArray(value);
        List<Item> items=new ArrayList<>();
        for (int i=0;i<data.length() && i<LIMIT;i++) {
            JSONArray row=data.getJSONArray(i);
            int id=row.getInt(0),file=row.getInt(1);
            double percent=row.getDouble(3);
            if (id>=0 && file>0 && percent>0 && percent<100)
                items.add(new Item(id,file,row.getString(2),percent,row.getBoolean(4)));
        }
        return items;
    }

    private static void save(SharedPreferences prefs,String scope,List<Item> books) {
        try {
            prefs.edit().putString(scope+"_readingShelf",encode(books)).apply();
        } catch (JSONException invalid) {
            // A shelf preview must never block closing the reader.
        }
    }

    private static List<Item> load(SharedPreferences prefs,String scope) {
        try {
            return decode(prefs.getString(scope+"_readingShelf","[]"));
        } catch (JSONException invalid) {
            return new ArrayList<>();
        }
    }
}
