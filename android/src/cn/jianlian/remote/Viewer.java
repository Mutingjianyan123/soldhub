package cn.jianlian.remote;

import android.content.Context;
import android.graphics.*;
import android.view.*;

final class Viewer extends View {
    interface Action{ void point(String op, float x,float y,String direction,String token); }
    private final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG|Paint.ANTI_ALIAS_FLAG);
    private final GestureDetector gestures;
    private final ScaleGestureDetector scaleDetector;
    private final Action action;
    Bitmap bitmap;
    String token="";
    boolean live=false,holding=false;
    private float zoom=1,offsetX,offsetY;
    private boolean pinch;
    Viewer(Context context,Action delegate){
        super(context);action=delegate;
        setContentDescription("ChatGPT 窗口，双指缩放，拖动查看，双击放大。开启操作后单击控制。");
        scaleDetector=new ScaleGestureDetector(context,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            @Override public boolean onScale(ScaleGestureDetector d){scale(zoom*d.getScaleFactor(),d.getFocusX(),d.getFocusY());return true;}
        });
        gestures=new GestureDetector(context,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(MotionEvent e){return true;}
            @Override public boolean onDoubleTap(MotionEvent e){scale(zoom>1.15f?1:2.5f,e.getX(),e.getY());return true;}
            @Override public boolean onScroll(MotionEvent a,MotionEvent b,float dx,float dy){
                if(!scaleDetector.isInProgress()&&zoom>1){offsetX-=dx;offsetY-=dy;clamp();invalidate();}return true;
            }
            @Override public boolean onSingleTapConfirmed(MotionEvent e){
                if(live&&!pinch&&bitmap!=null){
                    RectF r=bounds();
                    if(r.contains(e.getX(),e.getY()))action.point("tap",(e.getX()-r.left)/r.width(),(e.getY()-r.top)/r.height(),"",token);
                }
                return true;
            }
        });
    }
    void show(Bitmap b,String id){
        if(holding)return;
        if(b!=null){if(bitmap==null||bitmap.getWidth()!=b.getWidth()||bitmap.getHeight()!=b.getHeight())reset();bitmap=b;}
        token=id;clamp();invalidate();
    }
    void reset(){zoom=1;offsetX=0;offsetY=0;invalidate();}
    private float factor(){return bitmap==null?1:Math.min(getWidth()/(float)bitmap.getWidth(),getHeight()/(float)bitmap.getHeight())*zoom;}
    private RectF bounds(){
        if(bitmap==null)return new RectF();
        float w=bitmap.getWidth()*factor(),h=bitmap.getHeight()*factor();
        float x=(getWidth()-w)/2f+offsetX,y=(getHeight()-h)/2f+offsetY;
        return new RectF(x,y,x+w,y+h);
    }
    void scale(float z,float x,float y){
        if(bitmap==null)return;
        float next=Math.max(1,Math.min(7,z)),mul=next/zoom;
        offsetX=(x-getWidth()/2f)*(1-mul)+offsetX*mul;offsetY=(y-getHeight()/2f)*(1-mul)+offsetY*mul;
        zoom=next;clamp();invalidate();
    }
    private void clamp(){
        if(bitmap==null)return;
        float x=Math.max(0,(bitmap.getWidth()*factor()-getWidth())/2),y=Math.max(0,(bitmap.getHeight()*factor()-getHeight())/2);
        offsetX=Math.min(x,Math.max(-x,offsetX));offsetY=Math.min(y,Math.max(-y,offsetY));
    }
    @Override public boolean onTouchEvent(MotionEvent e){
        if(e.getActionMasked()==MotionEvent.ACTION_DOWN){pinch=false;holding=true;}
        if(e.getPointerCount()>1)pinch=true;
        scaleDetector.onTouchEvent(e);gestures.onTouchEvent(e);
        if(e.getActionMasked()==MotionEvent.ACTION_CANCEL||e.getActionMasked()==MotionEvent.ACTION_UP)holding=false;
        return true;
    }
    void page(String direction){
        if(bitmap==null||!live)return;
        RectF r=bounds();
        action.point("scroll",(getWidth()/2f-r.left)/r.width(),(getHeight()/2f-r.top)/r.height(),direction,token);
    }
    @Override protected void onDraw(Canvas c){
        if(bitmap==null)return;
        c.drawBitmap(bitmap,null,bounds(),paint);
    }
}
