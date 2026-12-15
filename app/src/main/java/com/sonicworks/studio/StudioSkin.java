package com.sonicworks.studio;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.View;
/** Native presentation only; no audio or persistence dependencies. */
final class StudioSkin {
    static final int CYAN=0xff36d9ef,VIOLET=0xffb37aff;
    private static int dp(Context c,float n){return Math.round(n*c.getResources().getDisplayMetrics().density);}
    static GradientDrawable backdrop(){return new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xff070a10,0xff101528,0xff070a10});}
    private static GradientDrawable gradient(Context c,int radius,GradientDrawable.Orientation o,int... colors){
        GradientDrawable g=new GradientDrawable(o,colors);g.setCornerRadius(dp(c,radius));return g;
    }
    private static Drawable frame(Context c,int radius,int[] border,int[] fill){
        LayerDrawable d=new LayerDrawable(new Drawable[]{gradient(c,radius,GradientDrawable.Orientation.LEFT_RIGHT,border),gradient(c,radius-1,GradientDrawable.Orientation.TOP_BOTTOM,fill)});
        int inset=Math.max(1,dp(c,1));d.setLayerInset(1,inset,inset,inset,inset);return d;
    }
    static Drawable glass(Context c,boolean hero){
        return frame(c,16,hero?new int[]{0xff37b8d0,0xff455575,0xff8f59d6}:new int[]{0xff315568,0xff2d354b,0xff574176},new int[]{0xff172438,0xff0c1422,0xff121423});
    }
    static Drawable tab(Context c,boolean active){
        return frame(c,12,active?new int[]{CYAN,0xff5779d2}:new int[]{0xff39495e,0xff47405c},active?new int[]{0xff214b62,0xff0b1f33}:new int[]{0xff222c3c,0xff131a26});
    }
    static Drawable button(Context c,boolean primary){
        StateListDrawable states=new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed},frame(c,12,new int[]{0xffa1f5ff,VIOLET},primary?new int[]{0xff58b8de,0xffb58bf7}:new int[]{0xff314962,0xff28243c}));
        states.addState(new int[]{},primary?gradient(c,12,GradientDrawable.Orientation.LEFT_RIGHT,new int[]{0xff40e5ed,0xff65b9f6,0xffb47aff}):tab(c,false));return states;
    }
    /** Decorative emblem, not a simulated meter. */
    static final class Hero extends View {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        Hero(Context c){super(c);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
        @Override protected void onDraw(Canvas canvas){
            super.onDraw(canvas);float w=getWidth(),h=getHeight();if(w<=0||h<=0)return;
            canvas.save();canvas.clipRect(0,0,w,h);float x=w/2,y=h/2,r=h*.31f;
            p.setStyle(Paint.Style.FILL);p.setShader(new RadialGradient(x,y,r*2.1f,new int[]{0x553cb8f8,0x252b64e7,0x00000000},null,Shader.TileMode.CLAMP));canvas.drawRect(0,0,w,h,p);p.setShader(null);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(Math.max(1,h*.009f));p.setShader(new LinearGradient(0,0,w,0,new int[]{0x0036d9ef,0xbb36d9ef,0x88b37aff,0x00b37aff},null,Shader.TileMode.CLAMP));
            for(int k=0;k<10;k++){Path path=new Path();for(int i=0;i<=80;i++){float u=i/80f,xx=u*w,yy=y+(float)Math.sin(u*9.2+k*.13)*h*(.13f+k*.014f)*(float)Math.sin(u*Math.PI);if(i==0)path.moveTo(xx,yy);else path.lineTo(xx,yy);}canvas.drawPath(path,p);}
            p.setShader(new RadialGradient(x-r*.23f,y-r*.26f,r*1.7f,new int[]{0xff3a5078,0xff101b32,0xff080d18},null,Shader.TileMode.CLAMP));p.setStyle(Paint.Style.FILL);canvas.drawCircle(x,y,r,p);p.setShader(null);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(h*.033f);p.setShader(new SweepGradient(x,y,new int[]{CYAN,VIOLET,0xff5a7cec,CYAN},null));canvas.drawCircle(x,y,r+h*.04f,p);p.setShader(null);
            p.setColor(0x805ebae8);p.setStrokeWidth(h*.009f);canvas.drawCircle(x,y,r+h*.09f,p);
            p.setColor(0xff9cecff);p.setStrokeWidth(h*.026f);p.setStrokeCap(Paint.Cap.ROUND);
            for(int j=-1;j<=1;j++){float xx=x+j*r*.39f;canvas.drawLine(xx,y-r*.53f,xx,y+r*.53f,p);float yy=y+j*r*.19f;p.setStyle(Paint.Style.FILL);p.setColor(0xff12223d);canvas.drawCircle(xx,yy,r*.15f,p);p.setStyle(Paint.Style.STROKE);p.setColor(0xff9cecff);canvas.drawCircle(xx,yy,r*.15f,p);}
            p.setStrokeCap(Paint.Cap.BUTT);p.setStyle(Paint.Style.FILL);canvas.restore();
        }
    }
}
