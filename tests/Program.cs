using Jianlian;
using System.Text;
using System.Net;
using System.Net.Http;
using System.Net.Http.Json;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Text.Json;
using System.Security.Cryptography;
using System.Windows.Forms;
using System.IO;
using Ui=System.Windows.Forms.Application;
using HostEndpoint=Jianlian.Endpoint;

internal class Test
{
    static int count;
    static void Check(bool ok,string title)
    {
        if(!ok) throw new Exception("Failed: "+title);
        Console.WriteLine("PASS "+title);count++;
    }
    static string Folder()
    {
        var f=Path.Combine(Path.GetTempPath(),"jl-tests-",Guid.NewGuid().ToString("N"));
        Directory.CreateDirectory(f);return f;
    }
    static JsonElement Message(ECDsa key,string pin,string nonce,object data)
    {
        string payload=Convert.ToBase64String(JsonSerializer.SerializeToUtf8Bytes(data));
        byte[] signed=Encoding.UTF8.GetBytes("JIANLIAN/1\n"+pin+"\n"+nonce+"\n"+payload);
        return JsonSerializer.SerializeToElement(new {nonce, payload,key=key.ExportSubjectPublicKeyInfo(), signature=key.SignData(signed,HashAlgorithmName.SHA256,DSASignatureFormat.Rfc3279DerSequence)});
    }
    class Clock : TimeProvider
    {
        internal DateTimeOffset Now=DateTimeOffset.UtcNow;
        public override DateTimeOffset GetUtcNow()=>Now;
    }
    [STAThread]
    public static void Main(string[] args)
    {
        Ui.SetHighDpiMode(HighDpiMode.PerMonitorV2);Ui.EnableVisualStyles();
        if(args.Length>0 && args[0]=="probe")
        {
            var targets=Target.Find();
            Console.WriteLine("ChatGPT windows "+targets.Count);
            Console.WriteLine("Private adapters "+HostEndpoint.List().Count+", overlay "+HostEndpoint.List().Count(n=>n.Overlay));
            foreach(var target in targets)
            {
                var link=new WindowLink(target);
                Console.WriteLine(link.Diagnostics());
                Console.WriteLine(link.Diagnostics());
            }
            if(targets.Count==0)Environment.ExitCode=1;
            return;
        }
        if(args.Length>0 && args[0]=="preview")
        {
            using var auth=new Pairing(Folder());
            using var h=new Hub(auth);
            h.Show();Ui.DoEvents();
            using var image=new Bitmap(h.Width,h.Height);
            h.DrawToBitmap(image,new Rectangle(0,0,h.Width,h.Height));
            image.Save(args[1],System.Drawing.Imaging.ImageFormat.Png);
            h.Close();
            return;
        }
        if(args.Length>0 && args[0]=="fixture"){Fixture(args[1],args.Length>2?args[2]:null).GetAwaiter().GetResult();return;}
        Run().GetAwaiter().GetResult();
    }
    static async Task Run()
    {
        var clock=new Clock();
        string dir=Folder();
        using var phone=ECDsa.Create(ECCurve.NamedCurves.nistP256);
        using var second=ECDsa.Create(ECCurve.NamedCurves.nistP256);
        string id=Wire.Hash(phone.ExportSubjectPublicKeyInfo());
        string savePin;
        using(var a=new Pairing(dir,clock))
        {
            savePin=a.Pin;
            a.SetRunning(true);
            void Reject(JsonElement msg,string error,string title)
            {
                try{a.Authorize(msg);throw new Exception("unexpected allow "+title);}
                catch(LinkError ex){Check(ex.Key==error,title);}
            }
            JsonElement Sign(object o)=>Message(phone,a.Pin,a.Challenge(),o);
            Reject(Sign(new {op="state"}),"unbound","unknown device cannot read");
            Reject(Sign(new {op="send",text="demo"}),"unbound","unknown device cannot control");
            Reject(Sign(new {op="pair",code="00000000"}),"no_code","pairing closed by default");
            a.Issue();var ticket=a.Ticket!;
            Check(ticket.Code.Length==8,"8 digit pairing code");
            var wrong=ticket.Code=="00000000"?"00000001":"00000000";
            for(int i=0;i<5;i++) Reject(Sign(new {op="pair",code=wrong}),i==4?"no_code":"wrong_code","failed attempts "+(i+1));
            Reject(Sign(new {op="pair",code=ticket.Code}),"no_code","limit invalidates old code");
            a.Issue();ticket=a.Ticket!;
            clock.Now=clock.Now.AddMinutes(5);
            Reject(Sign(new {op="pair",code=ticket.Code}),"no_code","five minute expiry");
            var late=Sign(new {op="state"});clock.Now=clock.Now.AddSeconds(91);
            Reject(late,"expired","old challenge expires");
            a.Issue();ticket=a.Ticket!;
            var request=Sign(new {op="pair",code=ticket.Code,device="测试手机"});
            var bound=a.Authorize(request);
            Check(bound.Id==id && a.Devices.Length==1 && a.Ticket==null,"successful binding consumes code");
            Reject(request,"expired","challenge cannot be reused");
            Reject(Message(second,a.Pin,a.Challenge(),new {op="pair",code=ticket.Code}),"no_code","second phone cannot reuse code");
            Reject(Message(phone,new string('A',64),a.Challenge(),new {op="state"}),"bad_signature","request for another computer rejected");
            Reject(Message(second,a.Pin,a.Challenge(),new{op="frame"}),"unbound","another key cannot read frames");
            Check(a.Authorize(Sign(new{op="state"})).Id==id,"automatic proof of device key");
            a.SetRunning(false);
            Check(!a.IsBound(id),"pause rejects bound device");
        }
        using(var a=new Pairing(dir,clock))
        {
            Check(a.Pin==savePin && a.Devices.Single().Id==id,"encrypted binding persists across restart");
            var fake=new FixtureWindow();
            await using var s=new Server(a,fake);
            await s.Start(IPAddress.Loopback,0);
            Check(s.Port>0,"HTTPS server listening");
            using var handler=new HttpClientHandler{UseProxy=false,ServerCertificateCustomValidationCallback=(_,c,_,_)=>c!=null&&Wire.Hash(c.RawData)==a.Pin};
            using var client=new HttpClient(handler){BaseAddress=new Uri("https://127.0.0.1:"+s.Port)};
            async Task<JsonElement> Post(string route,object data)
            {
                using var r=await client.PostAsJsonAsync("/v1/"+route,data);
                r.EnsureSuccessStatusCode();return await r.Content.ReadFromJsonAsync<JsonElement>();
            }
            async Task<JsonElement> Rpc(object data)
            {
                var n=await Post("challenge",new{});
                return await Post("rpc",Message(phone,a.Pin,n.GetProperty("nonce").GetString()!,data));
            }
            Check((await Rpc(new{op="state"})).GetProperty("ok").GetBoolean(),"TLS signed request round-trip");
            Check((await Rpc(new{op="arbitrary"})).Get("error")=="invalid","unknown operation rejected");
            s.ReadOnly=true;
            Check((await Rpc(new{op="send",text="test"})).Get("error")=="readonly","read-only blocks sending");
            Check((await Rpc(new{op="tap"})).Get("error")=="readonly","read-only blocks pointer input");
            using var get=await client.GetAsync("/v1/rpc");
            Check(get.StatusCode==HttpStatusCode.NotFound,"GET requests rejected");
            using var req=new HttpRequestMessage(HttpMethod.Post,"/v1/challenge"){Content=JsonContent.Create(new{})};
            req.Headers.Add("Origin","https://example.invalid");
            using var cors=await client.SendAsync(req);
            Check(cors.StatusCode==HttpStatusCode.NotFound,"browser origin rejected");
            s.ReadOnly=false;
            Check((await Rpc(new{op="send",text="中文测试"})).GetProperty("ok").GetBoolean() && fake.Echo=="中文测试","UTF-8 payload intact");
            a.Revoke(id);
            Check((await Rpc(new{op="state"})).Get("error")=="unbound","revoked phone immediately denied");
        }
        using(var a=new Pairing(dir)){Check(a.Devices.Length==0,"revocation persists");}
        Check(HostEndpoint.IsTail(IPAddress.Parse("100.104.1.2")) && !HostEndpoint.IsTail(IPAddress.Parse("100.128.0.0")),"overlay range");
        Check(HostEndpoint.IsLan(IPAddress.Parse("172.31.12.19")) && !HostEndpoint.IsLan(IPAddress.Parse("172.32.0.1")) && !HostEndpoint.IsLan(IPAddress.Parse("8.8.8.8")),"no public binding");
        Console.WriteLine($"Passed {count} checks.");
    }
    static async Task Fixture(string path,string? peerHome)
    {
        Directory.CreateDirectory(path);
        using var a=new Pairing(Folder());
        var fake=new FixtureWindow();
        await using var server=new Server(a,fake);
        await server.Start(IPAddress.Loopback,peerHome==null?Wire.Port:0);
        using var peer=peerHome!=null?new Peer(peerHome,Folder(),server.Port):null;
        a.Issue();
        string file=Path.Combine(path,"fixture.json");
        void Report()=>File.WriteAllText(file,JsonSerializer.Serialize(new {code=a.Ticket?.Code,pin=a.Pin,devices=a.Devices.Length,echo=fake.Echo,action=fake.Last,readOnly=server.ReadOnly,host=peer?.Host,online=peer?.Online}));
        Report();
        for(int i=0;i<24000;i++)
        {
            var cmd=Path.Combine(path,"command");
            if(File.Exists(cmd))
            {
                string c=File.ReadAllText(cmd).Trim();
                File.Delete(cmd);
                if(c=="quit")break;
                if(c=="issue")a.Issue();
                if(c=="revoke")foreach(var d in a.Devices)a.Revoke(d.Id);
                if(c=="read")server.ReadOnly=true;
                if(c=="write")server.ReadOnly=false;
                if(c=="reset"){fake.Echo="";fake.Last="";}
            }
            if(i%4==0)Report();
            await Task.Delay(250);
        }
        File.Delete(file);
    }
    class FixtureWindow:IWindowLink
    {
        public string Echo="";
        public string Last="";
        string title="河畔的三个小时";
        byte[]? image;
        private byte[] Frame()
        {
            using var b=new Bitmap(1360,840);
            using var g=Graphics.FromImage(b);g.Clear(Color.White);
            using var small=new Font("Microsoft YaHei UI",14);
            using var big=new Font("Microsoft YaHei UI",20,FontStyle.Bold);
            g.FillRectangle(Brushes.WhiteSmoke,0,0,310,840);
            g.DrawString("ChatGPT",big,Brushes.Black,34,42);
            g.DrawString("＋  新聊天\n\n     搜索\n\n     Codex\n\n\n     项目\n\n     河畔的三个小时\n\n     旅行笔记",small,Brushes.Black,31,120);
            g.DrawString(title,big,Brushes.Black,360,42);
            g.FillRectangle(Brushes.WhiteSmoke,718,145,520,66);
            g.DrawString("给我安排一段沿河散步的路线。",small,Brushes.Black,752,164);
            g.DrawString("沿着河岸慢慢走，给傍晚留一点空白。",big,Brushes.Black,424,272);
            g.DrawString("16:00   从旧码头出发，沿河往北。\n\n17:00   在桥边的小店停一停。\n\n18:00   到西岸等日落。",small,Brushes.Black,424,337);
            g.DrawRectangle(Pens.DarkGray,404,688,840,86);
            g.DrawString("给 ChatGPT 发消息",small,Brushes.Gray,430,714);
            return Win.Jpeg(b);
        }
        public object Execute(JsonElement input)
        {
            var op=input.Get("op");
            if(op=="frame")return new{image=input.Get("previous")=="frame-1"?null:image??=Frame(),width=1360,height=840,token="frame-1"};
            if(op=="state")
            {
                List<Line> lines=[new("me","周末有三个小时，想沿着河边走走，也想看一场日落。帮我排个轻松的路线吧。"),
                  new("assistant","可以把最好的光线留给最后一段。从旧码头出发，沿东岸往北走，最后过桥到西岸。"),
                  new("assistant","16:00　旧码头 → 林荫道\n沿河慢慢走，看看岸边的旧仓库。"),
                  new("assistant","17:00　石桥边的咖啡馆\n靠窗坐一会儿，等阳光变柔和。"),
                  new("assistant","18:00　西岸观景台\n过桥后向左走，沿着木栈道找一张能看见河面的长椅。")];
                if(Echo.Length>0){lines.Add(new("me",Echo));lines.Add(new("assistant","已收到，手机与电脑的测试连接正常。"));}
                return new Snapshot(title,"context-1",lines,[new("mode","Codex","mode"),new("a","河畔的三个小时","thread"),new("b","旅行笔记","thread"),new("c","把照片整理成月历","thread")],[new("new","新聊天","new"),new("back","返回","back")],true,false,false,false);
            }
            Last=op;
            if(op=="send"||op=="write")Echo=input.Get("text",8000);
            if(op=="invoke"){Last=input.Get("id");title=Last switch {"b"=>"旅行笔记","mode"=>"Codex","new"=>"新聊天",_=>"河畔的三个小时"};}
            return new{done=true};
        }
    }
}
