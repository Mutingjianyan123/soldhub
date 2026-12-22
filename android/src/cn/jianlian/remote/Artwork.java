package cn.jianlian.remote;

import android.graphics.*;
import android.view.View;

final class Artwork extends View{
    final Ui ui;
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    Artwork(Ui u){super(u.a);ui=u;setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
    void fill(Canvas c,int color,float l,float t,float r,float b,float radius){
        p.setStyle(Paint.Style.FILL);p.setColor(color);c.drawRoundRect(l,t,r,b,radius,radius,p);
    }
    void line(Canvas c,int color,float w,float x,float y,float x2,float y2){
        p.setColor(color);p.setStrokeWidth(w);p.setStrokeCap(Paint.Cap.ROUND);p.setStyle(Paint.Style.STROKE);
        c.drawLine(x,y,x2,y2,p);
    }
    void circle(Canvas c,int color,float x,float y,float r){
        p.setStyle(Paint.Style.FILL);p.setColor(color);c.drawCircle(x,y,r,p);
    }
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);
        float factor=Math.min(getWidth()/316f,getHeight()/174f);
        c.translate((getWidth()-316*factor)/2f,(getHeight()-174*factor)/2f);
        c.scale(factor,factor);
        int bezel=ui.color("27483E","53796A"),dim=ui.color("D7E2DB","4C6056"),white=ui.card;
        int mint=ui.color("D9F0E5","284439"),dot=ui.color("BFDDCF","395C4B");
        int smoke=ui.color("F3F6F3","25342E"),green=ui.color("1B876F","61CCA8");
        circle(c,mint,145,86,79);
        for(int col=0;col<4;col++)for(int row=0;row<4;row++)circle(c,dot,236+col*10,24+row*10,1.45f);
        for(int col=0;col<3;col++)for(int row=0;row<3;row++)circle(c,dot,23+col*10,92+row*10,1.45f);
        fill(c,ui.color("DCE9E0","243A32"),38,139,280,146,4);
        fill(c,bezel,48,31,230,134,10);
        fill(c,white,52,35,226,130,6);
        fill(c,smoke,54,37,98,128,4);
        circle(c,green,64,47,3);
        line(c,dim,3,72,47,87,47);
        for(int i=0;i<5;i++)line(c,dim,2.5f,62,62+i*10,86-(i%3)*5,62+i*10);
        fill(c,mint,142,48,206,63,7);
        line(c,green,2.4f,151,55,193,55);
        circle(c,green,112,78,5);
        line(c,dim,3,124,75,189,75);
        line(c,dim,3,124,83,174,83);
        line(c,dim,3,124,91,157,91);
        fill(c,smoke,108,107,207,123,8);circle(c,bezel,196,115,5);
        fill(c,bezel,37,131,242,141,6);fill(c,dim,116,131,158,134,2);
        fill(c,ui.color("A9CDC0","192C24"),203,54,267,153,13);
        fill(c,bezel,200,51,264,151,12);fill(c,white,203.5f,54.5f,260.5f,147.5f,9);
        fill(c,bezel,224,57,240,60,2);
        fill(c,mint,220,72,255,83,6);
        line(c,green,2,226,77.5f,248,77.5f);
        circle(c,green,212,94,3.2f);line(c,dim,2.5f,220,92,249,92);
        line(c,dim,2.5f,220,99,246,99);line(c,dim,2.5f,220,106,237,106);
        fill(c,smoke,209,123,255,136,7);circle(c,green,248,129.5f,4);
        fill(c,bezel,223,142,241,144,1);
        circle(c,ui.bg,194,108,17);circle(c,ui.hot,194,108,14);
        line(c,Color.WHITE,2.5f,188,108,192,112);line(c,Color.WHITE,2.5f,192,112,200,104);
        line(c,green,2,36,45,36,58);line(c,green,2,29.5f,51.5f,42.5f,51.5f);
        line(c,green,1.7f,277,104,277,112);line(c,green,1.7f,273,108,281,108);
    }
}
