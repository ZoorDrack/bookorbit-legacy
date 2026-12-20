package org.bookorbitlegacy;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.BatteryManager;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

/** Optional device indicators occupy a single line, independent of the reading position. */
final class ReaderFooter {
    final LinearLayout row;
    final TextView chapter,progress;
    private final float density;

    ReaderFooter(Context context,ReaderStyle style) {
        int muted=style.theme==ReaderStyle.NIGHT ? 0xffbdb8ae : 0xff635e54;
        density=context.getResources().getDisplayMetrics().density;
        row=new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBaselineAligned(false);
        int margin=dp(style.margin);
        row.setPadding(margin,0,margin,dp(6));
        if (style.status && style.showClock) {
            TextClock clock=new TextClock(context);
            clock.setFormat24Hour("HH:mm");
            clock.setFormat12Hour("h:mm a");
            clock.setTextSize(12);
            clock.setTextColor(muted);
            clock.setSingleLine(true);
            clock.setPadding(0,0,dp(10),0);
            row.addView(clock);
        }
        if (style.status && style.showBattery) row.addView(new Battery(context,muted));

        LinearLayout info=new LinearLayout(context);
        info.setBaselineAligned(false);
        info.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(info,new LinearLayout.LayoutParams(0,-2,1));
        chapter=new TextView(context);
        chapter.setTextColor(muted);
        chapter.setTextSize(12);
        chapter.setSingleLine(true);
        chapter.setEllipsize(TextUtils.TruncateAt.END);
        info.addView(chapter,new LinearLayout.LayoutParams(0,-2,1));
        progress=progressLabel(context,12,muted);
        progress.setPadding(dp(8),0,0,0);
        info.addView(progress);
        row.setVisibility(style.status ? LinearLayout.VISIBLE : LinearLayout.GONE);
    }

    private int dp(int d) { return Math.round(d*density); }

    static TextView progressLabel(Context context,int size,int color) {
        TextView label=new ProgressLabel(context);
        label.setTextSize(size);
        label.setTextColor(color);
        label.setSingleLine(true);
        return label;
    }

    // Keep the footer height stable as the current number grows. A second line
    // would change the viewport and start another pagination pass.
    private static final class ProgressLabel extends TextView {
        ProgressLabel(Context context) { super(context); }

        @Override protected void onMeasure(int widthSpec,int heightSpec) {
            float scale=1;
            if (MeasureSpec.getMode(widthSpec)!=MeasureSpec.UNSPECIFIED && length()>0) {
                int available=MeasureSpec.getSize(widthSpec)-getPaddingLeft()-getPaddingRight();
                float natural=getPaint().measureText(getText().toString())/getTextScaleX();
                if (available>1 && natural>available-1) scale=(available-1)/natural;
            }
            if (Math.abs(getTextScaleX()-scale)>.001f) setTextScaleX(scale);
            super.onMeasure(widthSpec,heightSpec);
        }
    }

    static int batteryPercent(int level,int scale) {
        if (level<0 || scale<=0 || level>scale) return -1;
        return (int)((100L*level+scale/2)/scale);
    }

    private final class Battery extends TextView {
        private final Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final BroadcastReceiver receiver=new BroadcastReceiver() {
            @Override public void onReceive(Context context,Intent state) {
                update(state);
            }
        };
        private int percent=-1;

        Battery(Context context,int color) {
            super(context);
            ink.setColor(color);
            setTextSize(12);
            setTextColor(color);
            setSingleLine(true);
            setPadding(dp(19),0,dp(10),0);
            setText("—");
            setContentDescription("Заряд батареи неизвестен");
        }

        private void update(Intent state) {
            int value=batteryPercent(state.getIntExtra(BatteryManager.EXTRA_LEVEL,-1),
                    state.getIntExtra(BatteryManager.EXTRA_SCALE,-1));
            if (!state.getBooleanExtra(BatteryManager.EXTRA_PRESENT,true)) value=-1;
            if (percent==value) return;
            percent=value;
            setText(value<0 ? "—" : value+"%");
            setContentDescription(value<0 ? "Заряд батареи неизвестен" : "Заряд батареи "+value+"%");
            invalidate();
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            Intent state=getContext().registerReceiver(receiver,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (state!=null) update(state);
        }

        @Override protected void onDetachedFromWindow() {
            getContext().unregisterReceiver(receiver);
            super.onDetachedFromWindow();
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float y=getHeight()/2f, left=dp(1), right=dp(14);
            ink.setStyle(Paint.Style.STROKE);
            ink.setStrokeWidth(dp(1));
            canvas.drawRect(left,y-dp(4),right,y+dp(4),ink);
            ink.setStyle(Paint.Style.FILL);
            canvas.drawRect(right,y-dp(2),dp(16),y+dp(2),ink);
            if (percent>0) canvas.drawRect(dp(3),y-dp(2),dp(3)+dp(9)*percent/100f,y+dp(2),ink);
        }
    }
}
