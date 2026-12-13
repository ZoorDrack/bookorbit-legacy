package org.bookorbitlegacy;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.text.InputFilter;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.util.*;

/** One open book. Only user labels, offsets and the revision key are persistent. */
final class ReaderNavigation {
    interface Actions {
        AlertDialog.Builder dialog();
        void go(int at, int highlightLength);
        void find(String query, int from);
    }

    private final Actions actions;
    private final Fb2 book;
    private final SharedPreferences prefs;
    private final String key;
    private String query = "";
    private int match = -1;
    private int matchLength;

    ReaderNavigation(Fb2 book, SharedPreferences prefs, String key, Actions actions) {
        this.actions = actions;
        this.book = book;
        this.prefs = prefs;
        this.key = key + "_" + book.revision;
    }

    int previous() {
        int at = prefs.getInt(key + "_return", -1);
        return at >= 0 && Navigation.boundary(book.text, at) == at ? at : -1;
    }

    void saveHistory(SharedPreferences.Editor editor, int at) {
        if (at < 0) editor.remove(key + "_return");
        else editor.putInt(key + "_return", at);
    }

    void select(int at, int length) {
        match = length == 0 ? -1 : at;
        matchLength = length;
    }

    CharSequence highlight(CharSequence displayed, int start, boolean night) {
        if (match < 0) return displayed;
        int left = Math.max(0, book.pictures.visual(match,true) - start);
        int right = Math.min(displayed.length(), book.pictures.visual(match + matchLength) - start);
        if (right <= left) return displayed;
        SpannableString marked = new SpannableString(displayed);
        marked.setSpan(new BackgroundColorSpan(night ? 0xff685129 : 0xffffdf88),
                left, right, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return marked;
    }

    private String percent(int at) {
        return String.format(Locale.US, "%.2f%%", 100.0 * at / book.text.length());
    }

    private String heading(int at) {
        int i = ReadingPlace.chapter(book.chapters, at);
        return i < 0 ? "Начало книги" : book.chapters.get(i).title;
    }

    private abstract static class Rows extends BaseAdapter {
        private final int count;
        Rows(int count) { this.count = count; }
        @Override public int getCount() { return count; }
        @Override public long getItemId(int i) { return i; }
        @Override public abstract String getItem(int i);
        int level(int i) { return 0; }
        boolean current(int i) { return false; }
        @Override public View getView(int i, View reuse, ViewGroup parent) {
            TextView row = reuse instanceof TextView ? (TextView)reuse : new TextView(parent.getContext());
            int unit = Math.round(4 * parent.getResources().getDisplayMetrics().density);
            row.setMinHeight(unit * 12);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(unit * (4 + 3 * Math.min(level(i), 6)), unit * 2, unit * 4, unit * 2);
            row.setTextSize(16);
            row.setTypeface(Typeface.DEFAULT, current(i) ? Typeface.BOLD : Typeface.NORMAL);
            row.setBackgroundColor(current(i) ? 0x448eb5a5 : 0x00000000);
            row.setText(getItem(i));
            return row;
        }
    }

    void contents(int at) {
        int chapter = ReadingPlace.chapter(book.chapters, at);
        AlertDialog.Builder builder = actions.dialog().setTitle("Оглавление").setNegativeButton("Закрыть", null);
        if (book.chapters.isEmpty()) {
            builder.setMessage("В этой книге нет заголовков. Для перехода используй ползунок.").show();
            return;
        }
        Rows rows = new Rows(book.chapters.size()) {
            @Override int level(int i) { return book.chapters.get(i).level; }
            @Override boolean current(int i) { return i == chapter; }
            @Override public String getItem(int i) {
                Fb2.Chapter c = book.chapters.get(i);
                return (current(i) ? "▶  " : "") + c.title + "  ·  " + percent(c.offset);
            }
        };
        AlertDialog dialog = builder.setAdapter(rows, (d,i) -> actions.go(book.chapters.get(i).offset, 0)).show();
        if (chapter >= 0) dialog.getListView().setSelection(chapter);
    }

    private EditText field(Context context, String hint, String initial, int limit) {
        EditText input = new EditText(context);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(limit)});
        input.setHint(hint);
        input.setText(initial);
        input.setSelectAllOnFocus(true);
        return input;
    }

    private SortedMap<Integer,String> marks() {
        return Navigation.marks(prefs.getStringSet(key, Collections.<String>emptySet()), book.text);
    }

    void bookmarks(int at) {
        SortedMap<Integer,String> marks = marks();
        List<Integer> positions = new ArrayList<>(marks.keySet());
        AlertDialog.Builder builder = actions.dialog().setTitle("Закладки")
                .setPositiveButton(marks.containsKey(at) ? "Изменить здесь" : "Добавить здесь",
                        (d,w) -> edit(at, marks.get(at)))
                .setNegativeButton("Закрыть", null);
        if (positions.isEmpty()) {
            builder.setMessage("Сохрани текущее место на этом устройстве.").show();
            return;
        }
        Rows rows = new Rows(positions.size()) {
            @Override boolean current(int i) { return positions.get(i) == at; }
            @Override public String getItem(int i) {
                int pos = positions.get(i);
                String label = marks.get(pos);
                return percent(pos) + "  ·  " + (label.isEmpty() ? heading(pos) : label)
                        + "\n" + Navigation.context(book.text, pos, 0);
            }
        };
        builder.setAdapter(rows, (d,i) -> {
            int pos = positions.get(i);
            String label = marks.get(pos);
            actions.dialog().setTitle(label.isEmpty() ? heading(pos) : label)
                    .setMessage(heading(pos) + " · " + percent(pos) + "\n\n" + Navigation.context(book.text,pos,0))
                    .setPositiveButton("Перейти", (v,w) -> actions.go(pos, 0))
                    .setNeutralButton("Изменить", (v,w) -> edit(pos,label))
                    .setNegativeButton("Назад", (v,w) -> bookmarks(at)).show();
        }).show();
    }

    private void edit(int at, String label) {
        AlertDialog.Builder builder = actions.dialog().setTitle("Закладка · " + percent(at));
        EditText input = field(builder.getContext(), "Подпись (необязательно)", label == null ? "" : label,
                Navigation.LABEL_LIMIT);
        builder.setView(input).setNegativeButton("Отмена", null)
                .setPositiveButton("Сохранить", (d,w) -> store(at, input.getText().toString().trim()));
        if (label != null) {
            builder.setNeutralButton("Удалить", (d,w) -> actions.dialog().setTitle("Удалить закладку?")
                    .setMessage(heading(at) + " · " + percent(at))
                    .setPositiveButton("Удалить", (v,b) -> store(at,null)).setNegativeButton("Отмена", null).show());
        }
        builder.show();
    }

    private void store(int at, String label) {
        SortedMap<Integer,String> marks = marks();
        if (label == null) marks.remove(at);
        else marks.put(at, label);
        prefs.edit().putStringSet(key, Navigation.encode(marks)).apply();
        Toast.makeText(actions.dialog().getContext(), label == null ? "Закладка удалена" : "Закладка сохранена",
                Toast.LENGTH_SHORT).show();
    }

    void search() {
        AlertDialog.Builder builder = actions.dialog().setTitle("Поиск по книге");
        EditText input = field(builder.getContext(), "Слово или фраза", query, Navigation.QUERY_LIMIT);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        AlertDialog dialog = builder.setView(input).setPositiveButton("Найти", null)
                .setNegativeButton("Отмена", null).show();
        Runnable run = () -> {
            String term = input.getText().toString().trim();
            if (term.isEmpty()) {
                input.setError("Введи текст для поиска");
                return;
            }
            query = term;
            dialog.dismiss();
            actions.find(term, 0);
        };
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> run.run());
        input.setOnEditorActionListener((v,id,event) -> {
            if (id != EditorInfo.IME_ACTION_SEARCH) return false;
            run.run();
            return true;
        });
        input.requestFocus();
    }

    void results(String term, List<Integer> hits) {
        int count = Math.min(Navigation.BATCH, hits.size());
        AlertDialog.Builder builder = actions.dialog().setTitle("«" + term + "»")
                .setNegativeButton("Закрыть", null).setNeutralButton("Запрос", (d,w) -> search());
        if (count == 0) {
            builder.setMessage("Совпадений нет").show();
            return;
        }
        Rows rows = new Rows(count) {
            @Override public String getItem(int i) {
                int at = hits.get(i);
                return percent(at) + "  ·  " + heading(at) + "\n" + Navigation.context(book.text, at, term.length());
            }
        };
        builder.setAdapter(rows, (d,i) -> {
            actions.go(hits.get(i), term.length());
        });
        if (hits.size() > count) builder.setPositiveButton("Ещё", (d,w) -> actions.find(term,hits.get(count)));
        builder.show();
    }
}
