package org.bookorbitlegacy;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.util.Calendar;

/** Read-only statistics. Each screen keeps just its own profile snapshot in memory. */
final class StatsView extends LinearLayout {
    private static final int MATCH=-1, WRAP=-2;
    private static final int[] PERIODS={7,30,365};
    final AppColors colors;
    private final TextView refresh;
    private final ScrollView scroll;
    private final LinearLayout body;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private ReadingStats activity;
    private ReadingStats.Books books;
    private int generation;
    int days;
    boolean loaded;

    StatsView(Context context,int days,Runnable back) {
        super(context);
        this.days=days;
        colors=AppColors.of(context);
        setOrientation(VERTICAL);
        setBackgroundColor(colors.paper);
        LinearLayout bar=row();
        bar.setBackgroundColor(0xff103d42);
        ImageButton arrow=new ImageButton(context);
        arrow.setBackgroundColor(Color.TRANSPARENT);
        arrow.setContentDescription("Главное меню");
        arrow.setImageDrawable(new LoginSymbol(LoginSymbol.BACK,dp(22),Color.WHITE));
        arrow.setOnClickListener(v -> back.run());
        bar.addView(arrow,dp(48),dp(52));
        TextView title=text("Статистика",21,0xfffff8e9);
        title.setTypeface(Typeface.SERIF,Typeface.BOLD);
        bar.addView(title,flex());
        refresh=text("Обновить",14,0xffa4efda);
        refresh.setContentDescription("Обновить статистику");
        refresh.setGravity(Gravity.CENTER);
        refresh.setPadding(dp(12),0,dp(14),0);
        bar.addView(refresh,WRAP,dp(48));
        addView(bar,MATCH,WRAP);
        scroll=new ScrollView(context);
        body=new LinearLayout(context);
        body.setOrientation(VERTICAL);
        body.setPadding(dp(12),dp(12),dp(12),dp(16));
        scroll.addView(body,new ScrollView.LayoutParams(MATCH,WRAP));
        addView(scroll,new LayoutParams(MATCH,0,1));
    }

    void load(Api client) {
        int request=++generation;
        loaded=false;
        refresh.setEnabled(false);
        refresh.setAlpha(.5f);
        refresh.setOnClickListener(v -> load(client));
        if (body.getChildCount()==0) body.addView(text("Получаем статистику…",16,colors.muted));
        new Thread(() -> {
            ReadingStats daily=null;
            ReadingStats.Books totals=null;
            try { daily=new ReadingStats(client.dailyReading(),Calendar.getInstance()); }
            catch (Exception unavailable) { /* Summary can still be available. */ }
            try { totals=new ReadingStats.Books(client.bookTotals()); }
            catch (Exception unavailable) { /* Older servers may only provide daily data. */ }
            ReadingStats result=daily;
            ReadingStats.Books summary=totals;
            ui.post(() -> {
                if (generation!=request) return;
                activity=result;
                books=summary;
                refresh.setEnabled(true);
                refresh.setAlpha(1f);
                render();
                loaded=true;
            });
        },"BookOrbit-statistics").start();
    }

    @Override protected void onDetachedFromWindow() {
        generation++;
        super.onDetachedFromWindow();
    }

    private void render() {
        body.removeAllViews();
        ReadingStats.Period period=activity==null ? null : activity.period(days);
        if (period!=null) {
            LinearLayout options=row();
            for (int length:PERIODS) {
                TextView choice=text(length+" дней",15,colors.accent);
                choice.setGravity(Gravity.CENTER);
                choice.setMinHeight(dp(48));
                choice.setSelected(days==length);
                if (choice.isSelected()) {
                    choice.setBackground(box(colors.pressed,12));
                    choice.setTypeface(Typeface.DEFAULT_BOLD);
                }
                choice.setContentDescription(choice.getText());
                choice.setOnClickListener(v -> { days=length; render(); });
                options.addView(choice,flex());
            }
            body.addView(options,MATCH,WRAP);
            LinearLayout totals=card();
            totals.addView(text("Время чтения",14,colors.muted));
            TextView time=text(ReadingStats.duration(period.seconds),30,colors.accent);
            time.setTypeface(Typeface.SERIF,Typeface.BOLD);
            totals.addView(time);
            metrics(totals,"Дней чтения",period.active,"Сеансов",period.sessions);
            if (period.active==0) totals.addView(text("За этот период сеансов нет.",14,colors.muted));
        } else message("Данные о сеансах недоступны.");
        if (books!=null) {
            LinearLayout all=card();
            all.addView(heading("Книги за всё время"));
            metrics(all,"В процессе",books.reading,"Прочитано",books.finished);
        } else message("Сводка по книгам недоступна.");
        if (activity==null || books==null)
            message("Проверь подключение и поддержку статистики на сервере. Нажми «Обновить», чтобы повторить.");
        if (period!=null) {
            LinearLayout list=card();
            list.addView(heading(days==365 ? "По месяцам" : "По дням"));
            for (ReadingStats.Bucket bucket:period.rows) {
                LinearLayout line=row();
                TextView date=text(bucket.label,13,colors.muted);
                line.addView(date,dp(78),WRAP);
                FrameLayout track=new FrameLayout(getContext());
                track.setBackground(box(colors.track,4));
                if (bucket.seconds>0) {
                    ProgressBar bar=new ProgressBar(getContext(),null,android.R.attr.progressBarStyleHorizontal);
                    bar.setIndeterminate(false);
                    bar.setPadding(0,0,0,0);
                    bar.setMax(1000);
                    bar.setProgressDrawable(new android.graphics.drawable.ClipDrawable(
                            box(colors.accent,4),Gravity.LEFT,android.graphics.drawable.ClipDrawable.HORIZONTAL));
                    bar.setProgress(Math.max(1,(int)(bucket.seconds*1000/period.max)));
                    bar.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
                    track.addView(bar,MATCH,MATCH);
                }
                line.addView(track,new LayoutParams(0,dp(8),1));
                TextView amount=text(ReadingStats.duration(bucket.seconds),13,colors.ink);
                amount.setGravity(Gravity.END);
                amount.setMinWidth(dp(92));
                amount.setPadding(dp(6),0,0,0);
                line.addView(amount,WRAP,WRAP);
                line.setMinimumHeight(dp(36));
                list.addView(line,MATCH,WRAP);
            }
            message("Данные BookOrbit со всех устройств. Новые сеансы могут появляться с задержкой.");
        }
        scroll.scrollTo(0,0);
    }

    private void metrics(LinearLayout parent,String first,long a,String second,long b) {
        LinearLayout line=row();
        line.setPadding(0,dp(10),0,0);
        metric(line,first,a);
        metric(line,second,b);
        parent.addView(line,MATCH,WRAP);
    }

    private void metric(LinearLayout line,String label,long value) {
        LinearLayout group=new LinearLayout(getContext());
        group.setOrientation(VERTICAL);
        group.addView(text(label,14,colors.muted));
        TextView number=text(String.valueOf(value),20,colors.ink);
        number.setTypeface(Typeface.DEFAULT_BOLD);
        group.addView(number);
        line.addView(group,flex());
    }

    private TextView heading(String label) {
        TextView title=text(label,18,colors.ink);
        title.setTypeface(Typeface.SERIF,Typeface.BOLD);
        return title;
    }

    private void message(String value) {
        TextView hint=text(value,14,colors.muted);
        hint.setPadding(dp(6),dp(12),dp(6),0);
        body.addView(hint,MATCH,WRAP);
    }

    private LinearLayout card() {
        LinearLayout view=new LinearLayout(getContext());
        view.setOrientation(VERTICAL);
        GradientDrawable background=box(colors.card,16);
        background.setStroke(dp(1),colors.border);
        view.setBackground(background);
        view.setPadding(dp(16),dp(14),dp(16),dp(14));
        LayoutParams params=new LayoutParams(MATCH,WRAP);
        params.topMargin=dp(10);
        body.addView(view,params);
        return view;
    }

    private GradientDrawable box(int color,int radius) {
        GradientDrawable shape=new GradientDrawable();
        shape.setCornerRadius(dp(radius));
        shape.setColor(color);
        return shape;
    }

    private LinearLayout row() {
        LinearLayout row=new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private TextView text(String value,int sp,int color) {
        TextView label=new TextView(getContext());
        label.setText(value);
        label.setTextSize(sp);
        label.setTextColor(color);
        label.setIncludeFontPadding(false);
        return label;
    }

    private LayoutParams flex() { return new LayoutParams(0,WRAP,1); }
    private int dp(int value) { return Math.round(value*getResources().getDisplayMetrics().density); }
}
