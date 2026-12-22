package cn.jianlian.remote;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import cn.jianlian.net.MobileChannel;
import computer.iroh.IrohAndroid;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.Proxy;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.*;

final class Link {
    static final String ALIAS="jianlian.device.v1";
    static final int PORT=47321;
    static final class Fault extends Exception {
        final String kind;
        Fault(String type){super(type);kind=type;}
    }
    static final class PairData {
        final String host,code,pin;
        PairData(String h,String c,String p) throws Fault {
            if(!validHost(h) || c==null || !c.matches("[0-9]{8}") || p==null || !p.matches("[A-F0-9]{64}")) throw new Fault("bad_qr");
            host=h;code=c;pin=p;
        }
        static PairData parse(String raw) throws Fault {
            try {
                if(raw==null || raw.length()>300) throw new Fault("bad_qr");
                Uri u=Uri.parse(raw);
                if(!"jianlian".equals(u.getScheme())||!"pair".equals(u.getAuthority())||!"/v1".equals(u.getPath())||
                    !String.valueOf(PORT).equals(u.getQueryParameter("port"))) throw new Fault("bad_qr");
                return new PairData(u.getQueryParameter("host"),u.getQueryParameter("code"),u.getQueryParameter("pin"));
            } catch (RuntimeException e){throw new Fault("bad_qr");}
        }
    }
    private static final String PREF="local.binding";
    private final SharedPreferences prefs;
    private final AtomicReference<Socket> current=new AtomicReference<>();
    private PrivateKey privateKey;
    private String publicKey;
    private volatile String id="";
    volatile String host, pin, computer;
    volatile boolean readOnly;
    private String nonce="";
    private long obtained;
    private Session session;
    private final Object ownership=new Object();
    private volatile long generation;
    private final Context app;
    private static boolean installed;

    Link(Context ctx) {
        app=ctx.getApplicationContext();
        prefs=ctx.getSharedPreferences(PREF,Context.MODE_PRIVATE);
        host=prefs.getString("host","");pin=prefs.getString("pin","");computer=prefs.getString("name","");
    }
    boolean paired(){return validHost(host)&&pin!=null&&pin.matches("[0-9A-F]{64}");}
    String deviceId(){return id;}
    static String shortId(String s){
        if(s==null||s.length()<16)return "—";
        return s.substring(0,4)+" "+s.substring(4,8)+" "+s.substring(8,12)+" "+s.substring(12,16);
    }
    static boolean validHost(String h){
        if(isPeer(h))return true;
        if(h==null||!h.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}"))return false;
        String[] s=h.split("\\.");
        int[] n=new int[4];
        for(int i=0;i<4;i++){
            n[i]=Integer.parseInt(s[i]);
            if(n[i]>255||!Integer.toString(n[i]).equals(s[i]))return false;
        }
        return n[0]==10 || n[0]==192&&n[1]==168 || n[0]==172&&n[1]>=16&&n[1]<=31 ||
            n[0]==100&&n[1]>=64&&n[1]<=127;
    }
    static boolean isPeer(String h){
        if(h==null || h.length()>170)return false;
        if(h.matches("[0-9a-f]{64}"))return true;
        if(!h.matches("[0-9a-f]{64}@([a-z0-9.-]+\\.iroh\\.link)?,([0-9.:]+)?"))return false;
        String local=h.substring(h.indexOf(',')+1);
        if(local.isEmpty())return true;
        int colon=local.indexOf(':');
        if(colon<0||!validHost(local.substring(0,colon))||!local.substring(colon+1).matches("[1-9][0-9]{0,4}"))return false;
        return Integer.parseInt(local.substring(colon+1))<=65535;
    }
    private static synchronized void install(Context ctx) throws Fault{
        if(installed)return;
        try{IrohAndroid.installAndroidContext(ctx);installed=true;}
        catch(LinkageError e){throw new Fault("peer");}
    }
    private Socket openChannel(String h)throws Exception{
        if(!isPeer(h)){
            Socket raw=new Socket(Proxy.NO_PROXY);current.set(raw);
            try{raw.connect(new InetSocketAddress(h,PORT),5500);return raw;}
            catch(IOException e){raw.close();throw e;}
        }
        install(app);
        String id=h.substring(0,64),relay=null,local=null;
        if(h.length()>64){
            String[] parts=h.substring(65).split(",",-1);
            if(!parts[0].isEmpty())relay="https://"+parts[0]+"./";
            if(!parts[1].isEmpty())local=parts[1];
        }
        try{return MobileChannel.open(id,relay,local);}
        catch(LinkageError e){throw new Fault("peer");}
    }
    static String hash(byte[] b)throws GeneralSecurityException{
        byte[] h=MessageDigest.getInstance("SHA-256").digest(b);
        StringBuilder s=new StringBuilder();
        for(byte x:h)s.append(String.format(Locale.ROOT,"%02X",x&255));
        return s.toString();
    }
    private static String b64(byte[] b){return Base64.encodeToString(b,Base64.NO_WRAP);}
    void initKey() throws Exception {
        if(privateKey!=null)return;
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if(!ks.containsAlias(ALIAS)){
            KeyPairGenerator kpg=KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC,"AndroidKeyStore");
            kpg.initialize(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256).setUserAuthenticationRequired(false).build());
            kpg.generateKeyPair();
        }
        byte[] key=ks.getCertificate(ALIAS).getPublicKey().getEncoded();
        publicKey=b64(key);id=hash(key);
        privateKey=(PrivateKey)ks.getKey(ALIAS,null);
        if(privateKey==null)throw new Fault("key");
    }
    void forget(){
        synchronized(ownership) {
            generation++;
            host="";pin="";computer="";prefs.edit().clear().apply();
        }
        interrupt();
    }
    void interrupt(){
        Socket s=current.getAndSet(null);
        if(s!=null)try{s.close();}catch(IOException ignored){}
    }
    void release(){
        disconnect();
        if(installed)try{MobileChannel.release();}catch(LinkageError ignored){}
    }
    private void disconnect(){
        nonce="";
        if(session!=null){session.close();session=null;}
    }

    // Before manual pairing we inspect the leaf certificate only. No application data is sent on this socket.
    String inspect(String newHost)throws Exception{
        if(!validHost(newHost))throw new Fault("bad_host");
        disconnect();
        Inspector inspector=new Inspector(null);
        try(Session probe=new Session(newHost,inspector)){
            return inspector.seen;
        }
    }
    private static class Inspector implements X509TrustManager {
        final String expected;
        volatile String seen;
        Inspector(String required){expected=required;}
        public void checkClientTrusted(X509Certificate[] chain,String authType)throws CertificateException{throw new CertificateException();}
        public void checkServerTrusted(X509Certificate[] chain,String authType)throws CertificateException{
            if(chain==null || chain.length<1) throw new CertificateException();
            try{
                X509Certificate leaf=chain[0];
                leaf.checkValidity();leaf.verify(leaf.getPublicKey());
                seen=hash(leaf.getEncoded());
                if(expected!=null&&!MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),seen.getBytes(StandardCharsets.US_ASCII)))
                    throw new CertificateException("pin_mismatch");
            }catch(GeneralSecurityException e){throw new CertificateException("identity",e);}
        }
        public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
    }
    // A single persistent, pinned TLS socket. No platform proxies, redirects, or implicit retry of an action.
    private final class Session implements AutoCloseable {
        final String address,identity;
        final SSLSocket socket;
        final InputStream in;
        final OutputStream out;
        Session(String h,Inspector checker)throws Exception{
            address=h;identity=checker.expected;
            SSLContext ssl=SSLContext.getInstance("TLS");
            ssl.init(null,new TrustManager[]{checker},null);
            Socket raw=openChannel(h);
            current.set(raw);
            try {
                raw.setSoTimeout(10000);raw.setTcpNoDelay(true);
                socket=(SSLSocket)ssl.getSocketFactory().createSocket(raw,isPeer(h)?"jianlian.local":h,PORT,true);
                current.compareAndSet(raw,socket);
                socket.setEnabledProtocols(Build.VERSION.SDK_INT>=29?new String[]{"TLSv1.3","TLSv1.2"}:new String[]{"TLSv1.2"});
                socket.startHandshake();
                if(checker.seen==null) throw new Fault("pin");
                in=new java.io.BufferedInputStream(socket.getInputStream(),32768);out=socket.getOutputStream();
            }catch(Exception e){try{raw.close();}catch(Exception ignored){}
                if(e instanceof SSLHandshakeException)throw new Fault("pin");
                throw e;
            }
        }
        public void close(){current.compareAndSet(socket,null);try{socket.close();}catch(IOException ignored){}}
        private String line() throws IOException{
            StringBuilder s=new StringBuilder();
            for(int i=0;i<4096;i++){
                int b=in.read(); if(b<0)throw new IOException();
                if(b=='\n')return s.toString();
                if(b!='\r')s.append((char)b);
            }
            throw new IOException();
        }
        private void read(ByteArrayOutputStream bytes,int n)throws IOException{
            if(n<0||n>5_000_000-bytes.size())throw new IOException();
            byte[] block=new byte[Math.min(32768,n)];
            while(n>0){int l=in.read(block,0,Math.min(block.length,n));if(l<1)throw new IOException();bytes.write(block,0,l);n-=l;}
        }
        JSONObject post(String path,JSONObject json)throws Exception{
            if(identity==null)throw new Fault("pin");
            byte[] data=json.toString().getBytes(StandardCharsets.UTF_8);
            String head="POST /v1/"+path+" HTTP/1.1\r\nHost: jianlian.local\r\nContent-Type: application/json\r\nContent-Length: "+data.length+"\r\nConnection: keep-alive\r\n\r\n";
            out.write(head.getBytes(StandardCharsets.US_ASCII));out.write(data);out.flush();
            String status=line();
            if(status.startsWith("HTTP/1.1 429"))throw new Fault("busy");
            if(!status.startsWith("HTTP/1.1 200 "))throw new IOException();
            int length=-1;boolean chunked=false;
            for(int i=0;i<64;i++){
                String h=line().toLowerCase(Locale.ROOT);
                if(h.isEmpty()) break;
                if(h.startsWith("content-length:"))length=Integer.parseInt(h.substring(15).trim());
                if(h.startsWith("transfer-encoding:")&&h.contains("chunked"))chunked=true;
                if(i==63)throw new IOException();
            }
            ByteArrayOutputStream body=new ByteArrayOutputStream();
            if(!chunked)read(body,length);
            else for(int i=0;i<10000;i++){
                String header=line().split(";",2)[0].trim();
                int len=Integer.parseInt(header,16);
                if(len==0){if(!line().isEmpty())throw new IOException();break;}
                read(body,len);if(!line().isEmpty())throw new IOException();
                if(i==9999)throw new IOException();
            }
            JSONObject r=new JSONObject(new String(body.toByteArray(),StandardCharsets.UTF_8));
            if(!r.optBoolean("ok"))throw new Fault(r.optString("error","unavailable"));
            return r;
        }
    }
    JSONObject call(JSONObject args)throws Exception{
        if(!paired())throw new Fault("unbound");
        return request(host,pin,args);
    }
    void pair(PairData data)throws Exception{
        long v=generation;
        disconnect();
        JSONObject r=request(data.host,data.pin,new JSONObject().put("op","pair").put("code",data.code).put("device",Build.MODEL));
        save(v,data.host,data.pin,r);
    }
    void changeHost(String h)throws Exception{
        if(!paired() || !validHost(h))throw new Fault("bad_host");
        long v=generation;
        String expected=pin;
        disconnect();
        JSONObject r=request(h,expected,new JSONObject().put("op","ping"));
        save(v,h,expected,r);
    }
    private void save(long v,String h,String p,JSONObject r)throws Exception{
        synchronized(ownership){
            if(generation!=v)throw new Fault("cancelled");
            if(!r.getString("id").equals(id))throw new Fault("pin");
            computer=r.optString("computer","电脑");
            host=h;pin=p;
            prefs.edit().putString("host",h).putString("pin",p).putString("name",computer).apply();
        }
    }
    private JSONObject request(String h,String p,JSONObject args)throws Exception{
        initKey();
        if(!validHost(h)||p==null||p.length()!=64)throw new Fault("bad_host");
        String op=args.getString("op");
        boolean safe=op.equals("state")||op.equals("ping")||op.equals("frame");
        boolean sent=false;
        try{
            if(session==null||session.socket.isClosed()||!session.address.equals(h)||!p.equals(session.identity)||
                android.os.SystemClock.elapsedRealtime()-obtained>14000){
                disconnect();session=new Session(h,new Inspector(p));
            }
            String n=nonce;nonce="";
            if(n.isEmpty())n=session.post("challenge",new JSONObject()).getString("nonce");
            String data=b64(args.toString().getBytes(StandardCharsets.UTF_8));
            Signature sig=Signature.getInstance("SHA256withECDSA");
            sig.initSign(privateKey);
            sig.update(("JIANLIAN/1\n"+p+"\n"+n+"\n"+data).getBytes(StandardCharsets.UTF_8));
            JSONObject outer=new JSONObject().put("key",publicKey).put("signature",b64(sig.sign())).put("nonce",n).put("payload",data);
            sent=true;
            JSONObject response=session.post("rpc",outer);
            nonce=response.getString("next");obtained=android.os.SystemClock.elapsedRealtime();
            readOnly=response.optBoolean("readOnly",false);
            return response.getJSONObject("result");
        }catch(Exception e){
            disconnect();
            if(!safe&&sent && !(e instanceof Fault))throw new Fault("unknown");
            throw e;
        }
    }
    static String problem(Throwable e){
        if(e instanceof SocketTimeoutException)return "连接超时，请检查两端网络和电脑防火墙。";
        if(e instanceof SSLException)return "加密连接失败，请核对电脑指纹和两端时间。";
        if(e instanceof GeneralSecurityException)return "无法读取手机安全密钥，请解锁手机后重试。";
        if(!(e instanceof Fault))return "暂时连不上电脑，请检查地址、网络和电脑端是否已开启。";
        switch(((Fault)e).kind){
            case "key":return "请解锁手机后重试设备验证。";
            case "peer":return "当前系统无法加载跨网组件，可改用局域网配对。";
            case "bad_host":return "请输入电脑端显示的连接 ID 或局域网地址，不带端口。";
            case "bad_qr":return "请扫描电脑端「简连」生成的一次性二维码。";
            case "wrong_code":return "配对码不对，请重新核对。连续输错 5 次会失效。";
            case "no_code":return "配对码已使用、已失效或未开启，请在电脑上重新生成。";
            case "pin":return "电脑身份验证失败。请检查电脑指纹和两端时间，切勿跳过核对。";
            case "unbound":return "电脑未授权此手机，或绑定已被解除。请重新配对。";
            case "too_many":return "电脑已绑定 5 台手机，请先解除不再使用的设备。";
            case "readonly":return "电脑已开启只读模式。";
            case "busy":return "电脑正在处理请求，请稍后再试。";
            case "changed":return "电脑窗口或对话已变化，请刷新后再操作。";
            case "closed":return "所选窗口已关闭。请在电脑端停止连接，重新选择窗口。";
            case "minimized":return "电脑上的 ChatGPT 已最小化。";
            case "locked":return "电脑已锁屏，请在电脑上解锁后继续。";
            case "no_frame":return "暂时无法获取窗口画面，请还原电脑窗口或切回聊天。";
            case "no_editor":return "未识别到聊天输入框，请在窗口视图中打开对话。";
            case "check_draft":return "未确认发送。请在窗口中检查输入框和发送按钮，避免重复发送。";
            case "draft":return "保留了电脑上的草稿。请先在电脑上处理，或用窗口视图检查。";
            case "protected":return "窗口边缘和系统标题栏不支持操作。";
            case "layout":return "无法重排当前界面，请切到窗口视图。";
            case "expired":return "请求已过期，请刷新。";
            case "unknown":return "连接中断，操作结果未知。请先查看电脑上的结果，避免重复提交。";
            default:return "暂时无法完成操作，请刷新重试。";
        }
    }
}
