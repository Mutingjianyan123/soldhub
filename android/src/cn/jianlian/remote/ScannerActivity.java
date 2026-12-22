package cn.jianlian.remote;

import android.app.Activity;
import android.content.Intent;
import android.graphics.*;
import android.hardware.Camera;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@SuppressWarnings("deprecation")
public final class ScannerActivity extends Activity implements SurfaceHolder.Callback,Camera.PreviewCallback{
    Camera camera;SurfaceView surface;TextView message;
    boolean available,foreground;volatile boolean found,decoding;
    final ExecutorService scan=Executors.newSingleThreadExecutor();
    Ui ui;
    @Override protected void onCreate(Bundle b){
        super.onCreate(b);ui=new Ui(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        FrameLayout root=new FrameLayout(this);root.setBackgroundColor(Color.BLACK);
        surface=new SurfaceView(this);
        root.addView(surface,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));surface.getHolder().addCallback(this);
        root.addView(new View(this){
            @Override protected void onDraw(Canvas c){
                int w=getWidth(),h=getHeight(),side=(int)Math.min(w*.78f,h*.57f);
                float x=(w-side)/2f,y=(h-side)/2f;
                Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);p.setColor(0x95000000);
                c.drawRect(0,0,w,y,p);c.drawRect(0,h-y,w,h,p);c.drawRect(0,y,x,h-y,p);c.drawRect(w-x,y,w,h-y,p);
                p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(ui.d(3));p.setStrokeCap(Paint.Cap.ROUND);p.setColor(0xff92f5c7);
                for(int i=0;i<4;i++){c.drawLine(x,y,x+ui.d(25),y,p);c.drawLine(x,y,x,y+ui.d(25),p);c.rotate(90,w/2f,h/2f);}
            }
        },new FrameLayout.LayoutParams(-1,-1));
        View close=ui.icon("close","关闭扫描",Color.WHITE,0x44000000,v->finish());
        FrameLayout.LayoutParams closeSize=new FrameLayout.LayoutParams(ui.d(46),ui.d(46),Gravity.START|Gravity.TOP);
        closeSize.setMargins(ui.d(14),ui.d(12),0,0);root.addView(close,closeSize);
        TextView title=ui.text("扫描电脑配对码",18,Color.WHITE,true);title.setGravity(Gravity.CENTER);
        root.addView(title,new FrameLayout.LayoutParams(-1,ui.d(70),Gravity.TOP));
        message=ui.text("将「简连」面板上的二维码放入框内\n只在手机本地识别",15,Color.WHITE,false);message.setGravity(Gravity.CENTER);
        root.addView(message,new FrameLayout.LayoutParams(-1,ui.d(150),Gravity.BOTTOM));
        setContentView(root);ui.bars(root,true);
    }
    @Override public void surfaceCreated(SurfaceHolder h){available=true;start();}
    @Override public void surfaceChanged(SurfaceHolder h,int f,int w,int ht){}
    @Override public void surfaceDestroyed(SurfaceHolder h){available=false;stop();}
    @Override protected void onResume(){super.onResume();foreground=true;start();}
    @Override protected void onPause(){foreground=false;stop();super.onPause();}
    @Override protected void onDestroy(){scan.shutdownNow();super.onDestroy();}
    private void stop(){if(camera!=null){try{camera.setPreviewCallback(null);camera.stopPreview();}catch(Exception ignored){}camera.release();camera=null;}}
    private void start(){
        if(!available||!foreground||camera!=null||found)return;
        try{
            camera=Camera.open();
            Camera.Parameters params=camera.getParameters();
            Camera.Size best=null;int target=1280*720,delta=Integer.MAX_VALUE;
            for(Camera.Size size:params.getSupportedPreviewSizes()){
                int diff=Math.abs(target-size.width*size.height);
                if(diff<delta){best=size;delta=diff;}
            }
            if(best!=null)params.setPreviewSize(best.width,best.height);
            List<String> modes=params.getSupportedFocusModes();
            if(modes!=null&&modes.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE))params.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            params.setPreviewFormat(ImageFormat.NV21);camera.setParameters(params);
            if(best!=null){
                int w=getResources().getDisplayMetrics().widthPixels,h=getResources().getDisplayMetrics().heightPixels;
                float scale=Math.max((float)w/best.height,(float)h/best.width);
                surface.setLayoutParams(new FrameLayout.LayoutParams((int)(best.height*scale),(int)(best.width*scale),Gravity.CENTER));
            }
            camera.setDisplayOrientation(90);camera.setPreviewDisplay(surface.getHolder());
            camera.setPreviewCallback(this);camera.startPreview();
        }catch(Exception e){stop();message.setText("无法打开相机，请返回并选择手动输入。");}
    }
    @Override public void onPreviewFrame(byte[] data,Camera source){
        if(found||decoding||source==null||data==null||!foreground||scan.isShutdown())return;
        decoding=true;
        Camera.Size size=source.getParameters().getPreviewSize();
        byte[] y=java.util.Arrays.copyOf(data,size.width*size.height);
        scan.execute(()->{
            try{
                PlanarYUVLuminanceSource src=new PlanarYUVLuminanceSource(y,size.width,size.height,0,0,size.width,size.height,false);
                Result r=new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(src)));
                Link.PairData.parse(r.getText());
                found=true;
                runOnUiThread(()->{if(foreground){setResult(RESULT_OK,new Intent().putExtra("qr",r.getText()));finish();}else found=false;});
            }catch(Link.Fault invalid){runOnUiThread(()->message.setText("请扫描电脑上简连插件的二维码。"));}
            catch(Exception ignored){}finally{decoding=false;}
        });
    }
}
