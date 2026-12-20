package org.bookorbitlegacy;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.*;
import android.widget.*;

/** Edits a private draft. Back and Cancel dismiss the preview without touching the Activity. */
final class ReaderSettings {
    private static final String SAMPLE = "Сквозь ветви падал утренний свет. За рекой начинался лес.\n"
            + "У самой воды стояла лодка. На берегу ещё хранились следы ночного дождя.";
    private final Dialog dialog;
    final LinearLayout root;
    private final Context context;
    private final TextView preview;
    private final FrameLayout footerPreview;
    private final LinearLayout controls;
    private final ScrollView scroller, sample;
    private final int accent, selected, normal, ink, rail;
    private ReaderStyle draft;
    private int tab;

    interface Apply { void accept(ReaderStyle style); }
    private interface Set { void value(int v); }

    ReaderSettings(Activity activity, SharedPreferences prefs, Apply onApply) {
        draft = ReaderStyle.read(prefs);
        boolean night = draft.theme == ReaderStyle.NIGHT;
        dialog = new Dialog(activity, night ? android.R.style.Theme_Holo_NoActionBar
                : android.R.style.Theme_Holo_Light_NoActionBar);
        context = dialog.getContext();
        ink = night ? 0xffe6e5df : 0xff213834;
        accent = night ? 0xffebc383 : 0xff205d51;
        rail = night ? 0xff696e6d : 0xffb7c8c3;
        normal = night ? 0xff303634 : 0xffe6eae5;
        selected = night ? 0xff366359 : 0xff205d51;
        root = column();
        root.setBackgroundColor(night ? 0xff181b1a : 0xfffaf9f5);
        LinearLayout tabs = row();
        choices(tabs, new String[]{"Текст","Экран","Листание"}, 0, choice -> {
            tab = choice;
            rebuild();
        });
        root.addView(tabs);
        preview = new TextView(context);
        sample = new ScrollView(context);
        sample.setFillViewport(true);
        sample.addView(preview,new ScrollView.LayoutParams(-1,-2));
        sample.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
            if (r-l!=or-ol) updateSample();
        });
        root.addView(sample, new LinearLayout.LayoutParams(-1, 0, 1));
        footerPreview=new FrameLayout(context);
        root.addView(footerPreview,new LinearLayout.LayoutParams(-1,-2));
        controls = column();
        controls.setPadding(dp(16),dp(4),dp(16),dp(12));
        scroller = new ScrollView(context);
        scroller.addView(controls);
        root.addView(scroller, new LinearLayout.LayoutParams(-1, 0, 2));
        LinearLayout footer = row();
        footer.addView(button("Сброс", () -> {
            draft = new ReaderStyle();
            rebuild();
        }), cell());
        footer.addView(button("Отмена", dialog::dismiss), cell());
        Button apply = button("Применить", () -> {
            dialog.dismiss();
            onApply.accept(draft);
        });
        mark(apply,true);
        footer.addView(apply, cell());
        root.addView(footer);
        dialog.setContentView(root);
        rebuild();
    }

    void show() { dialog.show(); }

    private int dp(int d) { return Math.round(context.getResources().getDisplayMetrics().density * d); }
    private LinearLayout.LayoutParams cell() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0,-2,1);
        p.setMargins(dp(1),0,dp(1),0);
        return p;
    }
    private LinearLayout column() {
        LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        return list;
    }
    private LinearLayout row() {
        LinearLayout line = new LinearLayout(context);
        line.setGravity(Gravity.CENTER_VERTICAL);
        return line;
    }

    private void mark(Button b, boolean active) {
        StateListDrawable colors = new StateListDrawable();
        colors.addState(new int[]{android.R.attr.state_pressed},new ColorDrawable(0xff53756a));
        colors.addState(new int[]{android.R.attr.state_focused},new ColorDrawable(0xff55786c));
        colors.addState(new int[]{},new ColorDrawable(active ? selected : normal));
        b.setBackground(colors);
        b.setTextColor(active ? 0xffffffff : ink);
        b.setSelected(active);
    }

    private Button button(String name, Runnable click) {
        Button b = new Button(context);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setText(name);
        b.setMinHeight(dp(48));
        b.setPadding(dp(3),dp(4),dp(3),dp(4));
        b.setOnClickListener(v -> click.run());
        mark(b,false);
        return b;
    }

    private void choices(LinearLayout group, String[] names, int active, Set change) {
        for (int i=0; i<names.length; i++) {
            final int choice = i;
            Button b = button(names[i], () -> {
                for (int j=0; j<group.getChildCount(); j++) mark((Button)group.getChildAt(j),j==choice);
                change.value(choice);
                update();
            });
            mark(b,i==active);
            group.addView(b,cell());
        }
    }

    private TextView label(String name) {
        TextView v = new TextView(context);
        v.setTextColor(accent);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setTextSize(14);
        v.setText(name);
        v.setPadding(0,dp(10),0,dp(5));
        controls.addView(v);
        return v;
    }

    private void option(String label, boolean checked, Set change) {
        CheckBox check = new CheckBox(context);
        check.setText(label);
        check.setMinHeight(dp(48));
        check.setChecked(checked);
        check.setTextColor(ink);
        check.setOnCheckedChangeListener((b,on) -> change.value(on ? 1 : 0));
        controls.addView(check);
    }

    private void slider(String name, String unit, int min, int max, int step, int value, Set change) {
        TextView caption = label(name + "   " + value + unit);
        SeekBar seek = new BookSeekBar(context,dp(16),accent,rail);
        seek.setContentDescription(name);
        seek.setMax((max-min)/step);
        seek.setProgress((value-min)/step);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
            @Override public void onProgressChanged(SeekBar bar, int position, boolean user) {
                if (!user) return;
                int v = min+position*step;
                change.value(v);
                caption.setText(name + "   " + v + unit);
                update();
            }
        });
        controls.addView(seek,new LinearLayout.LayoutParams(-1,dp(48)));
    }

    private void rebuild() {
        controls.removeAllViews();
        scroller.scrollTo(0,0);
        sample.setVisibility(tab == 2 ? View.GONE : View.VISIBLE);
        if (tab == 0) {
            label("Шрифт");
            LinearLayout fonts = row();
            choices(fonts,new String[]{"С засечками","Без засечек"},draft.sans ? 1 : 0,v -> draft.sans = v==1);
            controls.addView(fonts);
            label("Выравнивание");
            LinearLayout alignment = row();
            choices(alignment,new String[]{"По ширине","По левому краю"},draft.justify ? 0 : 1,v -> draft.justify = v==0);
            controls.addView(alignment);
            option("Переносы русских слов",draft.hyphenate,v -> { draft.hyphenate = v==1; updateSample(); });
            slider("Отступ первой строки"," dp",0,36,2,draft.indent,v -> draft.indent = v);
            slider("Размер шрифта"," sp",14,40,1,draft.font,v -> draft.font = v);
            slider("Межстрочный интервал"," %",100,180,5,draft.spacing,v -> draft.spacing = v);
            slider("Поля по бокам"," dp",4,40,2,draft.margin,v -> draft.margin = v);
            slider("Поля сверху и снизу"," dp",4,28,2,draft.vertical,v -> draft.vertical = v);
        } else if (tab == 1) {
            label("Тема");
            LinearLayout themes = row();
            choices(themes,new String[]{"Бумага","День","Ночь"},draft.theme,v -> draft.theme = v);
            controls.addView(themes);
            option("Яркость жестом вдоль левого края",draft.edge,v -> draft.edge = v==1);
            option("Системная яркость",draft.brightness < 0,v -> {
                draft.brightness = v==1 ? -1 : ReaderStyle.systemLight(context);
                rebuild();
            });
            if (draft.brightness >= 0)
                slider("Яркость книги"," %",5,100,1,draft.brightness,v -> draft.brightness = v);
            option("Не выключать экран при чтении",draft.keepAwake,v -> draft.keepAwake = v==1);
            label("Прогресс чтения");
            LinearLayout progress = row();
            choices(progress,new String[]{"Проценты","Страницы","Оба"},draft.progressMode,v -> draft.progressMode=v);
            controls.addView(progress);
            option("Строка прогресса",draft.status,v -> { draft.status=v==1; updateFooter(); });
            option("Текущее время",draft.showClock,v -> { draft.showClock=v==1; updateFooter(); });
            option("Заряд батареи",draft.showBattery,v -> { draft.showBattery=v==1; updateFooter(); });
            option("До конца книги в строке прогресса",draft.showFooterTime,v -> { draft.showFooterTime=v==1; updateFooter(); });
            option("Оставшееся время в меню чтения",draft.showMenuTime,v -> draft.showMenuTime=v==1);
        } else {
            label("Режим чтения");
            LinearLayout modes = row();
            choices(modes,new String[]{"Страницы","Прокрутка"},draft.paged ? 0 : 1,v -> {
                draft.paged = v==0;
                rebuild();
            });
            controls.addView(modes);
            if (draft.paged) {
                option("Анимация перелистывания",draft.animate,v -> draft.animate = v==1);
                option("Зеркальные касания и свайпы",draft.mirror,v -> draft.mirror = v==1);
                option("Листать клавишами громкости",draft.volume,v -> draft.volume = v==1);
            }
        }
        update();
    }

    private void update() {
        draft.applyText(preview);
        sample.setBackgroundColor(draft.paper());
        updateSample();
        updateFooter();
        ReaderStyle.light(dialog.getWindow(),draft.brightness);
    }

    private void updateFooter() {
        footerPreview.removeAllViews();
        if (tab!=1 || !draft.status) return;
        ReaderFooter footer=new ReaderFooter(context,draft);
        footer.row.setBackgroundColor(draft.paper());
        footer.chapter.setText("Первая глава");
        String example=draft.progressLabel("12.00%","12 из 100");
        footer.progress.setText(draft.showFooterTime ? example+" · 24 мин" : example);
        footerPreview.addView(footer.row,new FrameLayout.LayoutParams(-1,-2));
    }

    private void updateSample() {
        CharSequence value=ReaderStyle.format(SAMPLE,0,SAMPLE.length(),dp(draft.indent));
        int width=sample.getWidth()-preview.getPaddingLeft()-preview.getPaddingRight();
        if (width>0 && draft.hyphenate) value=new Hyphens(value,preview.getPaint(),width,
                preview.getLineSpacingMultiplier(),preview.getLineSpacingExtra(),true,true).layout.getText();
        preview.setText(draft.justify ? Prose.align(preview,value,sample.getWidth(),false) : value);
        sample.scrollTo(0,0);
    }
}
