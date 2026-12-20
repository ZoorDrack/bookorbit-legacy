package org.bookorbitlegacy;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.provider.Settings;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.LeadingMarginSpan;
import android.view.Window;
import android.view.WindowManager;
import android.widget.TextView;

/** Display preferences never modify the book text or its UTF-16 offsets. */
final class ReaderStyle {
    static final int PAPER = 0, DAY = 1, NIGHT = 2;
    static final int PERCENT = 0, PAGES = 1, BOTH = 2;
    static final int DEFAULT_INDENT = 24;
    int theme = PAPER, font = 22, spacing = 125, margin = 18, vertical = 12, indent = DEFAULT_INDENT;
    boolean hyphenate = true, justify = true, keepAwake = true, animate = true;
    int brightness = -1;
    boolean sans, edge, status = true, paged = true, mirror, volume;

    boolean showFooterTime = true, showMenuTime = true;
    boolean showClock, showBattery;
    int progressMode = PERCENT;

    String progressLabel(String percent,String pages) {
        if (progressMode==PERCENT || pages.isEmpty()) return percent;
        return progressMode==PAGES ? pages : percent+" · "+pages;
    }

    static ReaderStyle read(SharedPreferences prefs) {
        ReaderStyle s = new ReaderStyle();
        s.theme = prefs.getInt("theme", prefs.getBoolean("night", false) ? NIGHT : PAPER);
        s.font = prefs.getInt("font", s.font);
        s.spacing = prefs.getInt("spacing", s.spacing);
        s.margin = prefs.getInt("margin", s.margin);
        s.vertical = prefs.getInt("vertical", s.vertical);
        s.indent = prefs.getInt("indent", DEFAULT_INDENT);
        // Old builds wrote zero even when the user only changed the theme.
        if (s.indent == 0 && !prefs.contains("justify")) s.indent = DEFAULT_INDENT;
        s.hyphenate = prefs.getBoolean("hyphenate", true);
        s.justify = prefs.getBoolean("justify", true);
        s.brightness = prefs.getInt("brightness", -1);
        s.sans = prefs.getBoolean("sans", false);
        s.edge = prefs.getBoolean("edge", false);
        s.status = prefs.getBoolean("readerStatus", true);
        s.showClock = prefs.getBoolean("readerClock", false);
        s.showBattery = prefs.getBoolean("readerBattery", false);
        int mode = prefs.getInt("readerProgress", PERCENT);
        s.progressMode = mode==PAGES || mode==BOTH ? mode : PERCENT;
        // The single preference in 0.0.20 controlled both places.
        s.showMenuTime = prefs.getBoolean("remainingTime", true);
        s.showFooterTime = prefs.getBoolean("footerTime", s.showMenuTime);
        s.paged = prefs.getBoolean("pages", true);
        s.mirror = prefs.getBoolean("mirror", false);
        s.keepAwake = prefs.getBoolean("keepAwake", true);
        s.animate = prefs.getBoolean("pageAnimation", true);
        s.volume = prefs.getBoolean("volume", false);
        return s;
    }

    void save(SharedPreferences prefs) {
        prefs.edit().putBoolean("hyphenate", hyphenate).putInt("theme", theme).putInt("font", font).putInt("spacing", spacing)
                .putInt("margin", margin).putInt("vertical", vertical).putInt("indent", indent).putBoolean("justify", justify)
                .putInt("brightness", brightness).putBoolean("sans", sans).putBoolean("edge", edge)
                .putBoolean("remainingTime", showMenuTime).putBoolean("footerTime", showFooterTime)
                .putBoolean("readerStatus", status).putBoolean("pages", paged)
                .putBoolean("readerClock", showClock).putBoolean("readerBattery", showBattery)
                .putInt("readerProgress", progressMode)
                .putBoolean("keepAwake", keepAwake).putBoolean("pageAnimation", animate)
                .putBoolean("mirror", mirror).putBoolean("volume", volume).apply();
    }

    int paper() { return theme == NIGHT ? 0xff171717 : theme == DAY ? 0xffffffff : 0xfff6f2e8; }
    int ink() { return theme == NIGHT ? 0xffd8d8d8 : theme == DAY ? 0xff171d20 : 0xff251f19; }

    void applyText(TextView view) {
        float density = view.getResources().getDisplayMetrics().density;
        int x = Math.round(margin * density), y = Math.round(vertical * density);
        view.setTextColor(ink());
        view.setTextSize(font);
        view.setTypeface(sans ? Typeface.SANS_SERIF : Typeface.SERIF);
        view.setLineSpacing(0, spacing / 100f);
        view.setPadding(x, y, x, y);
    }

    static CharSequence format(String source, int from, int to, int indentPx) {
        String slice = source.substring(from, to);
        if (indentPx == 0 || slice.isEmpty()) return slice;
        int start = 0;
        if (from != 0 && source.charAt(from-1) != '\n') {
            start = slice.indexOf('\n') + 1;
            if (start == 0 || start == slice.length()) return slice;
        }
        SpannableString styled = new SpannableString(slice);
        styled.setSpan(new LeadingMarginSpan.Standard(indentPx, 0), start, slice.length(), Spanned.SPAN_PARAGRAPH);
        limitIndent(styled);
        return styled;
    }

    // KitKat StaticLayout starts its per-paragraph countdown at mLineCount+1,
    // yet Layout draws the first-line inset only once per paragraph. A zero-width
    // span rooted at offset zero resets that countdown to 1 without shifting text.
    static void limitIndent(SpannableString text) {
        if (android.os.Build.VERSION.SDK_INT==19 && text.length()>0)
            text.setSpan(new FirstLineLimit(),0,text.length(),Spanned.SPAN_PARAGRAPH);
    }

    private static final class FirstLineLimit implements LeadingMarginSpan.LeadingMarginSpan2 {
        @Override public int getLeadingMarginLineCount() { return 1; }
        @Override public int getLeadingMargin(boolean first) { return 0; }
        @Override public void drawLeadingMargin(android.graphics.Canvas canvas, android.graphics.Paint paint,
                int x,int dir,int top,int baseline,int bottom,CharSequence text,int start,int end,
                boolean first,android.text.Layout layout) { }
    }

    static int limitLight(int value) { return Math.max(5, Math.min(100, value)); }

    static int systemLight(Context context) {
        try {
            int value = Settings.System.getInt(context.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128);
            return limitLight(Math.round(value * 100f / 255));
        } catch (SecurityException unavailable) {
            return 50;
        }
    }

    static void light(Window window, int value) {
        WindowManager.LayoutParams params = window.getAttributes();
        float light = value < 0 ? WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE : limitLight(value) / 100f;
        if (params.screenBrightness == light) return;
        params.screenBrightness = light;
        window.setAttributes(params);
    }
}
