package org.bookorbitlegacy;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Small, locally drawn bindings. Never fetch a file, or decode a full book for a list. */
final class ShelfArt extends View {
    private static final int[][] PALETTES={
        {0xff104147,0xff448e83,0xffb7dbb7},{0xff353956,0xff6a76a1,0xffc7b9d1},
        {0xff71372b,0xffbd6847,0xfff0b879},{0xff1a3551,0xff35759b,0xff9bcbd7},
        {0xff4a2946,0xff935371,0xffe6a993},{0xff314e3b,0xff75956a,0xffd5d9a0}
    };
    private static final int GOLD=0xffffd783;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect=new RectF();
    private final Path path=new Path();
    private int[] tones;
    private int variant;
    private int symbol;
    private LinearGradient sky;

    ShelfArt(Context context) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    void bind(String name,int icon) {
        int hash=name.hashCode();
        int seed=(icon==0 ? hash^(hash>>>16) : hash)&0x7fffffff;
        variant=(seed/PALETTES.length)%3;
        tones=PALETTES[seed%PALETTES.length];
        symbol=icon;
        sky=new LinearGradient(0,0,0,67,tones[0],tones[1],Shader.TileMode.CLAMP);
        invalidate();
    }
    private void box(Canvas c,float x,float y,float right,float bottom,float round,int color) {
        rect.set(x,y,right,bottom);
        p.setColor(color);
        c.drawRoundRect(rect,round,round,p);
    }
    private void volume(Canvas c,int x,int y,int width,int color) {
        box(c,x,y,x+width,42,1.3f,color);
        box(c,x+1,y+4,x+width-1,y+5,0,GOLD);
        box(c,x+1,36,x+width-1,37,0,GOLD);
        box(c,x+1,38,x+width-1,39,0,GOLD);
    }
    private void collection(Canvas c) {
        box(c,0,0,56,56,14,tones[1]&0xffffff|0x22000000);
        volume(c,11,14,8,tones[0]);
        volume(c,21,10,9,tones[1]);
        c.save(); c.rotate(-14,42,42);
        volume(c,35,15,8,tones[0]); c.restore();
        box(c,8,42,48,44,1,tones[0]);
    }
    private void binding(Canvas c) {
        box(c,1,2,53,72,4,0x25000000);
        box(c,1,1,53,71,3,tones[0]);
        box(c,4,64,52,69,2,0xffffedc5);
        box(c,7,66,52,67,0,0xffd5bf98);
        p.setShader(sky);
        rect.set(1,0,53,66);
        c.drawRoundRect(rect,3,3,p);
        p.setShader(null);
        p.setColor(0xa6fff6da);
        for (int i=0;i<11;i++) c.drawCircle(12+(i*19+variant*7)%37,6+(i*7)%23,.62f,p);
        p.setColor(GOLD);
        float sun=variant==0 ? 23 : variant==1 ? 36 : 29;
        c.drawCircle(sun,25,variant==2 ? 10 : 7,p);
        for (int j=0;j<3;j++) {
            path.reset(); path.moveTo(1,48+j*4);
            for (int i=0;i<=6;i++)
                path.lineTo(1+i*8.6f,30+8*j+(i*5+i*i*3+j*7+variant*4)%13);
            path.lineTo(53,54+j*4); path.lineTo(53,62);
            path.lineTo(1,62); path.close();
            p.setColor(tones[2-j]); c.drawPath(path,p);
        }
        box(c,1,59,53,65,2,tones[0]);
        box(c,1,1,7,66,2,0x44000000);
        box(c,6,0,7,65,0,0x58ffffff);
        for (int i:new int[]{7,10,55,58}) box(c,1,i,6,i+1,0,GOLD);
        box(c,13,6,47,7,0,0x99ffdf98);
        box(c,13,59,47,60,0,0x99ffdf98);
    }
    @Override protected void onDraw(Canvas c) {
        c.save();
        if (symbol==0) {
            c.scale(getWidth()/54f,getHeight()/72f);
            binding(c);
        } else {
            c.scale(getWidth()/56f,getHeight()/56f);
            if (symbol==LoginSymbol.LIBRARY) collection(c);
            else {
                box(c,0,0,56,56,14,0xffe2efea);
                LoginSymbol icon=new LoginSymbol(symbol,25,0xff08645f);
                icon.setBounds(15,15,41,41); icon.draw(c);
            }
        }
        c.restore();
    }
}
