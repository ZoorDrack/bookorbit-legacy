package org.bookorbitlegacy;

import android.content.Context;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;

/** Modal reading surface. The original ScrollView stays at its current position. */
final class NoteSheet extends FrameLayout {
    private final View paper;
    private final LinearLayout panel;
    private final ScrollView scroller;
    private final TextView body, handle;
    private final float markerFraction;
    private boolean expanded;
    private int anchor = -1;

    NoteSheet(Context context, ReaderStyle style, View paper, int markerBottom,
              String label, String value, Runnable close) {
        super(context);
        this.paper = paper;
        markerFraction = (float)markerBottom / Math.max(1,paper.getHeight());
        setBackgroundColor(0x55000000);
        setOnClickListener(v -> close.run());
        setContentDescription("Закрыть сноску");
        setFocusableInTouchMode(true);
        panel = new LinearLayout(context) {
            @Override protected void onMeasure(int w, int h) {
                int limit = expanded ? MeasureSpec.getSize(h)-dp(24) : MeasureSpec.getSize(h)/2;
                super.onMeasure(w, MeasureSpec.makeMeasureSpec(Math.max(1,limit),MeasureSpec.AT_MOST));
            }
        };
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(style.paper());
        panel.setClickable(true);
        addView(panel, new LayoutParams(-1,-2,Gravity.BOTTOM));
        LinearLayout header = new LinearLayout(context);
        header.setBackgroundColor(style.theme==ReaderStyle.NIGHT ? 0xff242828 : 0xff203c38);
        header.setGravity(Gravity.CENTER_VERTICAL);
        handle = new TextView(context) {
            private float down;
            @Override public boolean onTouchEvent(MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN: down = e.getRawY(); break;
                    case MotionEvent.ACTION_UP:
                        float delta = e.getRawY()-down;
                        if (delta > dp(32)) close.run();
                        else if (delta < -dp(32)) expand(true);
                        else if (Math.abs(delta)<dp(10)) performClick();
                        break;
                    default: break;
                }
                return true;
            }
        };
        handle.setText(label.isEmpty() ? "Сноска" : "Сноска " + label);
        handle.setGravity(Gravity.CENTER_VERTICAL);
        handle.setPadding(dp(16),0,dp(8),0);
        handle.setTextColor(0xffefc480);
        handle.setTextSize(17);
        handle.setTypeface(Typeface.DEFAULT_BOLD);
        handle.setSingleLine(true);
        handle.setEllipsize(TextUtils.TruncateAt.END);
        handle.setContentDescription("Развернуть сноску");
        handle.setFocusable(true);
        handle.setOnClickListener(v -> expand(!expanded));
        header.addView(handle,new LinearLayout.LayoutParams(0,-1,1));
        Button dismiss = new Button(context);
        dismiss.setAllCaps(false);
        dismiss.setText("Закрыть");
        dismiss.setTextSize(15);
        dismiss.setTextColor(0xfffcf6e8);
        dismiss.setBackgroundColor(0x14ffffff);
        dismiss.setPadding(dp(16),0,dp(16),0);
        dismiss.setContentDescription("Закрыть примечание");
        dismiss.setOnClickListener(v -> close.run());
        header.addView(dismiss,new LinearLayout.LayoutParams(-2,-1));
        panel.addView(header,new LinearLayout.LayoutParams(-1,dp(48)));
        scroller = new ScrollView(context);
        scroller.setContentDescription("Текст сноски");
        body = new TextView(context);
        style.applyText(body);
        body.setText(ReaderStyle.format(value,0,value.length(),dp(style.indent)));
        scroller.addView(body,new ScrollView.LayoutParams(-1,-2));
        panel.addView(scroller,new LinearLayout.LayoutParams(-1,-2));
    }

    private int dp(int n) { return Math.round(n*getResources().getDisplayMetrics().density); }

    private void expand(boolean value) {
        expanded = value;
        handle.setContentDescription(value ? "Свернуть сноску" : "Развернуть сноску");
        panel.requestLayout();
    }

    @Override protected void onMeasure(int width, int height) {
        // Preserve the first visible character, not the old pixel offset after reflow.
        Layout old = body.getLayout();
        if (anchor < 0 && old != null && getWidth() > 0 && getWidth() != MeasureSpec.getSize(width)) {
            int y = Math.max(0, scroller.getScrollY()-body.getTotalPaddingTop());
            anchor = old.getLineStart(old.getLineForVertical(y));
        }
        super.onMeasure(width,height);
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed,left,top,right,bottom);
        if (anchor >= 0 && body.getLayout() != null) {
            Layout layout = body.getLayout();
            int y = anchor == 0 ? 0 : layout.getLineTop(layout.getLineForOffset(anchor))+body.getTotalPaddingTop();
            scroller.scrollTo(0,y);
            anchor = -1;
        }
        // Lift the paper temporarily if the marker would be covered. No text reflow or scroll.
        paper.setTranslationY(expanded ? 0 : Math.min(0, panel.getTop()-dp(6)-markerFraction*getHeight()));
    }
}
