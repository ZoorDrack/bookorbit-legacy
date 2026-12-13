package org.bookorbitlegacy;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import java.util.Random;

/** Decorative lake at dusk. All geometry is local to the header or tablet side panel. */
final class LoginLandscape extends View {
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path=new Path();
    private LinearGradient sky, water;
    private RadialGradient glow;
    private float w,h,x,y,r,lake;
    private final boolean shelf;

    LoginLandscape(Context context) { this(context,false); }

    LoginLandscape(Context context,boolean shelf) {
        super(context);
        this.shelf=shelf;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override protected void onSizeChanged(int width,int height,int oldW,int oldH) {
        w=width; h=height;
        boolean tall=h>w;
        x=w*(shelf ? .84f : tall ? .68f : .805f);
        y=h*(shelf ? .49f : tall ? .55f : .39f);
        lake=h*(tall ? .765f : .72f);
        r=Math.min(w*.084f,h*.126f);
        sky=new LinearGradient(0,0,0,lake,new int[]{0xff062c39,0xff10535c,0xff519c93,0xffe6bc7e},
                new float[]{0,.53f,.84f,1},Shader.TileMode.CLAMP);
        glow=new RadialGradient(x,y,3.8f*r,0x68ffca6c,0x00ffca6c,Shader.TileMode.CLAMP);
        water=new LinearGradient(0,lake,0,h,0xff509e94,0xff0c3f4b,Shader.TileMode.CLAMP);
    }

    @Override protected void onDraw(Canvas c) {
        p.setShader(sky);
        c.drawRect(0,0,w,h,p);
        p.setShader(glow);
        c.drawRect(0,0,w,h,p);
        p.setShader(null);
        Random rand=new Random(14);
        for (int i=0;i<76;i++) {
            float sx=rand.nextFloat()*w, sy=rand.nextFloat()*y*1.14f;
            float size=r*(.008f+.026f*rand.nextFloat());
            p.setColor(0xa6ffe5ad);
            c.drawCircle(sx,sy,size,p);
            if (i%10==0) {
                p.setStrokeWidth(size);
                c.drawLine(sx,sy-size*3,sx,sy+size*3,p);
                c.drawLine(sx-size*2,sy,sx+size*2,sy,p);
            }
        }
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(r*.022f);
        p.setColor(0x66ffde99);
        path.reset(); path.moveTo(w*.37f,lake);
        path.quadTo(w*.65f,y-r*1.25f,w*1.08f,y-r*1.5f);
        c.drawPath(path,p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xffffd681);
        c.drawCircle(x,y,r,p);
        ridge(c,0xff418080,.04f,.23f,.13f,.29f,.07f,.19f,.32f,.11f,.06f,.22f,.12f);
        ridge(c,0xff255d64,.17f,.08f,.18f,.09f,.14f,.22f,.08f,.04f,.015f,.09f,.21f);
        ridge(c,0xff104552,.23f,.15f,.09f,.12f,.09f,.025f,0,0,0,.02f,.11f);
        p.setShader(water);
        c.drawRect(0,lake,w,h,p);
        p.setShader(null);
        for (int i=0;i<128;i++) {
            float z=rand.nextFloat();
            boolean bright=i%3==0;
            float cx=bright ? x+(rand.nextFloat()-.5f)*r*(1.9f-z) : w*rand.nextFloat();
            float cy=lake+z*(h-lake);
            p.setStrokeWidth(r*.032f);
            p.setColor(bright ? 0xbaffe09b : 0x4abde6c8);
            float len=r*rand.nextFloat()*.52f;
            c.drawLine(cx-len,cy,cx+len,cy,p);
        }
        shore(c,rand,false);
        shore(c,rand,true);
    }

    private void ridge(Canvas c,int color,float... levels) {
        float rise=Math.min(.83f*h,w*.52f);
        path.reset(); path.moveTo(0,lake);
        for (int i=0;i<levels.length;i++) {
            float px=w*i/(levels.length-1);
            if (i>0) path.lineTo(px-w*.046f,lake-rise*(levels[i-1]*.45f+levels[i]*.55f-.018f));
            path.lineTo(px,lake-rise*levels[i]);
        }
        path.lineTo(w,lake); path.close();
        p.setColor(color); c.drawPath(path,p);
    }

    private void shore(Canvas c,Random rand,boolean right) {
        c.save();
        if (right) { c.translate(w,0); c.scale(-1,1); }
        float length=w*(right ? .28f : .56f);
        path.reset(); path.moveTo(0,h); path.lineTo(0,lake-r*.42f);
        path.lineTo(length,lake+r*.48f); path.lineTo(length*.54f,h); path.close();
        p.setColor(0xff092f3c); c.drawPath(path,p);
        for (int i=0;i<55;i++) {
            float f=rand.nextFloat(), px=f*length, base=lake+r*(.9f*f-.39f);
            float size=r*(.28f+rand.nextFloat()*1.75f)*(1-f);
            for (int j=0;j<3;j++) {
                float bottom=base-size*.24f*j, half=size*(.18f-.028f*j);
                path.reset(); path.moveTo(px-half,bottom); path.lineTo(px,bottom-size*.54f);
                path.lineTo(px+half,bottom); path.close(); c.drawPath(path,p);
            }
        }
        c.restore();
    }
}
