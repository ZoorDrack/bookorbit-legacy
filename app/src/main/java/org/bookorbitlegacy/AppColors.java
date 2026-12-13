package org.bookorbitlegacy;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.Configuration;

/** Chrome outside the reader. ReaderStyle owns the book, its controls and its dialogs. */
final class AppColors {
    static final int SYSTEM=0, LIGHT=1, DARK=2;
    static final String KEY="applicationTheme";
    private static final AppColors DAY=new AppColors(false), NIGHT=new AppColors(true);
    final boolean dark;
    final int paper,card,ink,muted,accent,pressed,border,track,field,outline;

    private AppColors(boolean dark) {
        this.dark=dark;
        paper=dark ? 0xff101b20 : 0xfff6f3eb;
        card=dark ? 0xff1b2b30 : 0xfffffefa;
        ink=dark ? 0xfff1f3eb : 0xff13363a;
        muted=dark ? 0xffb0c5c6 : 0xff526967;
        accent=dark ? 0xff81dfca : 0xff08645f;
        pressed=dark ? 0xff284740 : 0xffdaeee7;
        border=dark ? 0xff33464a : 0xffe6e2d9;
        track=dark ? 0xff375051 : 0xffdeebe5;
        field=dark ? 0xff112125 : 0xfffafbf8;
        outline=dark ? 0xff50686b : 0xffcbd6d1;
    }

    static int choice(Context context) {
        return context.getSharedPreferences("legacy",Context.MODE_PRIVATE).getInt(KEY,SYSTEM);
    }

    static AppColors resolve(int choice,int uiMode) {
        boolean night=(uiMode & Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
        return choice==DARK || (choice==SYSTEM && night) ? NIGHT : DAY;
    }

    static AppColors of(Context context) {
        return resolve(choice(context),context.getResources().getConfiguration().uiMode);
    }

    int dialog() { return dark ? AlertDialog.THEME_HOLO_DARK : AlertDialog.THEME_HOLO_LIGHT; }
}
