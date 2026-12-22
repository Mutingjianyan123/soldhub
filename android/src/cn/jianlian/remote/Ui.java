package cn.jianlian.remote;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Build;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;

final class Ui {
    final Activity a;
    int bg,card,ink,sub,muted,line,green,soft,bubble,warn,hot;
    boolean dark;
    Ui(Activity ctx){
        a=ctx;
        dark=(a.getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
        bg=color("F6F8F5","121715");card=color("FFFFFF","1D2522");ink=color("17241F","F0F5F2");
        sub=color("5D6D65","B7C6BC"); muted=color("77877F","9EAFA6");line=color("DFE6E0","34433D");
        green=color("106D5A","83DBC0");soft=color("E2F3EB","203E34");bubble=color("EDF0ED","303A35");
        warn=color("A4432B","FFB8A2");hot=color("126E5A","196955");
    }
    int color(String day,String night){return Color.parseColor("#"+(dark?night:day));}
    int d(float n){return Math.round(a.getResources().getDisplayMetrics().density*n);}
    int width(){return a.getResources().getConfiguration().screenWidthDp;}
    int pad(){return Math.max(d(18),(a.getResources().getDisplayMetrics().widthPixels-d(640))/2);}
    void bars(View root,boolean alwaysDark){
        Window w=a.getWindow();
        w.setStatusBarColor(Color.TRANSPARENT);w.setNavigationBarColor(Color.TRANSPARENT);
        if(Build.VERSION.SDK_INT>=29)w.setNavigationBarContrastEnforced(false);
        if(Build.VERSION.SDK_INT>=30){
            w.setDecorFitsSystemWindows(false);
            WindowInsetsController c=w.getInsetsController();
            int looks=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            if(c!=null)c.setSystemBarsAppearance(dark||alwaysDark?0:looks,looks);
        }else{
            w.getDecorView().setSystemUiVisibility((dark||alwaysDark?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR)|
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        }
        root.setOnApplyWindowInsetsListener((v,wi)->{
            if(Build.VERSION.SDK_INT>=30){
                android.graphics.Insets i=wi.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
                v.setPadding(i.left,i.top,i.right,i.bottom);
            }else v.setPadding(wi.getSystemWindowInsetLeft(),wi.getSystemWindowInsetTop(),wi.getSystemWindowInsetRight(),wi.getSystemWindowInsetBottom());
            return wi;
        });
        root.requestApplyInsets();
    }
    GradientDrawable box(int color,float radius){
        GradientDrawable g=new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);g.setColor(color);g.setCornerRadius(d(radius));return g;
    }
    GradientDrawable outline(int color,float radius,int border){
        GradientDrawable g=box(color,radius);g.setStroke(Math.max(1,d(.75f)),border);return g;
    }
    Drawable ripple(int color,int r){return new RippleDrawable(ColorStateList.valueOf(dark?0x25FFFFFF:0x16000000),box(color,r),box(Color.WHITE,r));}
    LinearLayout col(){LinearLayout l=new LinearLayout(a);l.setOrientation(LinearLayout.VERTICAL);return l;}
    LinearLayout row(){LinearLayout l=new LinearLayout(a);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    static final int MATCH=ViewGroup.LayoutParams.MATCH_PARENT,WRAP=ViewGroup.LayoutParams.WRAP_CONTENT;
    LinearLayout.LayoutParams lp(int w,int h){return new LinearLayout.LayoutParams(w>0?d(w):w,h>0?d(h):h);}
    LinearLayout.LayoutParams weight(float val){return new LinearLayout.LayoutParams(0,WRAP,val);}
    void gap(LinearLayout l,int height){l.addView(new Space(a),lp(MATCH,height));}
    void space(LinearLayout l,int width){l.addView(new Space(a),lp(width,1));}
    void hr(LinearLayout l){View v=new View(a);v.setBackgroundColor(line);l.addView(v,new LinearLayout.LayoutParams(MATCH,Math.max(1,d(.6f))));}
    TextView text(String s,float sp,int color,boolean bold){
        TextView t=new TextView(a);t.setText(s);t.setTextColor(color);t.setTextSize(TypedValue.COMPLEX_UNIT_SP,sp);
        t.setTypeface(Typeface.create(bold?"sans-serif-medium":"sans-serif",Typeface.NORMAL));
        t.setIncludeFontPadding(false);t.setLineSpacing(d(3),1f);
        if(bold)t.getPaint().setFakeBoldText(true);
        return t;
    }
    TextView action(String s,int fg,int fill,View.OnClickListener on){
        TextView t=text(s,15,fg,true);t.setGravity(Gravity.CENTER);t.setMinHeight(d(47));
        t.setBackground(ripple(fill,16));t.setPadding(d(13),d(9),d(13),d(9));t.setOnClickListener(on);t.setFocusable(true);return t;
    }
    LinearLayout button(String icon,String label,boolean primary,View.OnClickListener on){
        int fg=primary?Color.WHITE:ink;
        LinearLayout l=row();l.setGravity(Gravity.CENTER);l.setMinimumHeight(d(53));l.setBackground(ripple(primary?hot:bubble,18));
        l.setPadding(d(10),d(12),d(10),d(12));l.addView(symbol(icon,fg),lp(22,22));space(l,9);
        l.addView(text(label,16,fg,true));l.setOnClickListener(on);l.setFocusable(true);l.setContentDescription(label);return l;
    }
    EditText field(String hint){
        EditText e=new EditText(a);e.setSingleLine(true);e.setTextSize(16);e.setTextColor(ink);e.setHintTextColor(muted);
        e.setHint(hint);e.setBackground(outline(card,15,line));e.setPadding(d(15),d(14),d(15),d(14));
        e.setMinimumHeight(d(52));e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);e.setSaveEnabled(false);return e;
    }
    View symbol(String name,int color){return new Mark(a,name,color);}
    View icon(String name,String desc,int color,int fill,View.OnClickListener on){
        View mark=symbol(name,color);mark.setContentDescription(desc);mark.setBackground(ripple(fill,22));
        mark.setOnClickListener(on);mark.setFocusable(true);return mark;
    }
    static class Mark extends View{
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG); final String name;int color;
        Mark(Context c,String n,int fg){super(c);name=n;color=fg;}
        void line(Canvas c,float x,float y,float xx,float yy){c.drawLine(x,y,xx,yy,p);}
        void rect(Canvas c,float x,float y,float xx,float yy,float r){c.drawRoundRect(x,y,xx,yy,r,r,p);}
        void path(Canvas c,float...xy){Path path=new Path();path.moveTo(xy[0],xy[1]);for(int i=2;i<xy.length-1;i+=2)path.lineTo(xy[i],xy[i+1]);c.drawPath(path,p);}
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);
            float px=getResources().getDisplayMetrics().density;
            float size=Math.min(getWidth(),getHeight());
            float scale=(name.equals("hero")?size:Math.min(size,px*24f))/24f;
            c.save();c.translate(getWidth()/2f,getHeight()/2f);c.scale(scale,scale);c.translate(-12,-12);
            p.setStrokeWidth(1.8f);p.setColor(color);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);p.setStyle(Paint.Style.STROKE);
            switch(name){
                case "scan":
                    path(c,3,8,3,5,5,3,8,3);path(c,16,3,19,3,21,5,21,8);path(c,3,16,3,19,5,21,8,21);path(c,16,21,19,21,21,19,21,16);
                    line(c,3,12,21,12);break;
                case "keyboard":rect(c,2,5,22,19,3);line(c,8,15.5f,16,15.5f);p.setStrokeWidth(1.6f);for(int i=0;i<4;i++){float x=6+i*4;c.drawPoint(x,9,p);c.drawPoint(x,12,p);}break;
                case "back":path(c,14.5f,5,7.5f,12,14.5f,19);break;
                case "right":path(c,9,5,16,12,9,19);break;
                case "menu":line(c,3,7.5f,21,7.5f);line(c,3,16,15,16);break;
                case "new":path(c,18.5f,13,18.5f,19,16.5f,21,5,21,3,19,3,7.5f,5,5.5f,11,5.5f);path(c,9,15,10,11.5f,18,3.5f,21,6.5f,13,14,9,15);break;
                case "more":p.setStyle(Paint.Style.FILL);for(int i=0;i<3;i++)c.drawCircle(5+i*7,12,1.45f,p);break;
                case "up":line(c,12,20,12,4);path(c,5,11,12,4,19,11);break;
                case "down":line(c,12,4,12,20);path(c,5,13,12,20,19,13);break;
                case "stop":p.setStyle(Paint.Style.FILL);rect(c,5,5,19,19,3);break;
                case "pc":rect(c,2,3.5f,22,17,2);line(c,12,17,12,20.5f);line(c,7,21,17,21);break;
                case "chat":path(c,8,19,4,21,5,16);c.drawArc(2,3,22,20,145,318,false,p);break;
                case "shield":path(c,12,2,20,5,20,11,18,16,15,19,12,21,9,19,6,16,4,11,4,5,12,2);path(c,8.8f,11.5f,11,14,15.5f,9.4f);break;
                case "link":path(c,10,6,12,4,16,3,20,5,21,9,20,12,17,15);path(c,14,18,12,20,8,21,4,19,3,15,4,12,7,9);line(c,9,15,15,9);break;
                case "check":path(c,4,12,10,18,20,6);break;
                case "close":line(c,5,5,19,19);line(c,5,19,19,5);break;
                case "refresh":c.drawArc(3,3,21,21,-35,304,false,p);path(c,16,3,21,6,21,1);break;
                case "lock":rect(c,4,10,20,21,3);c.drawArc(7,2,17,15,180,180,false,p);line(c,7,8,7,10);line(c,17,8,17,10);line(c,12,14,12,17);break;
                case "copy":rect(c,7,7,21,21,3);path(c,3,16,3,5,5,3,16,3);break;
                case "pad":rect(c,5,2,19,22,3);line(c,10,19,14,19);break;
                case "hero":
                    p.setStyle(Paint.Style.FILL);p.setColor(0xFF116D5B);rect(c,0,0,24,24,6.6f);
                    p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.85f);p.setColor(Color.WHITE);
                    Path q=new Path();q.moveTo(10.2f,13.5f);q.lineTo(8.4f,13.5f);q.quadTo(5.6f,13.5f,5.6f,10.6f);q.lineTo(5.6f,8.3f);q.quadTo(5.6f,5.5f,8.4f,5.5f);q.lineTo(14.9f,5.5f);q.quadTo(17.6f,5.5f,17.6f,8.8f);c.drawPath(q,p);
                    p.setColor(0xFFB9F0D7);c.save();c.rotate(180,12,12);c.drawPath(q,p);c.restore();p.setColor(Color.WHITE);line(c,10,14,14,10);break;
            }
            c.restore();
        }
    }
}
