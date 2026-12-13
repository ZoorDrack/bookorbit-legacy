package org.bookorbitlegacy;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.List;

/** Shared, recyclable shelves for libraries, server results and on-device files. */
final class ShelfView extends LinearLayout {
    final AppColors colors;
    private static final int MATCH=LayoutParams.MATCH_PARENT, WRAP=LayoutParams.WRAP_CONTENT;
    final GridView grid;
    final TextView title;
    GridView reading;
    private TextView readingState, reload, footerStatus;
    private final FrameLayout header;
    private final LinearLayout toolbar;
    private final TextView count;
    private interface Factory { ShelfView build(); }
    private final Factory factory;
    private Pager pager;
    private interface Pager { void bind(ShelfView view); }
    private final java.util.ArrayList<Entry> ongoing = new java.util.ArrayList<>();

    private final List<Entry> rows;

    static final class Entry {
        final String name, byline, detail;
        final int symbol;
        final Runnable action;
        final double progress;
        Entry(int symbol,String name,String byline,String detail,Runnable action) {
            this(symbol,name,byline,detail,action,-1);
        }
        Entry(int symbol,String name,String byline,String detail,Runnable action,double progress) {
            this.progress=progress;
            this.symbol=symbol;
            this.name=name;
            this.byline=byline;
            this.detail=detail;
            this.action=action;
        }
    }

    ShelfView(Context context,String name,String summary,String backLabel,Runnable back,
              String link,int linkIcon,Runnable shortcut,List<Entry> items,String empty) {
        super(context);
        colors=AppColors.of(context);
        factory=() -> new ShelfView(context,name,summary,backLabel,back,link,linkIcon,shortcut,items,empty);
        rows=items;
        setOrientation(VERTICAL);
        setBackgroundColor(colors.paper);
        final LinearLayout heading=new LinearLayout(context);
        header=new FrameLayout(context) {
            @Override protected void onMeasure(int ws,int hs) {
                // Background art fills the heading, never the entire window.
                heading.measure(ws,MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
                super.onMeasure(ws,MeasureSpec.makeMeasureSpec(heading.getMeasuredHeight(),MeasureSpec.EXACTLY));
            }
        };
        header.addView(new LoginLandscape(context,true),new FrameLayout.LayoutParams(MATCH,MATCH));
        View shade=new View(context);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xd2062c38,0x77062c38,0x09062c38}));
        header.addView(shade,new FrameLayout.LayoutParams(MATCH,MATCH));
        heading.setOrientation(VERTICAL);
        toolbar=new LinearLayout(context);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(dp(6),dp(5),dp(14),0);
        if (back!=null) {
            ImageButton arrow=new ImageButton(context);
            arrow.setContentDescription(backLabel);
            arrow.setBackground(surface(0x00000000,0x4affffff,24,0));
            arrow.setImageDrawable(new LoginSymbol(LoginSymbol.BACK,dp(22),Color.WHITE));
            arrow.setOnClickListener(v -> back.run());
            toolbar.addView(arrow,dp(48),dp(48));
        } else {
            ImageView logo=new ImageView(context);
            logo.setImageResource(context.getApplicationInfo().icon);
            logo.setPadding(dp(7),dp(7),dp(7),dp(7));
            toolbar.addView(logo,dp(48),dp(48));
        }
        TextView brand=text("BookOrbit",17,0xfffff8e9,true);
        brand.setMaxLines(1);
        toolbar.addView(brand,new LayoutParams(0,WRAP,1));
        if (shortcut!=null) {
            TextView quick=control(link,linkIcon,Color.WHITE,shortcut);
            quick.setBackground(new InsetDrawable(surface(0x7706232b,0xaa06232b,18,0x45ffffff),
                    0,dp(6),0,dp(6)));
            quick.setPadding(dp(12),dp(8),dp(12),dp(8));
            toolbar.addView(quick,WRAP,WRAP);
        }
        heading.addView(toolbar,MATCH,WRAP);
        title=text(name,26,0xfffffcf4,true);
        title.setMaxLines(2);
        title.setPadding(dp(20),dp(6),dp(16),0);
        heading.addView(title,MATCH,WRAP);
        count=text(summary,14,0xffffe2a8,false);
        count.setMaxLines(2);
        count.setPadding(dp(21),dp(4),dp(16),dp(20));
        heading.addView(count,MATCH,WRAP);
        header.addView(heading,new FrameLayout.LayoutParams(MATCH,WRAP));
        addView(header,MATCH,WRAP);

        grid=makeGrid(items);
        if (items.isEmpty()) {
            ScrollView scroll=new ScrollView(context);
            scroll.setFillViewport(true);
            LinearLayout blank=new LinearLayout(context);
            blank.setGravity(Gravity.CENTER);
            blank.setOrientation(VERTICAL);
            blank.setPadding(dp(24),dp(22),dp(24),dp(22));
            ImageView book=new ImageView(context);
            book.setImageDrawable(new LoginSymbol(LoginSymbol.BOOK,dp(40),colors.accent));
            blank.addView(book,dp(44),dp(44));
            TextView message=text(empty,16,colors.muted,false);
            message.setPadding(0,dp(14),0,0);
            message.setGravity(Gravity.CENTER);
            blank.addView(message);
            scroll.addView(blank);
            addView(scroll,new LayoutParams(MATCH,0,1));
        } else addView(grid,new LayoutParams(MATCH,0,1));
    }

    ShelfView recolor() {
        if (colors==AppColors.of(getContext())) return this;
        ShelfView replacement=factory.build();
        if (pager!=null) pager.bind(replacement);
        replacement.grid.setSelection(grid.getFirstVisiblePosition());
        return replacement;
    }

    void homeTools(Runnable stats,Runnable theme) {
        toolbar.addView(tool(LoginSymbol.STATS,"Статистика чтения",stats),dp(48),dp(48));
        toolbar.addView(tool(LoginSymbol.THEME,"Тема приложения",theme),dp(48),dp(48));
    }

    private ImageButton tool(int symbol,String description,Runnable run) {
        ImageButton button=new ImageButton(getContext());
        button.setContentDescription(description);
        button.setBackground(surface(0,0x55ffffff,24,0));
        button.setImageDrawable(new LoginSymbol(symbol,dp(23),Color.WHITE));
        button.setOnClickListener(v -> run.run());
        return button;
    }

    private GridView makeGrid(List<Entry> rows) {
        GridView grid=new GridView(getContext());
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(dp(310));
        grid.setHorizontalSpacing(dp(12));
        grid.setVerticalSpacing(dp(10));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setPadding(dp(14),dp(14),dp(14),dp(16));
        grid.setClipToPadding(false);
        grid.setScrollBarStyle(SCROLLBARS_OUTSIDE_OVERLAY);
        grid.setSelector(new ColorDrawable(Color.TRANSPARENT));
        grid.setCacheColorHint(Color.TRANSPARENT);
        grid.setAdapter(new Cards(rows));
        grid.setOnItemClickListener((parent,view,index,id) -> rows.get(index).action.run());
        return grid;
    }

    // A compound drawable is anchored at the top on KitKat, independently of the caption.
    private final class HomeAction extends LinearLayout {
        final ImageView icon;
        final TextView label;
        final float normal;

        HomeAction(int height) {
            super(ShelfView.this.getContext());
            setLayoutParams(new AbsListView.LayoutParams(MATCH,height));
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER);
            setBackground(surface(colors.card,colors.pressed,12,colors.border));
            setPadding(dp(4),0,dp(4),0);
            icon=new ImageView(getContext());
            addView(icon,dp(22),dp(22));
            label=text("",13,colors.accent,false);
            normal=label.getTextSize();
            label.setMaxLines(1);
            label.setGravity(Gravity.CENTER);
            LayoutParams lp=new LayoutParams(MATCH,WRAP);
            lp.topMargin=dp(5);
            addView(label,lp);
        }

        void bind(Entry e) {
            setContentDescription(e.name);
            icon.setImageDrawable(new LoginSymbol(e.symbol,dp(22),colors.accent));
            label.setText(e.symbol==LoginSymbol.DOWNLOAD ? "Скачанные" :
                    e.symbol==LoginSymbol.LOGOUT ? "Выйти" : e.name);
        }

        @Override protected void onMeasure(int ws,int hs) {
            int room=MeasureSpec.getSize(ws)-getPaddingLeft()-getPaddingRight();
            Paint paint=new Paint(label.getPaint());
            paint.setTextSize(normal);
            String title=label.getText().toString();
            while (room>0 && paint.measureText(title)>room-1 && paint.getTextSize()>normal*.65f)
                paint.setTextSize(paint.getTextSize()-0.5f);
            label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,paint.getTextSize());
            super.onMeasure(ws,hs);
        }
    }

    // Keep all three destinations reachable above the independently scrollable reading shelf.
    void homeActions(Runnable refresh) {
        grid.setNumColumns(rows.size());
        grid.setHorizontalSpacing(dp(7));
        grid.setPadding(dp(12),dp(10),dp(12),dp(4));
        int height=dp(48)+text("",13,colors.ink,false).getLineHeight();
        grid.setLayoutParams(new LayoutParams(MATCH,height+dp(14)));
        grid.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return rows.size(); }
            @Override public Entry getItem(int i) { return rows.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i,View recycled,ViewGroup parent) {
                Entry e=getItem(i);
                HomeAction cell=recycled==null ? new HomeAction(height) : (HomeAction)recycled;
                cell.bind(e);
                return cell;
            }
        });
        LinearLayout row=new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(18),0,dp(12),0);
        row.addView(text("Читаю сейчас",21,colors.ink,true),new LayoutParams(0,WRAP,1));
        reload=text("Обновить",14,colors.accent,false);
        reload.setGravity(Gravity.CENTER);
        reload.setMinHeight(dp(48));
        reload.setPadding(dp(8),0,dp(8),0);
        reload.setBackground(surface(0,colors.pressed,12,0));
        reload.setOnClickListener(v -> refresh.run());
        row.addView(reload,WRAP,WRAP);
        addView(row,2,new LayoutParams(MATCH,WRAP));

        reading=makeGrid(ongoing);
        reading.setPadding(dp(12),0,dp(12),dp(10));
        reading.setContentDescription("Читаю сейчас");
        readingState=text("",15,colors.muted,false);
        readingState.setGravity(Gravity.CENTER);
        readingState.setPadding(dp(22),0,dp(22),0);
        FrameLayout body=new FrameLayout(getContext());
        body.addView(reading,MATCH,MATCH);
        body.addView(readingState,MATCH,MATCH);
        reading.setEmptyView(readingState);
        addView(body,3,new LayoutParams(MATCH,0,1));
    }

    void updateReading(List<Entry> books,boolean loading,boolean offline) {
        ongoing.clear();
        ongoing.addAll(books);
        ((BaseAdapter)reading.getAdapter()).notifyDataSetChanged();
        reload.setEnabled(!loading);
        reload.setText(loading ? "Обновление…" : offline ? "Повторить" : "Обновить");
        readingState.setText(loading ? "Получаем список из BookOrbit…" :
                offline ? "Не удалось обновить список. Проверь подключение к BookOrbit." :
                "Начни читать книгу в формате FB2. Здесь появится твой прогресс.");
    }

    @Override protected void onMeasure(int ws,int hs) {
        if (reading!=null) {
            int height=MeasureSpec.getSize(hs);
            // Preserve a scrollable card on short landscape screens.
            title.setVisibility(height<dp(410) ? GONE : VISIBLE);
            count.setVisibility(title.getVisibility());
            if (footerStatus!=null) footerStatus.setVisibility(height<dp(480) ? GONE : VISIBLE);
        }
        super.onMeasure(ws,hs);
    }

    void footer(String caption) {
        TextView status=footerStatus=text(caption,13,colors.muted,false);
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(16),dp(6),dp(16),dp(12));
        addView(status,MATCH,WRAP);
    }

    void pages(int current,int total,Runnable previous,Runnable next) {
        if (total<=1) return;
        pager=v -> v.pages(current,total,previous,next);
        LinearLayout row=new LinearLayout(getContext());
        row.setBackgroundColor(colors.card);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14),dp(5),dp(14),dp(5));
        TextView prev=control("Назад",LoginSymbol.BACK,colors.accent,previous);
        TextView more=control("Далее",LoginSymbol.ARROW,colors.accent,next);
        prev.setContentDescription("Предыдущая страница каталога");
        more.setContentDescription("Следующая страница каталога");
        prev.setEnabled(current>0);
        more.setEnabled(current+1<total);
        prev.setAlpha(prev.isEnabled() ? 1f : .56f);
        more.setAlpha(more.isEnabled() ? 1f : .56f);
        prev.setPadding(dp(6),0,dp(6),0);
        more.setPadding(dp(6),0,dp(6),0);
        TextView page=text((current+1)+" из "+total,14,colors.ink,false);
        page.setGravity(Gravity.CENTER);
        page.setContentDescription("Страница "+page.getText());
        row.addView(prev,WRAP,WRAP);
        row.addView(page,new LayoutParams(0,WRAP,1));
        row.addView(more,WRAP,WRAP);
        addView(row,MATCH,WRAP);
    }

    private int dp(int d) { return Math.round(d*getResources().getDisplayMetrics().density); }
    private TextView text(String value,int sp,int color,boolean serif) {
        TextView t=new TextView(getContext());
        t.setText(value);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        if (serif) t.setTypeface(Typeface.SERIF,Typeface.BOLD);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }
    private TextView control(String name,int icon,int color,Runnable click) {
        TextView t=text(name,14,color,false);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(48));
        t.setFocusable(true);
        t.setContentDescription(name);
        t.setOnClickListener(v -> click.run());
        t.setBackground(surface(0,colors.pressed,12,0));
        LoginSymbol glyph=new LoginSymbol(icon,dp(19),color);
        boolean right=icon==LoginSymbol.ARROW;
        t.setCompoundDrawablesWithIntrinsicBounds(right ? null : glyph,null,right ? glyph : null,null);
        t.setCompoundDrawablePadding(dp(6));
        return t;
    }
    private Drawable box(int color,int radius,int border) {
        GradientDrawable d=new GradientDrawable();
        d.setCornerRadius(dp(radius));
        d.setColor(color);
        if (border!=0) d.setStroke(dp(1),border);
        return d;
    }
    private Drawable surface(int color,int active,int radius,int border) {
        StateListDrawable states=new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed},box(active,radius,border));
        states.addState(new int[]{android.R.attr.state_selected},box(active,radius,border));
        states.addState(new int[]{android.R.attr.state_focused},box(active,radius,border));
        states.addState(new int[0],box(color,radius,border));
        return states;
    }

    private final class Card extends LinearLayout {
        final ShelfArt art;
        final TextView name, byline, detail;
        final ProgressBar progress;
        Card(boolean book, boolean tracking) {
            super(ShelfView.this.getContext());
            setGravity(Gravity.CENTER_VERTICAL);
            setBackground(surface(colors.card,colors.pressed,15,colors.border));
            setPadding(dp(13),dp(9),dp(12),dp(9));
            art=new ShelfArt(getContext());
            addView(art,dp(book ? 54 : 52),dp(book ? 72 : 52));
            LinearLayout words=new LinearLayout(getContext());
            words.setOrientation(VERTICAL);
            words.setPadding(dp(14),0,dp(6),0);
            name=text("",17,colors.ink,true);
            name.setMaxLines(2);
            byline=text("",14,colors.muted,false);
            byline.setMaxLines(1);
            byline.setPadding(0,dp(4),0,0);
            detail=text("",12,colors.accent,false);
            detail.setMaxLines(1);
            detail.setPadding(0,dp(5),0,0);
            words.addView(name,MATCH,WRAP);
            words.addView(byline,MATCH,WRAP);
            words.addView(detail,MATCH,WRAP);
            if (tracking) {
                progress=new ProgressBar(getContext(),null,android.R.attr.progressBarStyleHorizontal);
                progress.setIndeterminate(false);
                progress.setPadding(0,0,0,0);
                progress.setMax(1000);
                progress.setProgressDrawable(new ClipDrawable(box(colors.accent,2,0),Gravity.LEFT,ClipDrawable.HORIZONTAL));
                progress.setBackground(box(colors.track,2,0));
                LayoutParams rail=new LayoutParams(MATCH,dp(4));
                rail.topMargin=dp(6);
                words.addView(progress,rail);
            } else progress=null;
            addView(words,new LayoutParams(0,WRAP,1));
            ImageView more=new ImageView(getContext());
            more.setImageDrawable(new LoginSymbol(LoginSymbol.NEXT,dp(18),colors.muted));
            addView(more,dp(18),dp(20));
            int lines=2*name.getLineHeight()+byline.getLineHeight()+dp(24);
            if (book) lines+=detail.getLineHeight()+dp(5);
            if (tracking) lines+=dp(10);
            setLayoutParams(new AbsListView.LayoutParams(MATCH,Math.max(dp(book ? 102 : 82),lines)));
        }
        void bind(Entry item) {
            if (progress!=null) {
                progress.setProgress(Math.round((float)item.progress*10));
                setContentDescription(item.name+" · "+item.detail);
            }
            art.bind(item.name,item.symbol);
            name.setText(item.name);
            byline.setText(item.byline);
            byline.setVisibility(item.byline.isEmpty() ? GONE : VISIBLE);
            detail.setText(item.detail);
            detail.setVisibility(item.detail.isEmpty() ? GONE : VISIBLE);
        }
    }

    private final class Cards extends BaseAdapter {
        private final List<Entry> rows;
        Cards(List<Entry> rows) { this.rows=rows; }
        @Override public int getCount() { return rows.size(); }
        @Override public Entry getItem(int i) { return rows.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public int getViewTypeCount() { return 2; }
        @Override public int getItemViewType(int i) { return getItem(i).symbol==0 ? 0 : 1; }
        @Override public View getView(int i,View recycled,ViewGroup parent) {
            Card card=recycled==null ? new Card(getItemViewType(i)==0, rows==ongoing) : (Card)recycled;
            card.bind(getItem(i));
            return card;
        }
    }
}
