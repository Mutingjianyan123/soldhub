package cn.jianlian.remote;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.content.*;
import android.content.ClipboardManager;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.os.*;
import android.text.*;
import android.text.method.LinkMovementMethod;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import static cn.jianlian.remote.Ui.*;

public final class MainActivity extends Activity {
    Ui u;
    Link link;
    final Handler handler=new Handler(Looper.getMainLooper());
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    FrameLayout root;
    LinearLayout body,feed,top,composer,modeBar;
    TextView title,status,notice,hint,deviceLabel,bindMsg,sendHint,screenMode,live;
    EditText prompt,address,digits;
    ScrollView scroller;
    Viewer viewer;
    View send,scanButton,manualButton,submit;
    Dialog sheet;
    JSONObject state;
    boolean active,bound,frameMode,granted,loading,signing,manual,offline;
    String draft="",lastMessages="",lastProblem="",currentContext="",savedInput="",previousHost="",draftContext="";
    int page,fails;
    long lastRead;
    Runnable pending;
    final Runnable poll=()->refresh(false);
    private interface Result{void take()throws Exception;}
    private interface Success<T>{void apply(T data)throws Exception;}
    private interface Work<T>{T run()throws Exception;}

    @Override protected void onCreate(Bundle b){
        super.onCreate(b);
        link=new Link(this);u=new Ui(this);
        bound=link.paired();
        build();
        worker.execute(()->{try{link.initKey();runOnUiThread(()->{if(deviceLabel!=null)deviceLabel.setText("本机特征码   "+Link.shortId(link.deviceId()));});}
            catch(Exception e){runOnUiThread(()->notifyUser(Link.problem(e)));}});
    }
    void build(){
        page++;loading=false;signing=false;pending=null;lastMessages="";lastProblem="";
        handler.removeCallbacks(poll);
        closeSheet();
        root=new FrameLayout(this);root.setBackgroundColor(bound?u.card:u.bg);
        body=u.col();root.addView(body,new FrameLayout.LayoutParams(MATCH,MATCH));
        setContentView(root);u.bars(root,false);
        if(bound){chat();if(active)handler.post(poll);}else if(manual)manualPage();else welcome();
    }
    @Override public void onConfigurationChanged(Configuration cfg){
        super.onConfigurationChanged(cfg);
        if(bound&&prompt!=null)draft=prompt.getText().toString();
        if(manual&&address!=null)previousHost=address.getText().toString();
        u=new Ui(this);build();
    }
    @Override protected void onResume(){
        super.onResume();active=true;
        if(bound&&!loading){handler.removeCallbacks(poll);handler.post(poll);}
    }
    @Override protected void onPause(){
        active=false;handler.removeCallbacks(poll);
        if(viewer!=null)viewer.live=false;
        if(bound&&live!=null)showControl();
        super.onPause();
    }
    @Override protected void onStop(){
        super.onStop();
        if(bound&&!loading)worker.execute(()->link.release());
    }
    @Override protected void onDestroy(){
        page++;active=false;handler.removeCallbacksAndMessages(null);closeSheet();
        worker.execute(()->link.release());worker.shutdown();super.onDestroy();
    }
    @Override public void onBackPressed(){
        if(sheet!=null&&sheet.isShowing()){closeSheet();return;}
        if(!bound&&manual&&!signing){manual=false;build();return;}
        if(bound&&frameMode){switchMode();return;}
        super.onBackPressed();
    }
    private void notifyUser(String s){if(!isDestroyed())Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    private void keyboardOff(){
        View v=getCurrentFocus();if(v!=null){((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(v.getWindowToken(),0);v.clearFocus();}
    }
    private void closeSheet(){if(sheet!=null&&sheet.isShowing())sheet.dismiss();sheet=null;}
    private LinearLayout sheet(String header){
        keyboardOff();closeSheet();
        sheet=new Dialog(this,u.dark?android.R.style.Theme_Material_Dialog_NoActionBar:android.R.style.Theme_Material_Light_Dialog_NoActionBar);
        sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout l=u.col();l.setBackground(u.box(u.card,23));l.setPadding(u.d(20),u.d(12),u.d(20),u.d(24));
        LinearLayout h=u.row();h.addView(u.text(header,19,u.ink,true),u.weight(1));
        h.addView(u.icon("close","关闭",u.sub,u.bubble,v->closeSheet()),u.lp(36,36));l.addView(h);u.gap(l,13);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(false);scroll.addView(l);scroll.setVerticalScrollBarEnabled(false);
        sheet.setContentView(scroll);
        Window w=sheet.getWindow();w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));w.setDimAmount(.32f);w.setGravity(Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
        w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        sheet.show();int width=Math.min(u.d(540),getResources().getDisplayMetrics().widthPixels-u.d(16));
        w.setLayout(width,WRAP);
        WindowManager.LayoutParams params=w.getAttributes();params.y=u.d(9);w.setAttributes(params);
        return l;
    }
    void item(LinearLayout l,String icon,String name,View.OnClickListener click){
        LinearLayout row=u.row();row.setBackground(u.ripple(0,14));row.setMinimumHeight(u.d(50));row.setPadding(u.d(4),u.d(8),u.d(4),u.d(8));
        row.addView(u.symbol(icon,u.sub),u.lp(21,21));u.space(row,13);
        TextView t=u.text(name,15,u.ink,false);t.setMaxLines(2);t.setEllipsize(TextUtils.TruncateAt.END);row.addView(t,u.weight(1));
        row.addView(u.symbol("right",u.muted),u.lp(17,17));
        row.setOnClickListener(v->{closeSheet();click.onClick(v);});row.setFocusable(true);row.setContentDescription(name);l.addView(row);
    }
    private LinearLayout content(){
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setVerticalScrollBarEnabled(false);
        LinearLayout l=u.col();int m=Math.max(u.d(24),(getResources().getDisplayMetrics().widthPixels-u.d(480))/2);
        l.setPadding(m,u.d(8),m,u.d(19));scroll.addView(l);body.addView(scroll,new LinearLayout.LayoutParams(MATCH,0,1));return l;
    }
    private void splashHeader(boolean back){
        LinearLayout head=u.row();int p=u.pad();head.setPadding(p,u.d(10),p,u.d(8));
        if(back)head.addView(u.icon("back","返回",u.ink,u.bubble,v->{if(!signing){manual=false;build();}}),u.lp(40,40));
        else head.addView(u.symbol("hero",u.green),u.lp(32,32));
        u.space(head,10);head.addView(u.text(back?"手动绑定":"简连",back?18:20,u.ink,true),u.weight(1));
        TextView help=u.action("使用帮助",u.sub,0,v->help());
        help.setTextSize(14);help.setPadding(u.d(9),u.d(8),u.d(5),u.d(8));head.addView(help);
        body.addView(head);
    }
    private void welcome(){
        splashHeader(false);
        LinearLayout l=content();int height=getResources().getConfiguration().screenHeightDp;
        boolean compact=height<690;
        l.addView(new Space(this),new LinearLayout.LayoutParams(MATCH,0,.7f));
        l.addView(new Artwork(u),u.lp(MATCH,compact?120:185));
        u.gap(l,compact?14:24);
        TextView headline=u.text("连接电脑上的 ChatGPT",u.width()<360?21:25,u.ink,true);
        headline.setGravity(Gravity.CENTER);l.addView(headline);
        u.gap(l,13);
        TextView copy=u.text("在电脑的 ChatGPT 里打开「简连」\n开启连接后，扫描一次性配对码",15,u.sub,false);
        copy.setLineSpacing(u.d(5),1.05f);copy.setGravity(Gravity.CENTER);l.addView(copy);
        u.gap(l,compact?22:34);
        scanButton=u.button("scan","扫码绑定",true,v->startScan());l.addView(scanButton,u.lp(MATCH,WRAP));
        u.gap(l,12);
        manualButton=u.button("keyboard","手动输入",false,v->{if(!signing){manual=true;build();}});l.addView(manualButton,u.lp(MATCH,WRAP));
        bindMsg=u.text("",14,u.warn,false);bindMsg.setGravity(Gravity.CENTER);bindMsg.setPadding(0,u.d(12),0,0);bindMsg.setVisibility(View.GONE);l.addView(bindMsg);
        l.addView(new Space(this),new LinearLayout.LayoutParams(MATCH,0,1f));u.gap(l,24);
        LinearLayout privacy=u.row();privacy.setGravity(Gravity.CENTER);privacy.addView(u.symbol("shield",u.green),u.lp(18,18));u.space(privacy,5);
        privacy.addView(u.text("加密连接  ·  无需输入 ChatGPT 密码",12.5f,u.sub,false));l.addView(privacy);
        u.gap(l,10);deviceLabel=u.text("本机特征码   "+Link.shortId(link.deviceId()),11.5f,u.muted,false);deviceLabel.setGravity(Gravity.CENTER);l.addView(deviceLabel);
    }
    private void manualPage(){
        splashHeader(true);LinearLayout l=content();
        u.gap(l,25);l.addView(u.text("输入电脑上的配对信息",22,u.ink,true));
        u.gap(l,11);l.addView(u.text("跨网请点电脑面板里的「查看连接 ID」。同一局域网也可直接填写电脑显示的 IP 地址。",14,u.sub,false));
        u.gap(l,30);l.addView(u.text("电脑连接 ID 或 IP 地址",14,u.ink,true));u.gap(l,9);
        address=u.field("粘贴连接 ID，或输入 192.168.x.x");address.setText(previousHost);address.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);address.setImeOptions(EditorInfo.IME_ACTION_NEXT);l.addView(address);
        u.gap(l,23);l.addView(u.text("一次性配对码",14,u.ink,true));u.gap(l,9);
        digits=u.field("8 位数字");digits.setInputType(InputType.TYPE_CLASS_NUMBER);digits.setFilters(new InputFilter[]{new InputFilter.LengthFilter(8)});
        digits.setLetterSpacing(.15f);digits.setImeOptions(EditorInfo.IME_ACTION_DONE);l.addView(digits);
        u.gap(l,24);
        submit=u.button("link","核对电脑指纹",true,v->verify());l.addView(submit);
        digits.setOnEditorActionListener((v,id,e)->{if(id==EditorInfo.IME_ACTION_DONE){verify();return true;}return false;});
        u.gap(l,13);bindMsg=u.text("",14,u.warn,false);l.addView(bindMsg);
        u.gap(l,11);l.addView(u.text("配对码 5 分钟内有效，只能使用一次。请勿分享给其他人。",13,u.sub,false));
        u.gap(l,28);deviceLabel=u.text("本机特征码   "+Link.shortId(link.deviceId()),12,u.muted,false);l.addView(deviceLabel);
    }
    private void help(){
        LinearLayout l=sheet("如何连接这台电脑");
        String[][] steps={{"1  在电脑上打开插件","在本地 ChatGPT 对话中选择「简连」，输入「连接手机」。也可以从电脑安装目录打开授权面板。"},
            {"2  选择窗口并开启连接","默认选自动跨网。电脑要保持联网、保持唤醒并解锁。手机可以使用移动数据，无需另外登录 ChatGPT。"},
            {"3  用本机扫码","仅扫描自己电脑上的二维码。绑定后自动验证设备特征码，换手机或清除应用数据要重新绑定。"},
            {"连接与隐私","绑定使用手机系统密钥，优先直连，必要时经 iroh 加密中继。中继可见连接地址和流量。电脑端能停止连接或解除绑定。"}};
        for(String[] s:steps){l.addView(u.text(s[0],15,u.ink,true));u.gap(l,5);l.addView(u.text(s[1],14,u.sub,false));u.gap(l,16);}
        l.addView(u.action("知道了",Color.WHITE,u.hot,v->closeSheet()));
    }
    private void startScan(){
        if(signing)return;
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{Manifest.permission.CAMERA},31);
        else startActivityForResult(new Intent(this,ScannerActivity.class),32);
    }
    @Override public void onRequestPermissionsResult(int id,String[] permissions,int[] results){
        super.onRequestPermissionsResult(id,permissions,results);
        if(id==31&&results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED)startScan();
        else if(id==31)pairMessage("相机权限未开启，可选择手动输入。",true);
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==32&&result==RESULT_OK&&data!=null&&!bound){
            try{confirm(Link.PairData.parse(data.getStringExtra("qr")),true);}
            catch(Exception e){pairMessage(Link.problem(e),true);}
        }
    }
    private void pairMessage(String msg,boolean error){
        if(bindMsg!=null){bindMsg.setText(msg);bindMsg.setTextColor(error?u.warn:u.green);bindMsg.setVisibility(View.VISIBLE);}
    }
    private void pairWaiting(boolean value){
        signing=value;
        for(View v:new View[]{scanButton,manualButton,submit,address,digits})if(v!=null){v.setEnabled(!value);v.setAlpha(value?.62f:1f);}
    }
    private <T>void pairingWork(Work<T> job,Success<T> action){
        pairWaiting(true);int rev=page;
        worker.execute(()->{
            try{
                T result=job.run();
                runOnUiThread(()->{if(page==rev&&!isDestroyed()){pairWaiting(false);try{action.apply(result);}catch(Exception e){pairMessage(Link.problem(e),true);}}});
            }catch(Exception e){runOnUiThread(()->{if(page==rev){pairWaiting(false);pairMessage(Link.problem(e),true);}});}
        });
    }
    private String normalize(String s){s=s.trim().replace(" ","").replace("\n","").toLowerCase(Locale.ROOT);
        if(s.endsWith(":47321"))s=s.substring(0,s.length()-6);return s;}
    private void verify(){
        if(signing)return;keyboardOff();
        String host=normalize(address.getText().toString()),code=digits.getText().toString().trim();
        if(!Link.validHost(host)){pairMessage(Link.problem(new Link.Fault("bad_host")),true);return;}
        if(!code.matches("[0-9]{8}")){pairMessage("请填写电脑上显示的 8 位配对码。",true);return;}
        pairMessage("正在获取电脑指纹…",false);
        pairingWork(()->new Link.PairData(host,code,link.inspect(host)),r->{pairMessage("",false);confirm(r,false);});
    }
    private void confirm(Link.PairData p,boolean scanned){
        LinearLayout l=sheet("确认绑定这台电脑");
        l.addView(u.text(scanned?"已识别电脑上的配对码。请核对下面两项，确认是自己的电脑。":"请逐组核对电脑面板下方的指纹。指纹不同请取消，配对码不会发送。",14,u.sub,false));u.gap(l,19);
        LinearLayout info=u.col();info.setBackground(u.box(u.bg,16));info.setPadding(u.d(16),u.d(14),u.d(16),u.d(14));
        info.addView(u.text("电脑指纹",12,u.sub,false));u.gap(info,6);
        TextView pinText=u.text(Link.shortId(p.pin),18,u.ink,true);pinText.setTypeface(Typeface.MONOSPACE);info.addView(pinText);
        u.gap(info,14);info.addView(u.text("一次性配对码",12,u.sub,false));u.gap(info,4);
        info.addView(u.text(p.code.substring(0,4)+" "+p.code.substring(4),21,u.green,true));l.addView(info);
        u.gap(l,17);l.addView(u.action("一致，确认绑定",Color.WHITE,u.hot,v->{
            closeSheet();pairMessage("正在安全绑定，请稍候…",false);
            pairingWork(()->{link.pair(p);return true;},ok->{manual=false;bound=true;previousHost="";state=null;draft="";draftContext="";frameMode=false;build();});
        }));u.gap(l,6);l.addView(u.action("取消",u.sub,0,v->closeSheet()));
    }
    private void chat(){
        top=u.row();top.setPadding(u.d(5),u.d(7),u.d(6),u.d(7));
        top.addView(u.icon("menu","对话与项目",u.ink,0,v->drawer()),u.lp(46,46));
        LinearLayout name=u.col();title=u.text("ChatGPT",17,u.ink,true);title.setSingleLine();title.setEllipsize(TextUtils.TruncateAt.END);
        status=u.text("正在验证设备…",11.5f,u.sub,false);status.setSingleLine();status.setEllipsize(TextUtils.TruncateAt.END);
        name.addView(title);u.gap(name,3);name.addView(status);
        name.setOnClickListener(v->connection());u.space(top,5);top.addView(name,u.weight(1));
        top.addView(u.icon("new","新聊天",u.ink,0,v->invokeKind("new")),u.lp(44,44));
        top.addView(u.icon("more","更多操作",u.ink,0,v->menu()),u.lp(44,44));body.addView(top);
        modeBar=u.row();modeBar.setPadding(u.pad(),u.d(3),u.pad(),u.d(8));
        LinearLayout segment=u.row();segment.setBackground(u.box(u.bubble,13));segment.setPadding(u.d(3),u.d(3),u.d(3),u.d(3));
        for(int i=0;i<2;i++){
            boolean current=(i==1)==frameMode;
            TextView option=u.text(i==0?"聊天":"窗口",13,current?u.ink:u.sub,current);option.setGravity(Gravity.CENTER);
            option.setBackground(u.ripple(current?u.card:0,10));option.setSelected(current);
            option.setOnClickListener(v->{if(!current)switchMode();});
            segment.addView(option,u.lp(69,33));
        }
        modeBar.addView(segment);modeBar.addView(new Space(this),u.weight(1));
        screenMode=u.text("",12,u.sub,false);screenMode.setMaxLines(1);modeBar.addView(screenMode);
        u.space(modeBar,7);modeBar.addView(u.icon("refresh","刷新",u.sub,0,v->refresh(true)),u.lp(38,38));body.addView(modeBar);
        u.hr(body);
        notice=u.text("",13,u.warn,false);notice.setPadding(u.pad(),u.d(10),u.pad(),u.d(10));notice.setBackgroundColor(u.bg);notice.setVisibility(View.GONE);
        notice.setOnClickListener(v->{if(lastProblem.equals("minimized"))submitAction(json("restore"));else refresh(true);});body.addView(notice);
        if(frameMode){
            viewer=new Viewer(this,(op,x,y,dir,token)->{
                JSONObject o=json(op);put(o,"x",x);put(o,"y",y);put(o,"direction",dir);put(o,"token",token);
                submitAction(o);
            });
            viewer.setBackgroundColor(u.bg);
            body.addView(viewer,new LinearLayout.LayoutParams(MATCH,0,1));
            LinearLayout controls=u.row();controls.setGravity(Gravity.CENTER);controls.setPadding(u.d(9),u.d(11),u.d(9),u.d(11));
            live=u.action("开启操作",u.green,u.soft,v->{if(link.readOnly){notifyUser("电脑端已开启只读");return;}
                if(viewer.live){viewer.live=false;showControl();return;}
                LinearLayout l=sheet("开启窗口操作");
                l.addView(u.text("开启后，轻点画面会直接点击电脑上的 ChatGPT。涉及文件或 Codex 任务授权时，请先看清内容。切到后台会自动关闭操作。",14,u.sub,false));
                u.gap(l,18);l.addView(u.action("允许点按",Color.WHITE,u.hot,b->{closeSheet();viewer.live=true;showControl();}));
            });
            controls.addView(live);u.space(controls,8);
            controls.addView(u.icon("up","电脑向上翻页",u.ink,0,v->viewer.page("up")),u.lp(44,44));
            controls.addView(u.icon("down","电脑向下翻页",u.ink,0,v->viewer.page("down")),u.lp(44,44));
            u.space(controls,8);controls.addView(u.action("适应屏幕",u.sub,u.bubble,v->viewer.reset()));body.addView(controls);
            hint=u.text("双指缩放，拖动查看。横屏可看更大的画面。",12,u.sub,false);hint.setGravity(Gravity.CENTER);hint.setPadding(0,0,0,u.d(10));body.addView(hint);showControl();
        }else{
            scroller=new ScrollView(this);scroller.setVerticalScrollBarEnabled(false);scroller.setFillViewport(true);
            feed=u.col();feed.setPadding(u.pad(),u.d(12),u.pad(),u.d(14));scroller.addView(feed);body.addView(scroller,new LinearLayout.LayoutParams(MATCH,0,1));
            composer=u.row();composer.setGravity(Gravity.BOTTOM);composer.setBackground(u.outline(u.card,26,u.line));composer.setElevation(u.d(2));
            composer.setPadding(u.d(13),u.d(7),u.d(8),u.d(7));
            prompt=u.field("给电脑上的 ChatGPT 发消息");prompt.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            prompt.setSingleLine(false);prompt.setMaxLines(5);prompt.setMinHeight(u.d(42));prompt.setMinimumHeight(u.d(42));prompt.setFilters(new InputFilter[]{new InputFilter.LengthFilter(8000)});
            prompt.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
            prompt.setBackground(null);prompt.setPadding(u.d(5),u.d(8),u.d(5),u.d(8));prompt.setTextSize(15);prompt.setText(draft);prompt.setSelection(prompt.length());
            prompt.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence c,int s,int n,int after){}public void onTextChanged(CharSequence c,int s,int before,int n){}
                public void afterTextChanged(Editable value){draft=value.toString();if(draft.isEmpty())draftContext="";else if(draftContext.isEmpty())draftContext=currentContext;updateSend();}});
            composer.addView(prompt,u.weight(1));
            LinearLayout.LayoutParams m=u.lp(MATCH,WRAP);m.setMargins(u.pad()-u.d(3),u.d(7),u.pad()-u.d(3),u.d(6));body.addView(composer,m);
            sendHint=u.text("通过电脑发送  ·  请核对目标对话",11,u.muted,false);sendHint.setGravity(Gravity.CENTER);sendHint.setPadding(u.d(10),u.d(1),u.d(10),u.d(9));body.addView(sendHint);
            updateSend();empty("正在连接电脑","正在核对设备特征码。");
            if(state!=null)render(state);
        }
    }
    private void showControl(){
        if(!frameMode||viewer==null||live==null)return;
        if(link.readOnly)viewer.live=false;
        live.setText(viewer.live?"关闭操作":"开启操作");live.setTextColor(viewer.live?Color.WHITE:u.green);live.setBackground(u.ripple(viewer.live?u.hot:u.soft,16));
        if(hint!=null)hint.setText(viewer.live?"轻点控制电脑，双指缩放。上下箭头可翻页。":"双指缩放，拖动查看。横屏可看更大的画面。");
        live.setEnabled(!link.readOnly);live.setAlpha(link.readOnly?.45f:1f);
    }
    private void switchMode(){
        if(!bound)return;
        frameMode=!frameMode;build();
    }
    private void updateSend(){
        if(!bound||frameMode||composer==null)return;
        boolean stop=state!=null&&state.optBoolean("busy")&&draft.trim().isEmpty();
        boolean ok=!offline&&!link.readOnly&&!signing&&state!=null&&(stop||(!draft.trim().isEmpty()&&state.optBoolean("canType")));
        if(send!=null)composer.removeView(send);
        send=u.icon(stop?"stop":"up",stop?"停止生成":"发送",Color.WHITE,ok?u.color("17241F","106D5A"):u.color("B8C4BE","45534D"),v->{if(stop)invokeKind("stop");else sendMessage(false);});
        send.setEnabled(ok);composer.addView(send,u.lp(42,42));
        if(sendHint!=null){
            boolean paused=link.readOnly||state!=null&&!state.optBoolean("canType");
            sendHint.setText(link.readOnly?"电脑已开启只读模式":state!=null&&state.optBoolean("draft")?"电脑上有草稿，发送前请先检查":paused?"当前没有输入框，可切到窗口查看":state!=null&&state.optBoolean("busy")?"电脑正在回复  ·  点方块可停止":"通过电脑发送  ·  请核对目标对话");
            prompt.setEnabled(!link.readOnly&&!signing);
        }
    }
    private void empty(String heading,String detail){
        if(feed==null)return;
        feed.removeAllViews();feed.setGravity(Gravity.CENTER);
        feed.addView(u.symbol("hero",u.green),u.lp(48,48));u.gap(feed,18);
        TextView h=u.text(heading,19,u.ink,true);h.setGravity(Gravity.CENTER);feed.addView(h);
        u.gap(feed,9);TextView t=u.text(detail,14,u.sub,false);t.setGravity(Gravity.CENTER);feed.addView(t);
    }
    private void drawer(){
        LinearLayout l=sheet("对话与项目");
        item(l,"new","新聊天",v->invokeKind("new"));
        item(l,"pc","查看电脑窗口",v->{if(!frameMode)switchMode();});
        u.hr(l);u.gap(l,10);
        JSONArray arr=state==null?null:state.optJSONArray("side");
        if(arr==null||arr.length()==0){l.addView(u.text("展开电脑上的侧边栏后刷新，可查看最近对话。",14,u.sub,false));if(find("sidebar")!=null)item(l,"menu","切换电脑侧边栏",v->invokeKind("sidebar"));}
        else{
            l.addView(u.text("电脑侧边栏",12,u.sub,true));u.gap(l,6);
            for(int i=0;i<arr.length();i++){JSONObject e=arr.optJSONObject(i);if(e==null)continue;
                item(l,e.optString("kind").equals("mode")?"pc":"chat",e.optString("label"),v->invoke(e));}
        }
    }
    private void menu(){
        LinearLayout l=sheet("更多操作");
        item(l,"link","连接与设备",v->connection());
        if(!frameMode&&draft.trim().length()>0)item(l,"keyboard","只填入电脑输入框",v->sendMessage(true));
        if(find("stop")!=null)item(l,"stop","停止电脑当前回复",v->invokeKind("stop"));
        if(find("back")!=null)item(l,"back","电脑返回上一页",v->invokeKind("back"));
        if(find("sidebar")!=null)item(l,"menu","切换电脑侧边栏",v->invokeKind("sidebar"));
        if(!frameMode){item(l,"up","在电脑上往上翻页",v->pageChat("up"));item(l,"down","在电脑上往下翻页",v->pageChat("down"));}
        item(l,"refresh","立即刷新",v->refresh(true));
        item(l,"shield","使用帮助",v->help());
    }
    private void connection(){
        LinearLayout l=sheet("连接与设备");
        l.addView(u.text(link.computer,20,u.ink,true));u.gap(l,8);
        l.addView(u.text(Link.isPeer(link.host)?"自动跨网  ·  加密连接":link.host+"  ·  加密连接",14,u.sub,false));u.gap(l,16);u.hr(l);u.gap(l,16);
        l.addView(u.text("电脑指纹     "+Link.shortId(link.pin),14,u.ink,false));u.gap(l,9);
        l.addView(u.text("本机特征码  "+Link.shortId(link.deviceId()),14,u.ink,false));u.gap(l,17);
        l.addView(u.text("特征码来自本机安全密钥。若手机丢失，请在电脑插件中立即解除绑定。",13,u.sub,false));u.gap(l,13);
        item(l,"refresh","重新连接",v->refresh(true));
        item(l,"link","更改电脑连接地址",v->changeAddress());
        l.addView(u.action("移除此电脑",u.warn,u.bubble,v->{
            LinearLayout q=sheet("移除此电脑？");q.addView(u.text("手机将清除连接信息。要撤销该设备的权限，请同时在电脑端点击「解除绑定」。",14,u.sub,false));u.gap(q,17);
            q.addView(u.action("确认移除",Color.WHITE,u.hot,b->{
                link.forget();bound=false;manual=false;state=null;previousHost="";draft="";draftContext="";currentContext="";frameMode=false;offline=false;
                worker.execute(()->link.release());build();
            }));
        }));
    }
    private void changeAddress(){
        LinearLayout l=sheet("更改连接地址");
        l.addView(u.text("只接受已绑定电脑的指纹。换电脑请先移除原绑定。",14,u.sub,false));u.gap(l,13);
        EditText f=u.field("电脑连接 ID 或局域网 IP 地址");l.addView(f);u.gap(l,12);
        TextView info=u.text("",13,u.warn,false);l.addView(info);
        TextView button=u.action("验证并保存",Color.WHITE,u.hot,v->{});
        button.setOnClickListener(v->{String h=normalize(f.getText().toString());if(!Link.validHost(h)){info.setText("请核对输入的地址或 ID");return;}
            info.setText("正在核对电脑指纹…");button.setEnabled(false);
            worker.execute(()->{try{link.changeHost(h);runOnUiThread(()->{closeSheet();refresh(true);});}catch(Exception e){runOnUiThread(()->{button.setEnabled(true);info.setText(Link.problem(e));});}});
        });l.addView(button);
    }
    private JSONObject find(String kind){
        JSONArray arr=state==null?null:state.optJSONArray("actions");
        if(arr!=null)for(int i=0;i<arr.length();i++){JSONObject o=arr.optJSONObject(i);if(o!=null&&o.optString("kind").equals(kind))return o;}
        return null;
    }
    private void invokeKind(String kind){
        JSONObject e=find(kind);if(e==null){notifyUser("电脑上没有找到该按钮，请切到窗口视图操作。");return;}invoke(e);
    }
    private void invoke(JSONObject e){
        JSONObject cmd=contextOp("invoke");put(cmd,"id",e.optString("id"));submitAction(cmd);
    }
    private void pageChat(String dir){JSONObject cmd=contextOp("scroll");put(cmd,"direction",dir);submitAction(cmd);}
    private void sendMessage(boolean write){
        if(draft.trim().isEmpty()||state==null||link.readOnly)return;
        if(!draftContext.isEmpty()&&!draftContext.equals(currentContext)){
            LinearLayout q=sheet("电脑已切换对话");
            q.addView(u.text("这条草稿写于另一个对话。是否改为发送到「"+state.optString("title")+"」？",15,u.sub,false));
            u.gap(q,16);q.addView(u.action(write?"确认填入":"确认发送",Color.WHITE,u.hot,v->{closeSheet();draftContext=currentContext;sendMessage(write);}));return;
        }
        JSONObject cmd=contextOp(write?"write":"send");put(cmd,"text",draft);submitAction(cmd);
    }
    private JSONObject json(String op){JSONObject o=new JSONObject();put(o,"op",op);return o;}
    private void put(JSONObject o,String k,Object val){try{o.put(k,val);}catch(Exception ignored){}}
    private JSONObject contextOp(String op){JSONObject o=json(op);put(o,"context",currentContext);return o;}
    private void submitAction(JSONObject cmd){
        if(link.readOnly){notifyUser("电脑已开启只读");return;}
        if(signing||pending!=null)return;
        if(loading){pending=()->submitAction(cmd);return;}
        String op=cmd.optString("op");signing=true;updateSend();
        request(cmd,res->{
            if(op.equals("send")||op.equals("write")){
                if(prompt!=null&&prompt.getText().toString().equals(cmd.optString("text")))prompt.setText("");
                if(op.equals("write"))notifyUser("已填入电脑输入框，尚未发送。");
            }
            if(op.equals("invoke"))lastMessages="";
            defer(240);
        });
    }
    private void defer(int ms){handler.removeCallbacks(poll);if(bound&&active)handler.postDelayed(poll,ms);}
    private void refresh(boolean explicit){
        if(!bound||!active||loading)return;
        if(explicit){fails=0;status.setText("正在重新连接…");}
        if(frameMode&&viewer.holding){defer(350);return;}
        JSONObject data=json(frameMode?"frame":"state");
        if(frameMode)put(data,"previous",viewer.token);
        request(data,res->{
            if(!frameMode){render(res);defer(state.optBoolean("busy")?1300:3100);}
            else{
                Bitmap img=nextBitmap;nextBitmap=null;
                if(img!=null||viewer.bitmap!=null)viewer.show(img,res.optString("token"));
                showControl();defer(viewer.live?1050:2400);
            }
        });
    }
    private Bitmap nextBitmap;
    private void request(JSONObject cmd,Success<JSONObject> done){
        loading=true;int rev=page;boolean isFrame=cmd.optString("op").equals("frame");
        handler.removeCallbacks(poll);boolean action=signing;
        worker.execute(()->{
            try{
                JSONObject data=link.call(cmd);
                Bitmap image=null;
                if(isFrame&&!data.isNull("image")){
                    byte[] bytes=android.util.Base64.decode(data.getString("image"),android.util.Base64.DEFAULT);
                    image=BitmapFactory.decodeByteArray(bytes,0,bytes.length);
                    if(image==null)throw new Link.Fault("no_frame");
                    data.remove("image");
                }
                final Bitmap content=image;
                runOnUiThread(()->{
                    if(rev!=page||isDestroyed())return;
                    loading=false;signing=false;offline=false;fails=0;lastRead=SystemClock.elapsedRealtime();
                    status.setText("●  "+link.computer+" 已连接");status.setTextColor(u.green);
                    screenMode.setText(link.readOnly?"只读":Link.isPeer(link.host)?"自动跨网":"局域网");
                    notice.setVisibility(View.GONE);lastProblem="";
                    nextBitmap=content;
                    try{done.apply(data);}catch(Exception e){notifyUser(Link.problem(e));defer(2500);}
                    updateSend();drain();
                });
            }catch(Exception e){runOnUiThread(()->{
                if(rev!=page||isDestroyed())return;
                loading=false;signing=false;
                String msg=Link.problem(e),key=e instanceof Link.Fault?((Link.Fault)e).kind:"network";
                if(action){notifyUser(msg);defer(800);}
                else{
                    lastProblem=key;offline=true;fails++;
                    status.setText("●  "+(key.equals("unbound")?"需要重新绑定":"连接待恢复"));status.setTextColor(u.warn);
                    notice.setVisibility(View.VISIBLE);notice.setText(msg+(key.equals("minimized")?"  点此还原":"  点此刷新"));
                    if(frameMode&&viewer!=null){viewer.live=false;showControl();}
                    if(key.equals("unbound")||key.equals("pin")||key.equals("locked")){
                        state=null;lastMessages="";currentContext="";title.setText("ChatGPT");
                        if(frameMode){viewer.bitmap=null;viewer.token="";viewer.invalidate();}
                        else empty(key.equals("locked")?"电脑已锁定":"连接受限","可在右上角的「连接与设备」中检查绑定。");
                    }
                    if(!key.equals("unbound")&&!key.equals("pin"))defer(Math.min(16000,2000*fails));
                }
                updateSend();
                if(pending!=null){pending=null;notifyUser("电脑状态已改变，请刷新后再操作。");}
            });}
        });
    }
    private void drain(){Runnable task=pending;pending=null;if(task!=null&&active)task.run();}
    private void render(JSONObject data){
        String before=currentContext;
        state=data;currentContext=data.optString("context");title.setText(data.optString("title","ChatGPT"));
        if(!before.equals(currentContext)&&!draft.isEmpty()&&draftContext.isEmpty())draftContext=before;
        JSONArray messages=data.optJSONArray("messages");
        if(messages==null)return;
        String signature=messages.toString()+"|"+currentContext;
        if(signature.equals(lastMessages))return;
        boolean atBottom=lastMessages.isEmpty()||!before.equals(currentContext)||scroller.getScrollY()+scroller.getHeight()+u.d(80)>=feed.getHeight();
        lastMessages=signature;
        if(messages.length()==0){empty("有什么可以帮忙的？","消息会发送到电脑上当前的对话。");return;}
        feed.removeAllViews();feed.setGravity(Gravity.START);
        if(data.optBoolean("earlier")){feed.addView(u.action("在电脑上查看更早内容",u.sub,u.bubble,v->pageChat("up")));u.gap(feed,13);}
        for(int i=0;i<messages.length();i++){
            JSONObject line=messages.optJSONObject(i);if(line==null)continue;
            boolean me="me".equals(line.optString("role"));
            String text=line.optString("text");
            TextView t=u.text(text,16,u.ink,false);t.setLineSpacing(u.d(4),1.04f);t.setTextIsSelectable(true);
            LinearLayout.LayoutParams params=u.lp(WRAP,WRAP);params.gravity=me?Gravity.END:Gravity.START;
            if(me){
                t.setMaxWidth((int)((getResources().getDisplayMetrics().widthPixels-2*u.pad())*.88f));
                t.setBackground(u.box(u.bubble,21));t.setPadding(u.d(15),u.d(11),u.d(15),u.d(11));
            }
            feed.addView(t,params);u.gap(feed,me?23:15);
            boolean lastOfTurn=!me&&(i==messages.length()-1||"me".equals(messages.optJSONObject(i+1).optString("role")));
            if(lastOfTurn){
                final int end=i;
                LinearLayout l=u.row();l.addView(u.icon("copy","复制回复",u.sub,0,v->{
                    StringBuilder all=new StringBuilder();
                    for(int j=end;j>=0;j--){JSONObject part=messages.optJSONObject(j);if(part==null||!"assistant".equals(part.optString("role")))break;
                        if(all.length()>0)all.insert(0,"\n\n");all.insert(0,part.optString("text"));}
                    ((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("回复",all.toString()));
                    if(Build.VERSION.SDK_INT<33)notifyUser("已复制回复");
                }),u.lp(34,34));feed.addView(l);u.gap(feed,16);
            }
        }
        if(atBottom)scroller.post(()->{if(!frameMode&&scroller!=null)scroller.scrollTo(0,feed.getHeight());});
    }
}
