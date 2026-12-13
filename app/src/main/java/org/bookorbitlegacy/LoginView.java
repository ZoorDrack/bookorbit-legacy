package org.bookorbitlegacy;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.InputType;
import android.text.method.PasswordTransformationMethod;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;

/** The same form stays mounted during rotation, split-screen and keyboard resize. */
final class LoginView extends ViewGroup {
    final AppColors colors;
    private static final int MATCH=LayoutParams.MATCH_PARENT, WRAP=LayoutParams.WRAP_CONTENT;
    private final LoginLandscape lake;
    private final LinearLayout brand, panel, card;
    final EditText server, username, password;
    final Button enter, testHttps, other;
    final ImageButton eye, theme;
    private int panelX, panelY, brandX, brandY;
    private boolean revealed;

    LoginView(Context context,String address,String user,boolean connected,String status) {
        super(context);
        colors=AppColors.of(context);
        setBackgroundColor(colors.paper);
        setFocusableInTouchMode(true);
        lake=new LoginLandscape(context);
        addView(lake);
        brand=new LinearLayout(context);
        brand.setGravity(Gravity.CENTER_VERTICAL);
        ImageView mark=new ImageView(context);
        mark.setImageResource(context.getApplicationInfo().icon);
        mark.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        brand.addView(mark,dp(54),dp(54));
        LinearLayout wordmark=column();
        wordmark.setPadding(dp(10),0,0,0);
        wordmark.addView(title("BookOrbit",27,0xfffffaec));
        TextView edition=label("L E G A C Y",11,0xffffd78d);
        edition.setTypeface(Typeface.DEFAULT_BOLD);
        edition.setPadding(dp(2),dp(1),0,0);
        wordmark.addView(edition);
        brand.addView(wordmark,WRAP,WRAP);
        theme=new ImageButton(context);
        theme.setContentDescription("Тема приложения");
        theme.setBackground(highlight());
        theme.setImageDrawable(new LoginSymbol(LoginSymbol.THEME,dp(22),Color.WHITE));
        brand.addView(theme,dp(48),dp(48));
        addView(brand);

        panel=column();
        panel.setGravity(Gravity.CENTER_HORIZONTAL);
        addView(panel);
        card=column();
        card.setBackground(box(colors.card,colors.border,20));
        card.setPadding(dp(20),dp(20),dp(20),dp(20));
        panel.addView(card,MATCH,WRAP);
        card.addView(title("Вход в библиотеку",23,colors.ink));

        LinearLayout caption=new LinearLayout(context);
        caption.setGravity(Gravity.CENTER_VERTICAL);
        TextView host=label("Сервер",14,colors.ink);
        caption.addView(host,new LinearLayout.LayoutParams(0,WRAP,1));
        testHttps=action("Проверить HTTPS",13);
        testHttps.setContentDescription("Проверить HTTPS без входа");
        caption.addView(testHttps,WRAP,WRAP);
        card.addView(caption,MATCH,WRAP);
        server=input(host,"books.example.org",address,LoginSymbol.SERVER,InputType.TYPE_TEXT_VARIATION_URI);
        username=input(fieldLabel("Логин"),"Имя пользователя",user,LoginSymbol.USER,0);
        password=input(fieldLabel("Пароль"),"Введите пароль","",LoginSymbol.KEY,InputType.TYPE_TEXT_VARIATION_PASSWORD);
        eye=new ImageButton(context);
        eye.setBackground(highlight());
        eye.setPadding(0,0,0,0);
        eye.setOnClickListener(v -> reveal(!revealed));
        ((FrameLayout)password.getParent()).addView(eye,new FrameLayout.LayoutParams(dp(48),dp(48),Gravity.RIGHT|Gravity.CENTER_VERTICAL));
        reveal(false);

        enter=action("Войти",17);
        enter.setTypeface(Typeface.DEFAULT_BOLD);
        enter.setTextColor(Color.WHITE);
        enter.setBackground(states(box(0xff08645f,0,12),box(0xff054943,0,12)));
        enter.setCompoundDrawablesWithIntrinsicBounds(null,null,new LoginSymbol(LoginSymbol.ARROW,dp(21),Color.WHITE),null);
        enter.setPadding(dp(36),dp(10),dp(15),dp(10));
        enter.setMinHeight(dp(52));
        LinearLayout.LayoutParams primary=new LinearLayout.LayoutParams(MATCH,WRAP);
        primary.topMargin=dp(20);
        card.addView(enter,primary);
        password.setImeOptions(EditorInfo.IME_ACTION_DONE|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        password.setOnEditorActionListener((v,id,event) -> {
            if (id==EditorInfo.IME_ACTION_DONE || (event!=null && event.getKeyCode()==KeyEvent.KEYCODE_ENTER)) {
                if (event==null || event.getAction()==KeyEvent.ACTION_DOWN) enter.performClick();
                return true;
            }
            return false;
        });
        server.setNextFocusForwardId(username.getId());
        username.setNextFocusForwardId(password.getId());
        password.setNextFocusForwardId(enter.getId());

        other=action(connected ? "Главное меню" : "Скачанные книги",15);
        other.setCompoundDrawablesWithIntrinsicBounds(new LoginSymbol(connected ? LoginSymbol.BACK : LoginSymbol.BOOK,
                dp(20),colors.accent),null,null,null);
        other.setCompoundDrawablePadding(dp(9));
        other.setPadding(dp(12),0,dp(12),0);
        LinearLayout.LayoutParams link=new LinearLayout.LayoutParams(WRAP,WRAP);
        link.topMargin=dp(6);
        panel.addView(other,link);
        if (!status.isEmpty()) {
            TextView note=label(status,13,colors.muted);
            note.setGravity(Gravity.CENTER);
            panel.addView(note,MATCH,WRAP);
        }
    }

    private int dp(int value) { return Math.round(value*getResources().getDisplayMetrics().density); }
    private LinearLayout column() {
        LinearLayout v=new LinearLayout(getContext());
        v.setOrientation(LinearLayout.VERTICAL);
        return v;
    }

    private TextView label(String name,int size,int color) {
        TextView v=new TextView(getContext());
        v.setText(name);
        v.setTextSize(size);
        v.setIncludeFontPadding(false);
        v.setTextColor(color);
        return v;
    }
    private TextView title(String text,int size,int color) {
        TextView v=label(text,size,color);
        v.setTypeface(Typeface.SERIF,Typeface.BOLD);
        return v;
    }
    private TextView fieldLabel(String name) {
        TextView v=label(name,14,colors.ink);
        v.setPadding(0,dp(14),0,dp(7));
        card.addView(v);
        return v;
    }

    private GradientDrawable box(int bg,int border,int radius) {
        GradientDrawable shape=new GradientDrawable();
        shape.setColor(bg);
        shape.setCornerRadius(dp(radius));
        if (border!=0) shape.setStroke(Math.max(1,dp(1)),border);
        return shape;
    }
    private StateListDrawable states(Drawable normal,Drawable active) {
        StateListDrawable bg=new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_pressed},active);
        bg.addState(new int[]{android.R.attr.state_focused},active);
        bg.addState(new int[0],normal);
        return bg;
    }
    private StateListDrawable highlight() {
        return states(new ColorDrawable(Color.TRANSPARENT),box(colors.pressed,0,10));
    }
    private Button action(String name,int size) {
        Button b=new Button(getContext());
        b.setId(View.generateViewId());
        b.setAllCaps(false);
        b.setText(name);
        b.setTextSize(size);
        b.setTextColor(colors.accent);
        b.setBackground(highlight());
        b.setMinWidth(0);
        b.setMinHeight(dp(48));
        b.setPadding(0,0,0,0);
        return b;
    }
    private EditText input(TextView caption,String hint,String value,int kind,int type) {
        FrameLayout line=new FrameLayout(getContext());
        EditText e=new EditText(new ContextThemeWrapper(getContext(),colors.dark ?
                android.R.style.Theme_Holo : android.R.style.Theme_Holo_Light));
        e.setId(View.generateViewId());
        caption.setLabelFor(e.getId());
        e.setSaveEnabled(false);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS|type);
        e.setImeOptions(EditorInfo.IME_ACTION_NEXT|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        e.setBackground(states(box(colors.field,colors.outline,11),box(colors.card,colors.accent,11)));
        e.setPadding(dp(13),dp(9),dp(kind==LoginSymbol.KEY ? 49 : 12),dp(9));
        e.setMinHeight(dp(49));
        e.setCompoundDrawablesWithIntrinsicBounds(new LoginSymbol(kind,dp(20),colors.muted),null,null,null);
        e.setCompoundDrawablePadding(dp(10));
        e.setTextSize(16);
        e.setTextColor(colors.ink); e.setHintTextColor(colors.muted);
        e.setHint(hint);
        e.setText(value);
        e.setSelection(e.length());
        line.addView(e,MATCH,WRAP);
        card.addView(line,MATCH,WRAP);
        return e;
    }

    void reveal(boolean visible) {
        int position=password.getSelectionEnd();
        revealed=visible;
        password.setTransformationMethod(visible ? null : PasswordTransformationMethod.getInstance());
        password.setTypeface(Typeface.SANS_SERIF);
        password.setSelection(Math.max(0,position));
        eye.setImageDrawable(new LoginSymbol(visible ? LoginSymbol.HIDE : LoginSymbol.SHOW,dp(22),colors.accent));
        eye.setContentDescription(visible ? "Скрыть пароль" : "Показать пароль");
    }

    private static int exact(int size) { return MeasureSpec.makeMeasureSpec(size,MeasureSpec.EXACTLY); }
    @Override protected void onMeasure(int ws,int hs) {
        int w=MeasureSpec.getSize(ws);
        int height=MeasureSpec.getMode(hs)==MeasureSpec.UNSPECIFIED ? 0 : MeasureSpec.getSize(hs);
        boolean split=w>=dp(740);
        int side=split ? Math.min(w*44/100,w-dp(400)) : 0;
        int available=w-side;
        int width=Math.min(dp(432),available-dp(available<dp(350) ? 24 : 36));
        panel.measure(exact(Math.max(1,width)),MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
        brand.measure(MeasureSpec.makeMeasureSpec(Math.max(0,(split ? side : w)-dp(40)),MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
        int ph=panel.getMeasuredHeight(), bh=brand.getMeasuredHeight();
        panelX=side+(available-width)/2;
        if (split) {
            height=Math.max(height,Math.max(ph+dp(40),bh+dp(150)));
            lake.measure(exact(side),exact(height));
            brandX=(side-brand.getMeasuredWidth())/2;
            brandY=(int)(height*.27f)-bh/2;
            panelY=(height-ph)/2;
        } else {
            int header=Math.max(dp(112),bh+dp(52));
            height=Math.max(height,header+ph+dp(8));
            panelY=header+(height-header-ph-dp(8))*2/3;
            lake.measure(exact(w),exact(panelY+dp(38)));
            brandX=Math.max(dp(22),panelX+dp(10));
            brandY=(int)(panelY*.46f)-bh/2;
        }
        setMeasuredDimension(w,height);
    }
    @Override protected void onLayout(boolean changed,int left,int top,int right,int bottom) {
        position(lake,0,0);
        position(brand,brandX,brandY);
        position(panel,panelX,panelY);
    }
    private void position(View v,int x,int y) {
        v.layout(x,y,x+v.getMeasuredWidth(),y+v.getMeasuredHeight());
    }
}
