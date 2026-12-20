package org.bookorbitlegacy;

import android.app.Instrumentation;
import android.content.*;
import android.content.pm.ActivityInfo;
import android.os.SystemClock;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.*;
import java.io.File;
import java.util.concurrent.atomic.AtomicReference;

/** Starts the actual Activity with a private demo profile on the disposable emulator. */
final class ReaderProbe {
    private final Instrumentation test;
    private MainActivity activity;
    private ReaderPane pane;
    private int y, height;
    private static final String POSITION = "demo_42_offset";

    ReaderProbe(Instrumentation test) { this.test = test; }

    private interface Condition { boolean ready(); }

    private void await(String stage, Condition condition) {
        long end = SystemClock.uptimeMillis() + 8000;
        do {
            AtomicReference<Throwable> error = new AtomicReference<>();
            boolean[] done = new boolean[1];
            test.runOnMainSync(() -> {
                try { done[0] = condition.ready(); }
                catch (Throwable ex) { error.set(ex); }
            });
            if (error.get() != null) throw new AssertionError(stage, error.get());
            if (done[0]) return;
            SystemClock.sleep(60);
        } while (SystemClock.uptimeMillis() < end);
        String[] state={""};
        test.runOnMainSync(() -> {
            View view=page();
            state[0]=(view==null ? "none" : view.getClass().getSimpleName())
                    +" focus="+activity.hasWindowFocus()
                    +" screen="+((android.os.PowerManager)activity.getSystemService(Context.POWER_SERVICE)).isScreenOn();
        });
        throw new AssertionError("Reader timed out at " + stage+" "+state[0]);
    }

    private View page() {
        return ((ViewGroup)activity.findViewById(android.R.id.content)).getChildAt(0);
    }

    private void tap() {
        float x = pane.getWidth() / 2f, y = pane.getHeight() / 2f;
        long now = SystemClock.uptimeMillis();
        for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
            MotionEvent event = MotionEvent.obtain(now,now,action,x,y,0);
            pane.dispatchTouchEvent(event);
            event.recycle();
        }
    }

    private View find(View view, String name) {
        if (name.equals(view.getContentDescription())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View result = find(group.getChildAt(i), name);
                if (result != null) return result;
            }
        }
        return null;
    }

    private static String unwrapped(ReaderPane target) {
        StringBuilder out=new StringBuilder();
        CharSequence value=target.text.getText();
        for (int i=0;i<value.length();i++) {
            if (target.original(i)==target.original(i+1)) {
                if (value.charAt(i)!='-') throw new AssertionError("Unexpected inserted character");
            } else out.append(value.charAt(i));
        }
        return out.toString();
    }

    private boolean visible(int offset) {
        if (pane.text.getLayout() == null) return false;
        int line = pane.text.getLayout().getLineForOffset(pane.shown(offset));
        int y = pane.text.getLayout().getLineTop(line) + pane.text.getTotalPaddingTop() - pane.scroll.getScrollY();
        return y >= 0 && y < pane.scroll.getHeight();
    }

    private static void layout(View target, int width, int height) {
        target.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        target.layout(0,0,width,height);
    }

    private static int firstLine(ReaderPane target) {
        int y = Math.max(0, target.scroll.getScrollY() - target.text.getTotalPaddingTop());
        android.text.Layout layout = target.text.getLayout();
        return layout.getLineStart(layout.getLineForVertical(y));
    }

    /** Exercise real KitKat View measurement in both orientations without changing device density. */
    private void checkLayout(int w, int h, int font, boolean night) {
        float density = activity.getResources().getDisplayMetrics().density;
        int width = Math.round(w * density), height = Math.round(h * density);
        ReaderStyle style = new ReaderStyle();
        style.font = font;
        style.theme = night ? ReaderStyle.NIGHT : ReaderStyle.PAPER;
        ReaderPane target = new ReaderPane(activity, "Название книги с очень длинным заголовком",
                style, "Без скачивания", new ReaderPane.Actions() {
                    public void leave() {}
                    public void light(int value, boolean save) {}
                    public void contents() {}
                    public void bookmarks() {}
                    public void search() {}
                    public void seek(int at) {}
                    public void picture(Fb2Pictures.Item item) {}
                    public void readNote(Fb2Notes.Link link, int bottom) {}
                    public void appearance() {}
                    public void sync() {}
                    public void move(int direction) {}
                    public void scrolled(ScrollView source) {}
                    public void undo() {}
                });
        target.text.setText(pane.text.getText().subSequence(0, 1800));
        target.update(fixture, 100, "Без скачивания", true, true);
        layout(target,width,height);
        target.scroll.scrollTo(0, Math.round(120 * density));
        int before = firstLine(target), viewport = target.scroll.getHeight();
        target.panels(true);
        layout(target,width,height);
        for (TextView label : new TextView[]{target.percent,target.chapterTime,target.bookTime}) {
            if (label.getWidth()==0 || !label.getText().toString().contains("мин")
                    || label.getLayout().getEllipsisCount(0)!=0)
                throw new AssertionError("Time clipped or absent: "+label.getText());
        }
        checkTimeInk(target,target.chapterTime);
        checkTimeInk(target,target.bookTime);
        if (viewport != target.scroll.getHeight() || firstLine(target) != before)
            throw new AssertionError("Opening controls moved the text");
        for (String label : new String[]{"К списку книг", "Поиск по книге", "Закладки", "Переход по книге",
                "Оглавление", "Оформление", "К предыдущему фрагменту",
                "Вернуться к прежнему месту", "Синхронизация", "К следующему фрагменту"}) {
            View button = find(target, label);
            android.graphics.Rect area = new android.graphics.Rect(0,0,button.getWidth(),button.getHeight());
            target.offsetDescendantRectToMyCoords(button, area);
            int min = Math.round(48 * density);
            if (area.width() < min || area.height() < min || area.left < 0 || area.top < 0
                    || area.right > width || area.bottom > height)
                throw new AssertionError(label + " outside touch bounds " + area);
            if (button instanceof Button) {
                Button b = (Button)button;
                if (b.getLayout().getHeight() > b.getHeight() || b.getLayout().getLineWidth(0) > b.getWidth())
                    throw new AssertionError("Label clipped: " + label);
            }
        }
        target.panels(false);
        layout(target,width,height);
        if (firstLine(target) != before) throw new AssertionError("Closing controls moved the text");
        if (w==600 && h==960 && font==22 && !night) samplePage(target,style,width,height);
    }

    // A non-empty TextView can still paint outside its clip with singleLine + END on KitKat.
    private void checkTimeInk(ReaderPane target,TextView label) {
        android.graphics.Rect area=new android.graphics.Rect(0,0,label.getWidth(),label.getHeight());
        target.offsetDescendantRectToMyCoords(label,area);
        android.graphics.Bitmap image=android.graphics.Bitmap.createBitmap(area.width(),area.height(),
                android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas=new android.graphics.Canvas(image);
        canvas.translate(-area.left,-area.top);
        target.draw(canvas);
        int ink=0;
        for (int y=0;y<area.height();y++) for (int x=0;x<area.width();x++)
            if (android.graphics.Color.red(image.getPixel(x,y))>150) ink++;
        image.recycle();
        if (ink<20) throw new AssertionError("Missing drawn reading time: "+label.getText());
    }

    private void samplePage(ReaderPane target,ReaderStyle style,int width,int height) {
        target.pages(true,false);
        target.scroll.scrollTo(0,0);
        int start=fixture.text.indexOf("Глава 3, абзац 09");
        if (start<0) throw new AssertionError("Sample paragraph");
        int indent=Math.round(style.indent*activity.getResources().getDisplayMetrics().density);
        TextView tv=target.text;
        int available=width-tv.getPaddingLeft()-tv.getPaddingRight();
        BookLayout book=new BookLayout(fixture,null,available,target.scroll.getHeight()-tv.getPaddingTop()
                -tv.getPaddingBottom(),Math.round(tv.getTextSize()),indent);
        PageFlow page=new PageFlow(fixture.text,start,tv,width,target.scroll.getHeight(),indent,book);
        target.display(fixture,page.displayed(),page.start(),page.cuts());
        target.update(fixture,start,"Офлайн",true,true);
        layout(target,width,height);
        if (!"37.16% · 26 мин".contentEquals(target.percent.getText()))
            throw new AssertionError("Compact progress: "+target.percent.getText());
        capture(report,target,600,"READING");
        style.showFooterTime=false;
        target.update(fixture,start,"Офлайн",true,true);
        if (!"37.16%".contentEquals(target.percent.getText()))
            throw new AssertionError("Time disabled: "+target.percent.getText());
        target.panels(true);
        layout(target,width,height);
        if (!"Глава 5 мин".contentEquals(target.chapterTime.getText())
                || !"Книга 26 мин".contentEquals(target.bookTime.getText()))
            throw new AssertionError("Unexpected sample estimates: "+target.bookTime.getText());
        capture(report,target,600,"PROSE");
        style.showFooterTime=true;
        target.update(fixture,start,"Офлайн",true,true);
        SeekBar bar=(SeekBar)find(target,"Переход по книге");
        report.putString("geometry","PROSE_METRICS width="+available+" indent="+tv.getLayout().getPrimaryHorizontal(0)
                +" lineEnd="+tv.getLayout().getLineRight(1)+" slider="+bar.getWidth()+"x"+bar.getHeight()
                +" padding="+bar.getPaddingLeft());
        checkSlider(bar,BookSeekBar.BLUE,BookSeekBar.TRACK);
        checkTextPreferences();
        checkProse(target,style,page,width,height,indent);
        checkShortLines();
        checkChapterBreaks(target,width,height,indent);
    }

    private void checkShortLines() {
        String word="путешествие", pair=word+" "+word, paragraph=pair+" "+pair;
        TextView view=new TextView(activity);
        // KitKat checks the layout parameters when replacing already measured text.
        view.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        ReaderStyle style=new ReaderStyle();
        int samples=0;
        float maxError=0;
        for (boolean sans:new boolean[]{false,true}) {
            style.sans=sans;
            style.applyText(view);
            for (int size:new int[]{22,40,Math.round(view.getTextSize())}) {
                view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,size);
                // Each word occupies just over a third of the column.
                int width=Math.round(view.getPaint().measureText(word)*2.7f);
                int viewport=width+view.getPaddingLeft()+view.getPaddingRight();
                CharSequence source=ReaderStyle.format(paragraph,0,paragraph.length(),size);
                view.setText(source);
                layout(view,viewport,viewport);
                android.text.Layout plain=view.getLayout();
                int split=plain.getLineEnd(0), height=plain.getHeight();
                if (plain.getLineCount()!=2 || split!=pair.length()+1 || width-plain.getLineRight(0)<=size)
                    throw new AssertionError("Expected two words and a wide gap");
                float last=plain.getLineRight(1);
                view.setText(Prose.align(view,source,viewport,false));
                layout(view,viewport,viewport);
                android.text.Layout aligned=view.getLayout();
                if (!paragraph.contentEquals(view.getText()) || aligned.getLineCount()!=2
                        || aligned.getLineEnd(0)!=split || aligned.getHeight()!=height
                        || Math.abs(aligned.getPrimaryHorizontal(0)-size)>1
                        || Math.abs(aligned.getLineRight(1)-last)>1)
                    throw new AssertionError("Two-word wrap, indent or paragraph ending changed");
                float error=Math.abs(aligned.getLineRight(0)-width);
                if (error>2)
                    throw new AssertionError("Two-word line "+aligned.getLineRight(0)+"/"+width+" px, size="+size+" sans="+sans);
                view.setText(Prose.align(view,pair,viewport,true));
                layout(view,viewport,viewport);
                float pageError=Math.abs(view.getLayout().getLineRight(0)-width);
                if (view.getLineCount()!=1 || pageError>2)
                    throw new AssertionError("Two-word page ending, size="+size+" sans="+sans);
                if (Prose.align(view,word,viewport,true)!=word) throw new AssertionError("Single word stretched");
                maxError=Math.max(maxError,Math.max(error,pageError));
                samples+=2;
            }
        }
        report.putString("shortLines","TWO_WORDS_OK samples="+samples+" maxErrorPx="+maxError);
    }

    private void checkChapterBreaks(ReaderPane target,int width,int height,int indent) {
        StringBuilder words=new StringBuilder();
        for (int i=0;i<16;i++) words.append("Равномерное распределение длинных многосложных слов улучшает читаемость. ");
        String xml="<FictionBook><body><section><title><p>Начало</p></title><p>Короткий текст.</p></section>"
                +"<section><title><p>Глава вторая</p><p>Долгая дорога</p></title><p>"+words+"</p></section></body></FictionBook>";
        Fb2 book;
        try {
            book=Fb2.parse(new java.io.ByteArrayInputStream(xml.getBytes("UTF-8")),android.util.Xml.newPullParser());
        } catch (Exception ex) { throw new AssertionError(ex); }
        TextView tv=target.text;
        BookLayout styled=new BookLayout(book,null,width-tv.getPaddingLeft()-tv.getPaddingRight(),
                height-tv.getPaddingTop()-tv.getPaddingBottom(),Math.round(tv.getTextSize()),indent);
        int edge=book.chapters.get(1).offset;
        PageFlow flow=new PageFlow(book.text,0,tv,width,height,indent,styled);
        if (flow.end()!=edge || !flow.turn(1) || flow.start()!=edge ||
                !flow.displayed().toString().startsWith("Глава вторая\nДолгая дорога"))
            throw new AssertionError("Split chapter heading");
        target.pages(true,false);
        target.display(book,flow.displayed(),edge,flow.cuts());
        layout(target,width,height);
        if (flow.cuts().length==0 || !unwrapped(target).equals(flow.displayed().toString()))
            throw new AssertionError("Hyphenation or text mapping");
        for (int cut:flow.cuts()) {
            int after=target.shown(cut);
            android.text.Layout lines=tv.getLayout();
            if (target.original(after)!=cut || lines.getLineEnd(lines.getLineForOffset(after-1))!=after)
                throw new AssertionError("Hyphen inside line");
        }
        if (!flow.turn(-1) || flow.start()!=0 || flow.end()!=edge) throw new AssertionError("Previous chapter");
        PageFlow back=new PageFlow(book.text,edge,tv,width,height,indent,styled,false);
        if (back.cuts().length!=0 || !back.turn(-1) || back.start()!=0 || back.end()!=edge)
            throw new AssertionError("Cold previous chapter");
    }

    private void checkSlider(SeekBar bar, int fill, int rail) {
        int initial=bar.getProgress(), w=bar.getWidth(), h=bar.getHeight();
        android.graphics.Bitmap image=android.graphics.Bitmap.createBitmap(w,h,android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas=new android.graphics.Canvas(image);
        for (int value:new int[]{0,bar.getMax()/2,bar.getMax()}) {
            bar.setProgress(value);
            image.eraseColor(0);
            bar.draw(canvas);
            int x=bar.getPaddingLeft()+Math.round((w-bar.getPaddingLeft()-bar.getPaddingRight())*(value/(float)bar.getMax()));
            int y=h/2, delta=Math.round(5*activity.getResources().getDisplayMetrics().density);
            int track=value==bar.getMax() ? w/4 : w*3/4;
            int color=value==bar.getMax() ? fill : rail;
            if (image.getPixel(x,y-delta)!=fill || image.getPixel(x,y+delta)!=fill
                    || image.getPixel(track,y)!=color || image.getPixel(track,y+delta)!=0)
                throw new AssertionError("Slider center "+x+","+y+" progress "+value);
        }
        image.recycle();
        bar.setProgress(initial);
    }

    private void checkProse(ReaderPane target,ReaderStyle style,PageFlow page,int width,int height,int indent) {
        TextView view=target.text;
        android.text.Layout justified=view.getLayout();
        if (!Hyphens.apply(page.displayed(),page.cuts()).toString().contentEquals(view.getText())) throw new AssertionError("Source changed");
        int lines=justified.getLineCount(), stretched=0, paragraphs=0;
        float[] right=new float[lines];
        int[] starts=new int[lines];
        for (int i=0;i<lines;i++) {
            int from=starts[i]=justified.getLineStart(i);
            boolean first=from==0 || view.getText().charAt(from-1)=='\n';
            if (first) paragraphs++;
            if (Math.abs(justified.getPrimaryHorizontal(from)-(first ? indent : 0))>1)
                throw new AssertionError("Indent on line "+i+" got "+justified.getPrimaryHorizontal(from));
            right[i]=justified.getLineRight(i);
        }
        style.justify=false;
        target.display(fixture,page.displayed(),page.start(),page.cuts());
        layout(target,width,height);
        android.text.Layout plain=view.getLayout();
        if (lines!=plain.getLineCount()) throw new AssertionError("Wrapping changed");
        for (int i=0;i<lines;i++) {
            if (starts[i]!=plain.getLineStart(i)) throw new AssertionError("Word moved");
            boolean last=view.getText().charAt(plain.getLineEnd(i)-1)=='\n';
            float before=plain.getLineRight(i);
            if (last && Math.abs(right[i]-before)>1) throw new AssertionError("Paragraph ending stretched");
            if (!last && before<plain.getWidth()-5 && Math.abs(right[i]-plain.getWidth())<=3) stretched++;
        }
        report.putString("alignment","PROSE_METRICS aligned="+stretched+" lines="+lines+" paragraphs="+paragraphs);
        if (paragraphs<2 || stretched<lines/2)
            throw new AssertionError("Aligned only "+stretched+" of "+lines+" right="+java.util.Arrays.toString(right));
        style.justify=true;
        target.pages(false,false);
        target.display(fixture,page.displayed(),page.start(),page.cuts());
        layout(target,width,height);
        for (int i=0;i<lines;i++)
            if (Math.abs(view.getLayout().getLineRight(i)-right[i])>1) throw new AssertionError("Scroll alignment");
    }

    private void checkTextPreferences() {
        SharedPreferences p=activity.getSharedPreferences("test-layout-options",Context.MODE_PRIVATE);
        p.edit().clear().putInt("indent",0).apply();
        ReaderStyle s=ReaderStyle.read(p);
        if (!s.keepAwake || !s.animate) throw new AssertionError("Reader defaults");
        if (s.showClock || s.showBattery || s.progressMode!=ReaderStyle.PERCENT)
            throw new AssertionError("Changed footer defaults");
        s.showClock=true;
        s.progressMode=ReaderStyle.BOTH;
        s.save(p);
        ReaderStyle saved=ReaderStyle.read(p);
        if (!saved.showClock || saved.showBattery || saved.progressMode!=ReaderStyle.BOTH)
            throw new AssertionError("Clock or combined progress");
        saved.showClock=false;
        saved.showBattery=true;
        saved.progressMode=ReaderStyle.PAGES;
        saved.save(p);
        saved=ReaderStyle.read(p);
        if (saved.showClock || !saved.showBattery || saved.progressMode!=ReaderStyle.PAGES)
            throw new AssertionError("Battery or page progress");
        p.edit().clear().putInt("indent",0).apply();
        if (!s.showFooterTime || !s.showMenuTime) throw new AssertionError("Time defaults");
        p.edit().putBoolean("remainingTime",false).apply();
        ReaderStyle old=ReaderStyle.read(p);
        if (old.showMenuTime || old.showFooterTime) throw new AssertionError("Old preference lost");
        s.showFooterTime=false;
        s.save(p);
        ReaderStyle menuOnly=ReaderStyle.read(p);
        if (menuOnly.showFooterTime || !menuOnly.showMenuTime) throw new AssertionError("Menu only");
        s.showFooterTime=true;
        s.showMenuTime=false;
        s.save(p);
        ReaderStyle footerOnly=ReaderStyle.read(p);
        if (!footerOnly.showFooterTime || footerOnly.showMenuTime) throw new AssertionError("Footer only");
        s.keepAwake=false;
        s.animate=false;
        if (s.indent!=24 || !s.justify) throw new AssertionError("Old defaults");
        p.edit().putInt("indent",12).apply();
        if (ReaderStyle.read(p).indent!=12) throw new AssertionError("Lost custom indent");
        s.indent=0;
        s.justify=false;
        s.save(p);
        if (ReaderStyle.read(p).indent!=0 || ReaderStyle.read(p).justify) throw new AssertionError("Explicit zero");
        if (ReaderStyle.read(p).keepAwake || ReaderStyle.read(p).animate) throw new AssertionError("Turn settings");
        int dp=Math.round(600*activity.getResources().getDisplayMetrics().density);
        for (boolean night : new boolean[]{false,true}) {
            s.theme=night ? ReaderStyle.NIGHT : ReaderStyle.PAPER;
            s.brightness=40;
            s.save(p);
            LinearLayout root=new ReaderSettings(activity,p,ignored -> {}).root;
            int fill=night ? 0xffebc383 : 0xff205d51, rail=night ? 0xff696e6d : 0xffb7c8c3;
            layout(root,dp,dp*2);
            for (String name : new String[]{"Отступ первой строки","Размер шрифта","Межстрочный интервал",
                    "Поля по бокам","Поля сверху и снизу"})
                checkSlider((SeekBar)find(root,name),fill,rail);
            ((ViewGroup)root.getChildAt(0)).getChildAt(1).performClick();
            layout(root,dp,dp*2);
            checkSlider((SeekBar)find(root,"Яркость книги"),fill,rail);
        }
    }

    private Fb2 fixture;
    private android.os.Bundle report;

    private void checkMatrix() {
        for (int[] size : new int[][]{{320,480},{480,320},{600,960},{960,600}}) {
            for (int font : new int[]{14,22,40}) {
                for (boolean night : new boolean[]{false,true}) {
                    await("layout " + size[0] + "x" + size[1] + " font " + font + " night " + night, () -> {
                        checkLayout(size[0], size[1], font, night);
                        return true;
                    });
                }
            }
        }
    }

    private void pointer(View target, float x, float y, float endY) {
        long now = SystemClock.uptimeMillis();
        for (int step=0; step<3; step++) {
            MotionEvent event = MotionEvent.obtain(now,now+step*30,step==0 ? MotionEvent.ACTION_DOWN :
                    step==1 ? MotionEvent.ACTION_MOVE : MotionEvent.ACTION_UP,x,y+(endY-y)*step/2f,0);
            target.dispatchTouchEvent(event);
            event.recycle();
        }
    }

    private void marker(String number) {
        await("marker " + number, () -> {
            View button = find(pane,"Открыть сноску " + number);
            if (button == null || button.getWidth() == 0 || !activity.hasWindowFocus()) return false;
            android.graphics.Rect area = new android.graphics.Rect(0,0,button.getWidth(),button.getHeight());
            pane.offsetDescendantRectToMyCoords(button,area);
            pointer(pane,area.centerX(),area.centerY(),area.centerY());
            return true;
        });
        test.waitForIdleSync();
    }

    private ScrollView noteText() { return (ScrollView)find(pane,"Текст сноски"); }

    private PictureSpan cover() {
        CharSequence value=pane.text.getText();
        if (!(value instanceof android.text.Spanned)) return null;
        PictureSpan[] hits=((android.text.Spanned)value).getSpans(0,1,PictureSpan.class);
        return hits.length==0 ? null : hits[0];
    }

    private boolean typography() {
        TextView tv=pane.text;
        if (tv.getLayout()==null || cover()==null || !cover().drawn) return false;
        android.text.Spanned value=(android.text.Spanned)tv.getText();
        android.text.Layout layout=tv.getLayout();
        String shown=value.toString();
        int at=shown.indexOf("Тихая бухта"), bold=shown.indexOf("ветер"), italic=shown.indexOf("едва");
        if (at<0 || bold<0 || italic<0) throw new AssertionError("Missing first page text");
        for (int i:new int[]{at,bold,italic}) {
            android.text.style.StyleSpan[] spans=value.getSpans(i,i+1,android.text.style.StyleSpan.class);
            if (spans.length==0 || spans[0].getStyle()!=(i==italic ? android.graphics.Typeface.ITALIC : android.graphics.Typeface.BOLD))
                throw new AssertionError("Font style at " + i);
        }
        int line=layout.getLineForOffset(at);
        float center=(layout.getLineLeft(line)+layout.getLineRight(line))*.5f;
        int height=layout.getLineBottom(line)-layout.getLineTop(line);
        android.text.style.RelativeSizeSpan[] sizes=value.getSpans(at,at+1,android.text.style.RelativeSizeSpan.class);
        if (sizes.length==0 || sizes[0].getSizeChange()<1.3f || Math.abs(center-layout.getWidth()*.5f)>3
                || height<2*tv.getTextSize())
            throw new AssertionError("Title layout center="+center+" width="+layout.getWidth()+" height="+height);
        for (android.text.style.LeadingMarginSpan margin:value.getSpans(at,at+1,android.text.style.LeadingMarginSpan.class))
            if (margin.getLeadingMargin(true)!=0) throw new AssertionError("Title indented");
        int base=layout.getLineBaseline(line);
        if (base-layout.getLineTop(line)<tv.getTextSize()*1.5f || layout.getLineBottom(line)-base<tv.getTextSize()*.7f)
            throw new AssertionError("Title missing vertical space");
        if (cover().bounds.width()>layout.getWidth()+1
                || Math.abs(cover().bounds.width()/cover().bounds.height()-800f/288)>.05f)
            throw new AssertionError("Cover geometry");
        return true;
    }

    private void capture(android.os.Bundle report,View view,int width,String key) {
        float scale=(float)width/view.getWidth();
        android.graphics.Bitmap image=android.graphics.Bitmap.createBitmap(width,Math.round(view.getHeight()*scale),
                android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas=new android.graphics.Canvas(image);
        canvas.scale(scale,scale);
        view.draw(canvas);
        // KitKat adbd lacks binary exec-out. Return the synthetic sample in the test report.
        java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
        if (!image.compress(android.graphics.Bitmap.CompressFormat.JPEG,key.equals("PROSE") ? 81 : 90,out)) throw new AssertionError("JPEG");
        image.recycle();
        String data=android.util.Base64.encodeToString(out.toByteArray(),android.util.Base64.NO_WRAP);
        StringBuilder preview=new StringBuilder();
        for (int i=0;i<data.length();i+=1000)
            preview.append("\n").append(key).append("_PREVIEW ").append(data,i,Math.min(i+1000,data.length()));
        // Keep individual binder transactions small on API 19.
        if (key.equals("INDICATORS") || key.equals("DARK") || key.equals("STATS") || key.equals("READING") || key.equals("SHELVES") || key.equals("CATALOG") || key.equals("LOCAL")) {
            android.os.Bundle part=new android.os.Bundle();
            part.putString(key,preview.toString());
            test.sendStatus(1,part);
        } else report.putString(key,preview.toString());
    }

    private static void hasStyle(android.text.Spanned value,String word,Class<?> type) {
        int i=value.toString().indexOf(word);
        if (i<0 || value.getSpans(i,i+1,type).length==0) throw new AssertionError("Style for "+word);
    }

    String checkIllustrations(android.os.Bundle report) throws Exception {
        Context app=test.getTargetContext();
        File dir=new File(app.getFilesDir(),"illustrated");
        if (!dir.mkdirs() && !dir.isDirectory()) throw new AssertionError("Test directory");
        try (java.io.InputStream in=test.getContext().getAssets().open("test-layout.fb2");
             java.io.OutputStream out=new java.io.FileOutputStream(new File(dir,"61.fb2"))) {
            Api.copy(in,out,Api.BOOK_LIMIT);
        }
        SharedPreferences prefs=app.getSharedPreferences("legacy",Context.MODE_PRIVATE);
        String key="illustrated_61_offset";
        if (!prefs.edit().putString("scope","illustrated").putInt(key,0).putInt("font",20)
                .putInt("indent",18).putInt("theme",ReaderStyle.PAPER).putBoolean("pages",true)
                .putBoolean("pageHint",true).putBoolean("readerHint",true)
                .putBoolean("illustrated_readingTime",false).commit()) throw new AssertionError("State");
        activity=(MainActivity)test.startActivitySync(new Intent(app,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        await("login and offline access", () -> {
            if (!(page() instanceof ScrollView)) return false;
            LoginView v=loginView();
            if (!activity.hasWindowFocus() || v.getWidth()==0 || v.other.getWidth()==0) return false;
            if (activity.getCurrentFocus() instanceof EditText || v.password.length()!=0
                    || activity.getApplicationInfo().icon==0 || activity.getPackageManager()
                    .getApplicationIcon(activity.getApplicationInfo())==null) throw new AssertionError("Startup");
            if (v.server.length()!=0 || v.username.length()!=0) throw new AssertionError("Expected disposable profile");
            capture(report,page(),360,"LOGIN");
            LoginView wide=new LoginView(activity,"","",false,"");
            float density=activity.getResources().getDisplayMetrics().density;
            int w=Math.round(960*density), h=Math.round(600*density);
            wide.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
            wide.layout(0,0,w,h);
            capture(report,wide,960,"TABLET");
            return v.other.performClick();
        });
        selectFirst("select illustrated book");
        await("page typography and cover", () -> {
            if (!(page() instanceof ReaderPane)) return false;
            pane=(ReaderPane)page();
            return typography();
        });
        String original=pane.text.getText().toString();
        test.waitForIdleSync();
        test.runOnMainSync(() -> capture(report,pane,360,"FB2"));
        long initial=android.os.Debug.getPss();
        long peak=initial;
        for (int i=0;i<2;i++) {
            await("tap cover", () -> {
                PictureSpan span=cover();
                if (span==null || !span.drawn) return false;
                float x=span.bounds.centerX()+pane.text.getTotalPaddingLeft();
                float y=span.bounds.centerY()+pane.text.getTotalPaddingTop();
                pointer(pane,x,y,y);
                return true;
            });
            await("fullscreen image", () -> {
                if (!pane.showingPicture()) return false;
                PictureViewer viewer=(PictureViewer)pane.getChildAt(pane.getChildCount()-1);
                if (!viewer.ready() || viewer.getWidth()==0) return false;
                viewer.getChildAt(0).performClick();
                if (viewer.scaleFactor()<=1) throw new AssertionError("Zoom");
                pointer(viewer,viewer.getWidth()*.4f,viewer.getHeight()*.6f,viewer.getHeight()*.3f);
                return true;
            });
            peak=Math.max(peak,android.os.Debug.getPss());
            final boolean back=i==0;
            test.runOnMainSync(() -> {
                if (back) activity.onBackPressed();
                else find(pane,"Закрыть иллюстрацию").performClick();
            });
            await("return after image", () -> !pane.overlay() && original.contentEquals(pane.text.getText())
                    && !pane.isOpen() && prefs.getInt(key,-1)==0);
        }
        long after=android.os.Debug.getPss();
        long[] highest={Math.max(peak,after)};
        int[] turns={0};
        await("illustrated pages", () -> {
            highest[0]=Math.max(highest[0],android.os.Debug.getPss());
            if (pane.text.getHeight()>pane.scroll.getHeight()) throw new AssertionError("Picture overflow on page "+turns[0]);
            if (unwrapped(pane).contains("Конец проверки")) return true;
            if (++turns[0]>65) throw new AssertionError("Could not reach last illustrated page");
            gesture(.85f,.15f);
            return false;
        });
        test.runOnMainSync(() -> activity.onBackPressed());
        prefs.edit().putBoolean("pages",false).putInt(key,0).putBoolean("sans",true)
                .putInt("theme",ReaderStyle.NIGHT).apply();
        selectFirst("scrolling illustrated book");
        await("scrolling typography and cover", () -> {
            if (!(page() instanceof ReaderPane)) return false;
            pane=(ReaderPane)page();
            return typography() && unwrapped(pane).contains("Конец проверки");
        });
        test.runOnMainSync(() -> {
            android.text.Spanned content=(android.text.Spanned)pane.text.getText();
            hasStyle(content,"Смена прилива",android.text.style.AlignmentSpan.class);
            hasStyle(content,"На берегу",android.text.style.RelativeSizeSpan.class);
            hasStyle(content,"вчера",android.text.style.StrikethroughSpan.class);
            hasStyle(content,"ABC",android.text.style.TypefaceSpan.class);
            hasStyle(content,"2O",android.text.style.SubscriptSpan.class);
            hasStyle(content,"2. Код",android.text.style.SuperscriptSpan.class);
            if (prefs.getInt(key,-1)!=0) throw new AssertionError("Restored offset");
            activity.finish();
        });
        test.waitForIdleSync();
        prefs.edit().putInt("indent",0).putInt("font",22).putBoolean("sans",false)
                .putInt("theme",ReaderStyle.PAPER).commit();
        return "PSS_KiB initial="+initial+" afterTwoViews="+after+" sampledMax="+highest[0]+" turns="+turns[0];
    }

    void checkNotes() throws Exception {
        Context app = test.getTargetContext();
        File dir = new File(app.getFilesDir(),"notes");
        if (!dir.mkdirs() && !dir.isDirectory()) throw new AssertionError("Notes directory");
        try (java.io.InputStream in = test.getContext().getAssets().open("test-notes.fb2");
             java.io.OutputStream out = new java.io.FileOutputStream(new File(dir,"57.fb2"))) {
            Api.copy(in,out,Api.BOOK_LIMIT);
        }
        SharedPreferences prefs = app.getSharedPreferences("legacy",Context.MODE_PRIVATE);
        String key = "notes_57_offset";
        if (!prefs.edit().putString("scope","notes").putInt(key,0).putInt("font",20).putInt("theme",ReaderStyle.NIGHT)
                .putBoolean("volume",true).putBoolean("pages",true).putBoolean("pageHint",true)
                .putBoolean("notes_readingTime",false).commit()) throw new AssertionError("Notes state");
        activity = (MainActivity)test.startActivitySync(new Intent(app,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        await("notes home", () -> page() instanceof ScrollView && loginView().other.performClick());
        selectFirst("notes book");
        await("notes loaded", () -> {
            if (!(page() instanceof ReaderPane)) return false;
            pane = (ReaderPane)page();
            return pane.text.length()>0 && pane.getHeight()>pane.getWidth();
        });
        test.waitForIdleSync();
        String original = pane.text.getText().toString();
        marker("1");
        await("short footnote", () -> {
            ScrollView note = noteText();
            if (note == null || note.getHeight()==0) return false;
            TextView value = (TextView)note.getChildAt(0);
            if (note.canScrollVertically(1) || !value.getText().toString().contains("Короткое пояснение")
                    || value.getCurrentTextColor()!=pane.text.getCurrentTextColor())
                throw new AssertionError("Short note content or color");
            return find(pane,"Закрыть примечание").performClick();
        });
        marker("2");
        await("long footnote", () -> {
            ScrollView note = noteText();
            if (note==null || !note.canScrollVertically(1)) return false;
            if (note.getHeight()>pane.getHeight()/2) throw new AssertionError("Sheet too tall");
            View header = find(pane,"Развернуть сноску");
            pointer(header,10,header.getHeight(),-header.getHeight());
            return true;
        });
        await("expanded", () -> {
            ScrollView note = noteText();
            if (note.getHeight()<=pane.getHeight()/2) return false;
            note.scrollTo(0,note.getHeight()*2);
            if (note.getScrollY()==0) throw new AssertionError("Note cannot scroll");
            activity.onKeyDown(KeyEvent.KEYCODE_VOLUME_DOWN,new KeyEvent(0,KeyEvent.KEYCODE_VOLUME_DOWN));
            activity.onKeyUp(KeyEvent.KEYCODE_VOLUME_DOWN,new KeyEvent(1,KeyEvent.KEYCODE_VOLUME_DOWN));
            activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
            return true;
        });
        await("rotate note", () -> pane.getWidth()>pane.getHeight() && pane.showingNote()
                && noteText().getScrollY()>0 && prefs.getInt(key,-1)==0);
        test.waitForIdleSync();
        test.runOnMainSync(() -> {
            activity.onBackPressed();
            if (pane.showingNote() || page()!=pane || prefs.getInt(key,-1)!=0) throw new AssertionError("Back skipped note");
            activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        });
        await("restore after rotation", () -> pane.getHeight()>pane.getWidth() && original.contentEquals(pane.text.getText()));
        test.waitForIdleSync();
        marker("1");
        await("reopened short note", () -> pane.showingNote() && noteText().getHeight()>0);
        // Android may post the View click to the next UI turn. Send exactly one tap.
        test.runOnMainSync(() -> pointer(pane,10,10,10));
        await("outside tap", () -> !pane.showingNote() && !pane.isOpen() && original.contentEquals(pane.text.getText()));
        marker("2");
        await("drag down", () -> {
            View header = find(pane,"Развернуть сноску");
            if (header==null || header.getHeight()==0) return false;
            pointer(header,10,0,header.getHeight()*2);
            return !pane.showingNote();
        });
        marker("3");
        await("unavailable marker", () -> !pane.isOpen() && !pane.showingNote()
                && original.contentEquals(pane.text.getText()) && prefs.getInt(key,-1)==0);
        test.runOnMainSync(() -> activity.onBackPressed());
        prefs.edit().putBoolean("pages",false).apply();
        selectFirst("reopen scrolling notes");
        await("scrolling mode", () -> {
            if (!(page() instanceof ReaderPane)) return false;
            pane = (ReaderPane)page();
            return pane.original(pane.text.length())==9000 && unwrapped(pane).length()==9000;
        });
        test.waitForIdleSync();
        // The restored first line starts at getTotalPaddingTop(), not at pixel zero.
        int[] before = new int[2];
        await("initial scroll anchor", () -> {
            if (pane.text.getLayout()==null || pane.scroll.getScrollY()!=pane.text.getTotalPaddingTop()) return false;
            before[0] = pane.scroll.getScrollY();
            before[1] = firstLine(pane);
            return prefs.getInt(key,-1)==0;
        });
        test.waitForIdleSync();
        marker("1");
        await("note while scrolling", () -> pane.showingNote() && noteText().getHeight()>0);
        test.runOnMainSync(() -> activity.onBackPressed());
        test.waitForIdleSync();
        await("same scrolling position", () -> !pane.showingNote() && pane.scroll.getScrollY()==before[0]
                && firstLine(pane)==before[1] && prefs.getInt(key,-1)==0);
        test.runOnMainSync(() -> activity.finish());
        test.waitForIdleSync();
        prefs.edit().putInt("theme",ReaderStyle.PAPER).putInt("font",22).putBoolean("volume",false).commit();
    }

    private void checkIndicators(SharedPreferences prefs,int start,String key) {
        ReaderStyle style=ReaderStyle.read(prefs);
        PageFlow[] reference=new PageFlow[1];
        await("count "+key,() -> {
            if (!pane.percent.getText().toString().contains(" из ")) return false;
            int width=pane.scroll.getWidth(),height=pane.scroll.getHeight();
            TextView tv=pane.text;
            int indent=Math.round(style.indent*activity.getResources().getDisplayMetrics().density);
            BookLayout layout=new BookLayout(fixture,null,width-tv.getPaddingLeft()-tv.getPaddingRight(),
                    height-tv.getPaddingTop()-tv.getPaddingBottom(),Math.round(tv.getTextSize()),indent);
            reference[0]=new PageFlow(fixture.text,0,tv,width,height,indent,layout,style.hyphenate);
            return true;
        });
        // Walk normal page turns independently of the reader and its sparse index.
        PageFlow flow=reference[0];
        int number=0,total=0;
        do {
            total++;
            if (flow.start()<=start) number=total;
        } while (flow.turn(1));
        String pageText=number+" из "+total;
        String expected=(style.progressMode==ReaderStyle.BOTH ?
                String.format(java.util.Locale.US,"%.2f%% · ",100.0*start/fixture.text.length()) : "")+pageText;
        test.waitForIdleSync();
        await("footer "+key,() -> {
            if (!pane.percent.getText().toString().equals(expected+" · "+fixture.time.book(start))
                    || prefs.getInt(POSITION,-1)!=start)
                throw new AssertionError("Position changed or wrong count "+pane.percent.getText()+" expected "+expected);
            ViewGroup footer=(ViewGroup)pane.percent.getParent().getParent();
            if (!(footer.getChildAt(0) instanceof TextClock) || ((TextClock)footer.getChildAt(0)).length()==0
                    || !footer.getChildAt(1).getContentDescription().toString().startsWith("Заряд батареи"))
                throw new AssertionError("Missing clock or charge");
            if (pane.percent.getLayout().getLineWidth(0)>pane.percent.getWidth()-pane.percent.getPaddingLeft()+2)
                throw new AssertionError("Clipped progress");
            if ("portrait".equals(key)) capture(report,pane,360,"INDICATORS");
            report.putString("count_"+key,"PAGE_COUNT_OK "+key+" "+pageText);
            return true;
        });
    }

    void check(File sample, Fb2 demoBook, android.os.Bundle result) throws Exception {
        report=result;
        fixture = demoBook;
        Context app = test.getTargetContext();
        File dir = new File(app.getFilesDir(), "demo");
        if (!dir.mkdirs() && !dir.isDirectory()) throw new AssertionError("Test directory");
        if (!sample.renameTo(new File(dir, "42.fb2"))) throw new AssertionError("Test fixture");
        SharedPreferences prefs = app.getSharedPreferences("legacy", Context.MODE_PRIVATE);
        String[] localNames={"Дорога к маяку\nАндрей Ветров","Письма из старого города\nЕлена Озёрная",
                "По ту сторону реки\nЛев Морев","Атлас ночного неба\nСофья Лунина"};
        for (int i=0;i<localNames.length;i++) {
            int id=43+i;
            try (java.io.InputStream in=new java.io.FileInputStream(new File(dir,"42.fb2"));
                 java.io.OutputStream out=new java.io.FileOutputStream(new File(dir,id+".fb2"))) {
                Api.copy(in,out,Api.BOOK_LIMIT);
            }
            prefs.edit().putString("demo_"+id+"_name",localNames[i]).apply();
        }
        int start = 1321;
        if (!prefs.edit().putString("scope","demo").putString("demo_42_name","Тихая бухта\nАнна Волина")
                .putBoolean("readerClock",true).putBoolean("readerBattery",true).putInt("readerProgress",ReaderStyle.BOTH)
                .putBoolean("pages",false).putBoolean("readerHint",true).putInt(POSITION,start).commit()) throw new AssertionError("Test state");
        Intent intent = new Intent(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        activity = (MainActivity)test.startActivitySync(intent);
        await("home", () -> page() instanceof ScrollView && loginView().other.performClick());
        await("downloaded shelf", () -> {
            ShelfView local=shelf("Скачанные книги",5);
            if (local==null) return false;
            capture(report,local,360,"LOCAL");
            return true;
        });
        selectFirst("library");
        await("initial offset", () -> {
            if (!(page() instanceof ReaderPane)) return false;
            pane = (ReaderPane)page();
            return !pane.isOpen() && pane.scroll.getScrollY() > 0 && visible(start);
        });
        test.waitForIdleSync();
        checkMatrix();
        checkIndicators(prefs,start,"portrait");
        await("center tap", () -> {
            y = pane.scroll.getScrollY();
            height = pane.scroll.getHeight();
            tap();
            if (!pane.isOpen()) throw new AssertionError("Menu not opened");
            return true;
        });
        test.waitForIdleSync();
        await("overlay", () -> {
            View next = find(pane, "К следующему фрагменту");
            if (next.getWidth() == 0) return false;
            if (height != pane.scroll.getHeight() || y != pane.scroll.getScrollY())
                throw new AssertionError("Overlay moved the viewport");
            return next.performClick();
        });
        await("new window", () -> pane.isOpen() && prefs.getInt(POSITION,0) == 9000);
        test.waitForIdleSync();
        await("backtrack", () -> {
            if (!pane.isOpen()) tap();
            View undo = find(pane, "Вернуться к прежнему месту");
            return undo.isEnabled() && undo.performClick();
        });
        await("restored", () -> prefs.getInt(POSITION,0) == start && visible(start) && !pane.isOpen());
        test.runOnMainSync(() -> activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE));
        await("landscape", () -> pane.getWidth() > pane.getHeight() && visible(start)
                && prefs.getInt(POSITION,0) == start);
        test.waitForIdleSync();
        checkIndicators(prefs,start,"landscape");
        await("back closes menu", () -> {
            tap();
            if (!pane.isOpen()) throw new AssertionError("Menu closed");
            activity.onBackPressed();
            if (pane.isOpen() || page() != pane) throw new AssertionError("Back skipped overlay");
            activity.onBackPressed();
            if (!(page() instanceof LinearLayout) || prefs.getInt(POSITION,0) != start)
                throw new AssertionError("Lost position or source list");
            return true;
        });
        checkPages(prefs, start);
    }

    private void gesture(float from, float to) {
        float width = pane.getWidth(), y = pane.getHeight() / 2f;
        long now = SystemClock.uptimeMillis();
        for (int step=0; step<3; step++) {
            int action = step==0 ? MotionEvent.ACTION_DOWN : step==1 ? MotionEvent.ACTION_MOVE : MotionEvent.ACTION_UP;
            MotionEvent event = MotionEvent.obtain(now,now+step*30,action,
                    width * (from + (to-from)*step/2f),y,0);
            pane.dispatchTouchEvent(event);
            event.recycle();
        }
    }

    private void checkPages(SharedPreferences prefs, int start) {
        prefs.edit().putBoolean("pages",true).putBoolean("volume",true).putBoolean("pageAnimation",true)
                .putInt("readerProgress",ReaderStyle.PAGES)
                .putBoolean("pageHint",true).putInt("font",40).apply();
        selectFirst("reopen paginated");
        await("first page", () -> {
            if (!(page() instanceof ReaderPane)) return false;
            pane = (ReaderPane)page();
            return pane.text.length() > 0 && pane.text.getHeight() > 0 && pane.scroll.getScrollY() == 0;
        });
        test.waitForIdleSync();
        checkIndicators(prefs,start,"large");
        prefs.edit().remove("readerClock").remove("readerBattery").remove("readerProgress").apply();
        await("page gestures", () -> {
            if (prefs.getInt(POSITION,-1) != start || !fixture.text.startsWith(unwrapped(pane),start))
                throw new AssertionError("Page did not start at anchor");
            if (pane.text.getHeight() > pane.scroll.getHeight()) throw new AssertionError("Partial last line");
            SwipeProbe.check(pane,prefs,POSITION,start);
            gesture(.9f,.9f);
            int next = prefs.getInt(POSITION,-1);
            if (next <= start) throw new AssertionError("Right tap");
            gesture(.15f,.85f);
            if (prefs.getInt(POSITION,-1) != start) throw new AssertionError("Right swipe");
            activity.onKeyDown(KeyEvent.KEYCODE_VOLUME_DOWN,new KeyEvent(0,KeyEvent.KEYCODE_VOLUME_DOWN));
            activity.onKeyUp(KeyEvent.KEYCODE_VOLUME_DOWN,new KeyEvent(1,KeyEvent.KEYCODE_VOLUME_DOWN));
            if (prefs.getInt(POSITION,-1) != next) throw new AssertionError("Volume");
            gesture(.1f,.1f);
            if (prefs.getInt(POSITION,-1) != start) throw new AssertionError("Left tap");
            tap();
            gesture(.8f,.2f);
            if (prefs.getInt(POSITION,-1) != start) throw new AssertionError("Swipe under menu");
            if (!pane.getKeepScreenOn() || activity.autoEnabled()) throw new AssertionError("Offline defaults");
            find(pane,"Следующая страница").performClick();
            if (!pane.isOpen() || !pane.turning() || prefs.getInt(POSITION,-1)!=next)
                throw new AssertionError("Forward under menu");
            find(pane,"Предыдущая страница").performClick();
            if (!pane.isOpen() || prefs.getInt(POSITION,-1)!=start) throw new AssertionError("Back under menu");
            pane.panels(false);
            return true;
        });
        await("100 page turns", () -> {
            StringBuilder sample = new StringBuilder();
            while (sample.length() < 50000) sample.append("Текст страницы 😀. Короткая строка. Длинная строка для проверки переноса.\n");
            String source = sample.toString();
            float density = activity.getResources().getDisplayMetrics().density;
            PageFlow flow = new PageFlow(source, 1, pane.text, (int)(320*density), (int)(400*density),
                    Math.round(20*density));
            int[] starts = new int[101];
            for (int i=0; i<100; i++) {
                starts[i] = flow.start();
                int end = flow.end();
                if (end <= flow.start() || Fb2Positions.isLowSurrogate(source.charAt(flow.start()))
                        || !source.startsWith(flow.displayed().toString(), flow.start()) || !flow.turn(1) || flow.start() != end)
                    throw new AssertionError("Gap or broken character on page " + i);
            }
            for (int i=99; i>=0; i--)
                if (!flow.turn(-1) || flow.start() != starts[i]) throw new AssertionError("Reverse page " + i);
            if (!flow.turn(-1) || flow.start()!=0 || !flow.turn(1) || flow.start()!=1)
                throw new AssertionError("Previous page before initial anchor");
            return true;
        });
        test.runOnMainSync(() -> activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT));
        await("portrait page", () -> pane.getWidth() < pane.getHeight() && prefs.getInt(POSITION,-1)==start
                && pane.text.length()>0 && fixture.text.startsWith(unwrapped(pane),start));
        test.waitForIdleSync();
        checkResize(prefs, start);
        checkNavigation(prefs, start);
        // Keep the real offline reader in the foreground past BookOrbit's minimum.
        SystemClock.sleep(11000);
        checkLogin(prefs);
        checkRelaunch(prefs);
        test.runOnMainSync(() -> activity.finish());
    }

    private void seek(SeekBar bar, boolean cancel, SharedPreferences prefs, int start) {
        long now = SystemClock.uptimeMillis();
        for (int step=0; step<3; step++) {
            int action = step==0 ? MotionEvent.ACTION_DOWN : step==1 ? MotionEvent.ACTION_MOVE
                    : cancel ? MotionEvent.ACTION_CANCEL : MotionEvent.ACTION_UP;
            MotionEvent event = MotionEvent.obtain(now,now+step*30,action,
                    bar.getWidth()*(step==0 ? .25f : .65f), bar.getHeight()/2f,0);
            bar.dispatchTouchEvent(event);
            event.recycle();
            if (step==1 && !pane.bookTime.getText().toString().equals("Книга "+fixture.time.book(bar.getProgress())))
                throw new AssertionError("Wrong time preview");
            if ((step < 2 || cancel) && (prefs.getInt(POSITION,-1)!=start || !pane.isOpen()))
                throw new AssertionError("Preview changed the book");
        }
    }

    private void readerCommand(String name) {
        await(name, () -> {
            if (!activity.hasWindowFocus()) return false;
            if (!pane.isOpen()) tap();
            View control = find(pane,name);
            return control != null && control.isEnabled() && control.performClick();
        });
        test.waitForIdleSync();
    }

    private void chooseRow(String fragment) {
        long end = SystemClock.uptimeMillis()+6000;
        while (SystemClock.uptimeMillis()<end) {
            AccessibilityNodeInfo window = test.getUiAutomation().getRootInActiveWindow();
            if (window != null) {
                for (AccessibilityNodeInfo node : window.findAccessibilityNodeInfosByText(fragment)) {
                    if (!"android.widget.TextView".contentEquals(node.getClassName())
                            && !"android.widget.CheckedTextView".contentEquals(node.getClassName())) continue;
                    android.graphics.Rect bounds = new android.graphics.Rect();
                    node.getBoundsInScreen(bounds);
                    if (bounds.isEmpty()) continue;
                    long now = SystemClock.uptimeMillis();
                    for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
                        MotionEvent e = MotionEvent.obtain(now,now,action,bounds.centerX(),bounds.centerY(),0);
                        e.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                        test.sendPointerSync(e);
                        e.recycle();
                    }
                    return;
                }
            }
            SystemClock.sleep(100);
        }
        throw new AssertionError("Missing row: " + fragment);
    }

    private void checkNavigation(SharedPreferences prefs, int start) {
        readerCommand("Закладки");
        dialogButton("Добавить здесь");
        dialogButton("Сохранить");
        String key = "demo_42_marks_" + fixture.revision;
        await("bookmark saved", () -> prefs.getStringSet(key,java.util.Collections.<String>emptySet())
                .contains(start + ":") && activity.hasWindowFocus());
        await("drag and cancel", () -> {
            SeekBar bar = (SeekBar)find(pane,"Переход по книге");
            if (bar.getWidth()==0) return false;
            String eta=pane.bookTime.getText().toString();
            seek(bar,true,prefs,start);
            if (!eta.contentEquals(pane.bookTime.getText())) throw new AssertionError("Cancelled time preview");
            if (bar.getProgress()!=start) throw new AssertionError("Slider did not reset");
            seek(bar,false,prefs,start);
            return true;
        });
        await("release slider", () -> !pane.isOpen() && prefs.getInt(POSITION,-1)>fixture.text.length()/2
                && prefs.getInt(key + "_return",-1)==start);
        test.waitForIdleSync();
        test.runOnMainSync(() -> activity.onBackPressed());
        selectFirst("reopen after seek");
        await("reopened at destination", () -> {
            if (!(page() instanceof ReaderPane)) return false;
            pane = (ReaderPane)page();
            return pane.text.length()>0 && prefs.getInt(POSITION,-1)>fixture.text.length()/2;
        });
        readerCommand("Вернуться к прежнему месту");
        await("persistent undo", () -> prefs.getInt(POSITION,-1)==start && !prefs.contains(key + "_return"));
        readerCommand("Оглавление");
        chooseRow("Глава 2");
        await("chapter jump", () -> prefs.getInt(POSITION,-1)==fixture.chapters.get(1).offset);
        readerCommand("Закладки");
        chooseRow("Глава 1");
        dialogButton("Перейти");
        await("bookmark jump", () -> prefs.getInt(POSITION,-1)==start);
        readerCommand("Поиск по книге");
        test.sendKeyDownUpSync(KeyEvent.KEYCODE_0);
        test.sendKeyDownUpSync(KeyEvent.KEYCODE_1);
        dialogButton("Найти");
        chooseRow("Глава 1");
        await("search jump", () -> {
            if (prefs.getInt(POSITION,-1)!=fixture.text.indexOf("01")) return false;
            CharSequence shown = pane.text.getText();
            return shown instanceof android.text.Spanned && ((android.text.Spanned)shown)
                    .getSpans(0,2,android.text.style.BackgroundColorSpan.class).length==1;
        });
        readerCommand("Вернуться к прежнему месту");
        await("undo search", () -> !pane.isOpen() && prefs.getInt(POSITION,-1)==start);
    }

    private void checkResize(SharedPreferences prefs, int start) {
        int[] previous = new int[2];
        await("shrink page", () -> {
            previous[0] = pane.getHeight();
            previous[1] = pane.text.length();
            ViewGroup.LayoutParams lp = pane.getLayoutParams();
            lp.height = previous[0] * 2 / 3;
            pane.setLayoutParams(lp);
            return true;
        });
        await("small viewport", () -> pane.getHeight()<previous[0] && pane.text.length()<previous[1]
                && prefs.getInt(POSITION,-1)==start);
        test.runOnMainSync(() -> {
            ViewGroup.LayoutParams lp = pane.getLayoutParams();
            lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
            pane.setLayoutParams(lp);
        });
        await("restore viewport", () -> pane.getHeight()==previous[0] && pane.text.length()==previous[1]
                && prefs.getInt(POSITION,-1)==start && pane.scroll.getScrollY()==0);
    }

    private LoginView loginView() {
        ViewGroup root=(ViewGroup)((ScrollView)page()).getChildAt(0);
        return (LoginView)root.getChildAt(0);
    }

    private void dialogButton(String title) {
        long end = SystemClock.uptimeMillis()+6000;
        while (SystemClock.uptimeMillis() < end) {
            AccessibilityNodeInfo window = test.getUiAutomation().getRootInActiveWindow();
            if (window != null) {
                for (AccessibilityNodeInfo node : window.findAccessibilityNodeInfosByText(title)) {
                    if (title.equalsIgnoreCase(String.valueOf(node.getText())) && node.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                        return;
                }
            }
            SystemClock.sleep(120);
        }
        throw new AssertionError("Missing dialog action: " + title);
    }

    private int visibleHeight() {
        android.graphics.Rect bounds = new android.graphics.Rect();
        activity.getWindow().getDecorView().getWindowVisibleDisplayFrame(bounds);
        return bounds.height();
    }

    private void selectFirst(String stage) {
        await(stage, () -> {
            if (!(page() instanceof ShelfView)) return false;
            GridView list=((ShelfView)page()).grid;
            return list.getChildCount()>0 && list.performItemClick(list.getChildAt(0),0,0);
        });
    }

    private ShelfView shelf(String title,int expected) {
        if (!(page() instanceof ShelfView)) return null;
        ShelfView v=(ShelfView)page();
        if (!title.contentEquals(v.title.getText()) || v.grid.getCount()!=expected || v.getWidth()==0) return null;
        return expected==0 || v.grid.getChildCount()>0 ? v : null;
    }

    private void checkHomeActions(ShelfView home) {
        int w=home.getWidth(),h=home.getHeight();
        float dp=home.getResources().getDisplayMetrics().density;
        String[] names={"Библиотеки","Скачанные","Выйти"};
        for (int[] size : new int[][]{{320,480},{480,320},{800,600},{600,960}}) {
            layout(home,Math.round(dp*size[0]),Math.round(dp*size[1]));
            GridView grid=home.grid;
            if (grid.getChildCount()!=3) throw new AssertionError("Missing destinations");
            for (int i=0;i<3;i++) {
                LinearLayout cell=(LinearLayout)grid.getChildAt(i);
                View icon=cell.getChildAt(0);
                TextView label=(TextView)cell.getChildAt(1);
                int top=icon.getTop(), bottom=cell.getHeight()-label.getBottom();
                if (Math.abs(top-bottom)>1 || top<6*dp || label.getTop()-icon.getBottom()<3*dp
                        || Math.abs(icon.getLeft()+icon.getRight()-cell.getWidth())>1
                        || !names[i].contentEquals(label.getText()) || label.getLayout().getEllipsisCount(0)!=0
                        || cell.getBottom()>grid.getHeight() || cell.getRight()>grid.getWidth()
                        || cell.getHeight()<48*dp || home.reading.getHeight()<=0)
                    throw new AssertionError(names[i]+" at "+size[0]+" margins "+top+"/"+bottom);
            }
        }
        layout(home,w,h);
    }

    private void tabletCatalog(ShelfView view) {
        int oldWidth=view.getWidth(), oldHeight=view.getHeight();
        float dp=view.getResources().getDisplayMetrics().density;
        int w=Math.round(800*dp),h=Math.round(600*dp);
        view.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
        view.layout(0,0,w,h);
        if (view.grid.getNumColumns()!=2 || view.grid.getChildCount()<4)
            throw new AssertionError("Expected tablet columns");
        capture(report,view,800,"CATALOG");
        view.measure(View.MeasureSpec.makeMeasureSpec(oldWidth,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(oldHeight,View.MeasureSpec.EXACTLY));
        view.layout(0,0,oldWidth,oldHeight);
    }

    private boolean hasText(View node,String value) {
        if (node instanceof TextView && value.contentEquals(((TextView)node).getText())) return true;
        if (node instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)node;
            for (int i=0;i<group.getChildCount();i++) if (hasText(group.getChildAt(i),value)) return true;
        }
        return false;
    }

    private void checkAppTools(SharedPreferences prefs) {
        int bookTheme=ReaderStyle.read(prefs).theme;
        await("app theme", () -> find(page(),"Тема приложения").performClick());
        chooseRow("Тёмная");
        await("dark home", () -> {
            ShelfView home=shelf("Главное меню",3);
            if (home==null || !home.colors.dark || home.reading.getChildCount()==0) return false;
            if (ReaderStyle.read(prefs).theme!=bookTheme) throw new AssertionError("Reader theme changed");
            capture(report,home,360,"DARK");
            return find(home,"Статистика чтения").performClick();
        });
        await("reading statistics", () -> {
            if (!(page() instanceof StatsView)) return false;
            StatsView view=(StatsView)page();
            if (!view.loaded || view.getWidth()==0 || view.isLayoutRequested()) return false;
            if (!view.colors.dark || !hasText(view,"2 ч 20 мин") || !hasText(view,"12"))
                throw new AssertionError("Wrong weekly totals");
            capture(report,view,360,"STATS");
            find(view,"30 дней").performClick();
            if (!hasText(view,"3 ч 20 мин")) throw new AssertionError("Monthly total");
            find(view,"365 дней").performClick();
            if (!hasText(view,"3 ч 50 мин")) throw new AssertionError("Yearly total");
            activity.onBackPressed();
            return true;
        });
        await("restore theme", () -> {
            ShelfView home=shelf("Главное меню",3);
            return home!=null && home.getWidth()>0 && find(home,"Тема приложения").performClick();
        });
        chooseRow("Светлая");
        await("light home", () -> {
            ShelfView home=shelf("Главное меню",3);
            return home!=null && !home.colors.dark && home.grid.getChildCount()==3;
        });
    }

    private void browseShelves() {
        await("server libraries", () -> {
            ShelfView libraries=shelf("Библиотеки",6);
            if (libraries==null) return false;
            if (libraries.grid.getNumColumns()!=1) throw new AssertionError("Phone columns");
            capture(report,libraries,360,"SHELVES");
            return true;
        });
        selectFirst("select library");
        await("catalog page one", () -> {
            ShelfView first=shelf("Домашняя библиотека",50);
            if (first==null) return false;
            tabletCatalog(first);
            first.grid.setSelection(17);
            return true;
        });
        int[] row={0};
        await("scrolled catalog", () -> {
            ShelfView first=shelf("Домашняя библиотека",50);
            if (first==null || first.grid.getFirstVisiblePosition()<1) return false;
            row[0]=first.grid.getFirstVisiblePosition();
            return find(first,"Скачанные").performClick();
        });
        await("back from downloads", () -> {
            if (shelf("Скачанные книги",0)==null) return false;
            activity.onBackPressed();
            return true;
        });
        await("catalog kept scroll", () -> {
            ShelfView first=shelf("Домашняя библиотека",50);
            if (first==null || first.grid.getFirstVisiblePosition()!=row[0]) return false;
            return find(first,"Следующая страница каталога").performClick();
        });
        ShelfView[] second=new ShelfView[1];
        await("catalog page two", () -> {
            second[0]=shelf("Домашняя библиотека",1);
            return second[0]!=null && find(second[0],"Скачанные").performClick();
        });
        await("empty downloads", () -> {
            if (shelf("Скачанные книги",0)==null) return false;
            activity.onBackPressed();
            if (page()!=second[0]) throw new AssertionError("Lost catalog page");
            return true;
        });
        await("return to first page", () -> find(second[0],"Предыдущая страница каталога").performClick());
        await("catalog loaded again", () -> shelf("Домашняя библиотека",50)!=null);
        selectFirst("open demo book");
    }

    private void checkRelaunch(SharedPreferences prefs) {
        Context app=test.getTargetContext();
        String scope=prefs.getString("scope","");
        String key=scope+"_42_offset";
        int start=prefs.getInt(key,-1);
        if (start<1) throw new AssertionError("Expected synchronized position before relaunch");
        test.runOnMainSync(() -> activity.finish());
        test.waitForIdleSync();
        activity=(MainActivity)test.startActivitySync(new Intent(app,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        await("restore signed in home", () -> {
            ShelfView menu=shelf("Главное меню",3);
            if (menu==null || menu.grid.getChildCount()<3 || menu.reading.getChildCount()==0) return false;
            return menu.grid.performItemClick(menu.grid.getChildAt(1),1,1);
        });
        await("cached books signed in", () -> shelf("Скачанные книги",1)!=null);
        selectFirst("open downloaded FB2");
        await("cached automatic session", () -> {
            if (!(page() instanceof ReaderPane)) return false;
            pane=(ReaderPane)page();
            return pane.text.length()>0 && activity.syncingBook() && prefs.getInt(key,-1)==start;
        });
        test.waitForIdleSync();
        readerCommand("Синхронизация");
        dialogButton("3 с");
        dialogButton("Закрыть");
        await("sync settings only", () -> {
            if (!activity.hasWindowFocus() || prefs.getInt(scope+"_syncDelay",0)!=3) return false;
            if (!activity.syncingBook() || !pane.isOpen()) throw new AssertionError("Lost automatic session");
            return find(pane,"Следующая страница").performClick();
        });
        int next=prefs.getInt(key,-1);
        if (next<=start) throw new AssertionError("Did not advance in downloaded book");
        SystemClock.sleep(3900);
        try {
            int remote=fixture.positions.resolve(Api.restore(app).progress(42).getString("cfi"),fixture.text);
            if (remote!=next) throw new AssertionError("Download progress was not sent "+remote+" vs "+next);
        } catch (Exception ex) { throw new AssertionError(ex); }
        test.runOnMainSync(() -> {
            activity.onBackPressed();
            activity.onBackPressed();
        });
        await("back to downloads", () -> shelf("Скачанные книги",1)!=null);
        test.runOnMainSync(() -> activity.onBackPressed());
        await("logout action", () -> {
            ShelfView menu=shelf("Главное меню",3);
            return menu!=null && menu.grid.getChildCount()==3 && menu.grid.performItemClick(menu.grid.getChildAt(2),2,2);
        });
        dialogButton("Выйти");
        await("explicit logout", () -> page() instanceof ScrollView && !prefs.contains("scope"));
        if (Api.restore(app)!=null) throw new AssertionError("Still signed in");
    }

    private void checkLogin(SharedPreferences prefs) {
        await("leave reader", () -> {
            activity.onBackPressed();
            if (activity.getWindow().getAttributes().screenBrightness != -1f)
                throw new AssertionError("Window brightness leaked");
            activity.onBackPressed();
            return page() instanceof ScrollView && loginView()!=null;
        });
        test.waitForIdleSync();
        Context app = test.getTargetContext();
        SessionQueue offline = new SessionQueue(app, "demo", null);
        if (offline.count() == 0 || new SessionQueue(app, "other", null).count() != 0)
            throw new AssertionError("Session missing or leaked across profiles");
        SharedPreferences batch=app.getSharedPreferences("sessions_demo",Context.MODE_PRIVATE);
        boolean captured=false;
        for (java.util.Map.Entry<String,?> entry:batch.getAll().entrySet()) {
            ReadingSession.Snapshot saved=ReadingSession.Snapshot.decode(entry.getKey(),(String)entry.getValue());
            if (saved.fileId!=42) continue;
            if (saved.endProgress==null || saved.progressDelta==null)
                throw new AssertionError("Missing reader progress");
            double expected=100.0*prefs.getInt(POSITION,-1)/fixture.text.length();
            // The final session opened beyond halfway, then used undo, TOC and search.
            if (Math.abs(saved.endProgress-expected)<0.0001 && saved.progressDelta<0
                    && saved.endProgress-saved.progressDelta>50) captured=true;
        }
        if (!captured) throw new AssertionError("Reader session does not match the saved position");
        final int[] full = new int[1];
        final EditText[] password = new EditText[1];
        await("login fields", () -> {
            if (!activity.hasWindowFocus() || page().getHeight() == 0) return false;
            LoginView form=loginView();
            full[0] = visibleHeight();
            form.server.setText("");
            form.testHttps.performClick();
            if (form.server.getError()==null) throw new AssertionError("Empty server");
            form.server.setText("http://10.0.2.2:18097");
            form.enter.performClick();
            if (form.username.getError()==null) throw new AssertionError("Missing username");
            form.username.setText("demo");
            form.enter.performClick();
            if (form.password.getError()==null) throw new AssertionError("Missing password");
            password[0]=form.password;
            password[0].setText("demo");
            password[0].setSelection(2);
            form.eye.performClick();
            if (form.password.getTransformationMethod()!=null || form.password.getSelectionEnd()!=2)
                throw new AssertionError("Show password");
            form.eye.performClick();
            if (!(form.password.getTransformationMethod() instanceof android.text.method.PasswordTransformationMethod)
                    || !form.password.getText().toString().equals("demo") || form.password.getSelectionEnd()!=2)
                throw new AssertionError("Hide password");
            return password[0].requestFocus();
        });
        test.waitForIdleSync();
        await("show keyboard", () -> ((InputMethodManager)activity.getSystemService(Context.INPUT_METHOD_SERVICE))
                .showSoftInput(password[0],0));
        await("keyboard actually visible", () -> full[0]-visibleHeight() > 100);
        await("login with IME", () -> {
            if (!password[0].getGlobalVisibleRect(new android.graphics.Rect())) return false;
            password[0].onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
            return true;
        });
        dialogButton("Продолжить");
        await("login returned full height", () -> page() instanceof LinearLayout && visibleHeight() >= full[0]-2
                && !(activity.getCurrentFocus() instanceof EditText));
        if (offline.count() == 0) throw new AssertionError("Login flushed another profile");
        await("continue reading", () -> {
            ShelfView menu=shelf("Главное меню",3);
            if (menu==null || menu.reading.getCount()!=2 || menu.reading.getChildCount()<1) return false;
            if (!String.valueOf(menu.reading.getChildAt(0).getContentDescription()).contains("37,5"))
                throw new AssertionError("Missing server progress");
            checkHomeActions(menu);
            capture(report,menu,360,"HOME");
            return true;
        });
        checkAppTools(prefs);
        selectFirst("main libraries");
        browseShelves();
        await("reader after login", () -> {
            if (!(page() instanceof ReaderPane)) return false;
            pane = (ReaderPane)page();
            int[] screen = new int[2];
            pane.getLocationOnScreen(screen);
            return pane.getHeight() >= full[0]-2 && screen[1]==0 && pane.scroll.getScrollY()==0
                    && pane.text.length()>0 && !(activity.getCurrentFocus() instanceof EditText);
        });
        test.waitForIdleSync();
        await("open settings", () -> {
            String key=prefs.getString("scope","")+"_autoPage";
            if (!activity.autoEnabled()) throw new AssertionError("Automatic position default");
            prefs.edit().putBoolean(key,false).apply();
            if (!activity.autoEnabled() || !activity.syncingBook()) throw new AssertionError("Stale opt out");
            prefs.edit().remove(key).apply();
            tap();
            return find(pane,"Оформление").performClick();
        });
        dialogButton("Экран");
        dialogButton("Ночь");
        dialogButton("Яркость жестом вдоль левого края");
        dialogButton("Не выключать экран при чтении");
        dialogButton("Применить");
        await("applied reader settings", () -> {
            if (!(page() instanceof ReaderPane) || page()==pane || !prefs.getBoolean("edge",false)) return false;
            ReaderPane updated = (ReaderPane)page();
            if (updated.text.length()==0) return false;
            if (AppColors.of(activity).dark) throw new AssertionError("Book changed app colors");
            if (updated.getKeepScreenOn()) throw new AssertionError("Screen option ignored");
            if (updated.text.getCurrentTextColor()!=0xffd8d8d8
                    || !updated.text.getText().toString().equals(pane.text.getText().toString()))
                throw new AssertionError("Theme or current page");
            pane = updated;
            return true;
        });
        await("edge brightness", () -> {
            String before = pane.text.getText().toString();
            ReaderStyle.light(activity.getWindow(),40);
            edgeDrag(.85f,.75f,.70f,false,55);
            edgeDrag(.32f,.22f,.17f,false,70);
            edgeDrag(.15f,.25f,.30f,false,55);
            edgeDrag(.82f,.42f,.42f,true,55);
            edgeDrag(.91f,.20f,.30f,false,90);
            if (activity.getWindow().getAttributes().screenBrightness <= 0
                    || !before.equals(pane.text.getText().toString())) throw new AssertionError("Unexpected page turn");
            activity.onBackPressed();
            if (activity.getWindow().getAttributes().screenBrightness != -1f)
                throw new AssertionError("Reader brightness was not reset");
            return true;
        });
    }

    private void edgeDrag(float start,float middle,float end,boolean cancel,int expected) {
        long now=SystemClock.uptimeMillis();
        int i=0;
        for (float y : new float[]{start,middle,end}) {
            int action=i==0 ? MotionEvent.ACTION_DOWN : i==1 ? MotionEvent.ACTION_MOVE :
                    cancel ? MotionEvent.ACTION_CANCEL : MotionEvent.ACTION_UP;
            MotionEvent event=MotionEvent.obtain(now,now+30*i++,action,12f,pane.scroll.getHeight()*y,0);
            pane.dispatchTouchEvent(event);
            event.recycle();
        }
        int actual=Math.round(activity.getWindow().getAttributes().screenBrightness*100);
        if (actual!=expected || activity.getSharedPreferences("legacy",Context.MODE_PRIVATE)
                .getInt("brightness",-1)!=expected) throw new AssertionError("Edge light "+actual+" vs "+expected);
    }
}
