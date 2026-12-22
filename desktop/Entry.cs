using System.Windows.Forms;
using System.Drawing;
using System.Drawing.Drawing2D;
using QRCoder;

namespace Jianlian;

internal static class Entry
{
    [STAThread]
    private static void Main(string[] args)
    {
        if(args.Length==1 && args[0]=="--mcp"){Plugin.Run().GetAwaiter().GetResult();return;}
        Application.SetHighDpiMode(HighDpiMode.PerMonitorV2);
        Application.EnableVisualStyles();
        Application.SetCompatibleTextRenderingDefault(false);
        using var single = new Mutex(true,@"Local\JianlianChatBridge-1",out bool first);
        if(!first) {LocalPanel.Request(2,1500).GetAwaiter().GetResult();return;}
        try
        {
            using var pairing=new Pairing(Locations.Data);
            using var form=new Hub(pairing);
            Application.Run(form);
        }
        catch (Exception)
        {
            MessageBox.Show("无法启动简连。请确认文件完整，并使用原来的 Windows 用户帐户打开。若本机绑定文件损坏，可按说明备份后重新绑定。","简连",MessageBoxButtons.OK,MessageBoxIcon.Warning);
        }
    }
}

internal sealed class Hub : Form
{
    private static readonly Color Ink=Color.FromArgb(24,39,36), Faint=Color.FromArgb(93,108,104), Teal=Color.FromArgb(13,114,93), Mint=Color.FromArgb(226,244,237), Linen=Color.FromArgb(245,247,244), Danger=Color.FromArgb(170,58,41);
    private readonly Pairing auth;
    private Server? server;
    private Peer? peer;
    private LocalPanel? panel;
    private DateTime started;
    private readonly ComboBox windows=new(), networks=new(), devices=new();
    private readonly Button toggle=new(), issue=new(), revoke=new(), refresh=new(), cancel=new();
    private readonly Label status=new(), help=new(), digits=new(), countdown=new(), deviceInfo=new(), address=new(), last=new(), qrEmpty=new(), trustLabel=new();
    private readonly CheckBox readOnly=new();
    private readonly PictureBox qr=new();
    private readonly System.Windows.Forms.Timer timer=new(){Interval=1000};
    private bool working,closing;
    private string? currentCode,seenId;
    private DateTime lastSeen;
    private static Font Ui(float size, bool bold=false)=>new("Microsoft YaHei UI",size,bold?FontStyle.Bold:FontStyle.Regular,GraphicsUnit.Point);
    private static T Add<T>(Control parent,T control,int x,int y,int w,int h) where T:Control
    {
        control.SetBounds(x,y,w,h);parent.Controls.Add(control);return control;
    }
    private static Label TextAt(Control parent,string caption,int x,int y,int w,int h,float size=10,bool bold=false,Color? fg=null,Label? label=null,ContentAlignment align=ContentAlignment.MiddleLeft)
    {
        var l=label??new Label();
        l.Text=caption;l.Font=Ui(size,bold);l.ForeColor=fg??Ink;l.TextAlign=align;l.AutoEllipsis=true;
        return Add(parent,l,x,y,w,h);
    }
    private static void Btn(Control parent,Button b,string caption,int x,int y,int w,int h,bool strong=false)
    {
        b.Text=caption;b.FlatStyle=FlatStyle.Flat;b.FlatAppearance.BorderSize=0;b.BackColor=strong?Teal:Mint;
        b.ForeColor=strong?Color.White:Teal;b.Font=Ui(10,true);b.Cursor=Cursors.Hand;
        Add(parent,b,x,y,w,h);
    }
    private static void SelectBox(Control parent,ComboBox c,int x,int y,int w)
    {
        c.DropDownStyle=ComboBoxStyle.DropDownList;c.FlatStyle=FlatStyle.System;c.Font=Ui(10);
        Add(parent,c,x,y,w,31);
    }
    internal Hub(Pairing pairing)
    {
        auth=pairing;
        SuspendLayout();
        Text="简连  ·  ChatGPT 手机插件";
        Icon=Icon.ExtractAssociatedIcon(Application.ExecutablePath);
        BackColor=Linen; ForeColor=Ink; Font=Ui(10);
        FormBorderStyle=FormBorderStyle.FixedSingle;MaximizeBox=false;
        StartPosition=FormStartPosition.CenterScreen;
        AutoScaleDimensions=new SizeF(96,96);AutoScaleMode=AutoScaleMode.Dpi;
        ClientSize=new Size(836,615);
        var logo=Add(this,new PictureBox{Image=Icon?.ToBitmap(),SizeMode=PictureBoxSizeMode.Zoom},25,21,40,40);
        TextAt(this,"简连",78,12,110,34,17,true);
        TextAt(this,"ChatGPT 插件   /   手机连接",79,44,400,22,9,false,Faint);
        TextAt(this,"●   未开启",571,20,238,40,11,true,Faint,status,ContentAlignment.MiddleRight);
        var left=Add(this,new Panel{BackColor=Color.White},26,84,446,319);
        TextAt(left,"连接设置",22,12,240,39,13,true);
        Btn(left,refresh,"刷新",341,14,81,33);
        TextAt(left,"共享窗口",23,58,340,21,9,true,Faint);
        SelectBox(left,windows,24,84,398);
        TextAt(left,"连接网络",23,123,340,22,9,true,Faint);
        SelectBox(left,networks,24,150,398);
        TextAt(left,"",22,182,405,41,9,false,Faint,help);
        readOnly.Text="只读模式，允许查看，禁止手机操作";readOnly.ForeColor=Ink;readOnly.Font=Ui(9);
        Add(left,readOnly,23,223,400,28);
        Btn(left,toggle,"开启连接",24,260,398,42,true);
        var right=Add(this,new Panel{BackColor=Color.White},488,84,322,486);
        TextAt(right,"绑定手机",20,12,192,39,13,true);
        Btn(right,cancel,"取消配对",204,15,94,31);
        qr.SizeMode=PictureBoxSizeMode.Zoom;qr.BackColor=Color.White;qr.Visible=false;
        Add(right,qr,47,55,228,228);
        TextAt(right,"先选择窗口和网络\n再开启连接",35,58,252,211,11,true,Faint,qrEmpty,ContentAlignment.MiddleCenter);
        qrEmpty.BackColor=Linen;qrEmpty.BringToFront();
        TextAt(right,"",9,276,304,42,19,true,Teal,digits,ContentAlignment.MiddleCenter);
        TextAt(right,"",9,319,304,26,9,false,Faint,countdown,ContentAlignment.MiddleCenter);
        TextAt(right,"",10,353,302,24,10,true,Ink,address,ContentAlignment.MiddleCenter);
        address.Cursor=Cursors.Hand;
        address.Click+=(_,_)=>{
            if(peer?.Node is string node)MessageBox.Show(this,"手动绑定时，可把下面的电脑连接 ID 输入手机。扫码可自动填写。\n\n"+node+"\n\n请另外核对电脑指纹和一次性配对码。","电脑连接 ID");
        };
        TextAt(right,"",8,380,306,23,8.8f,false,Faint,trustLabel,ContentAlignment.MiddleCenter);
        Btn(right,issue,"生成一次性配对码",22,420,278,43);
        var bottom=Add(this,new Panel{BackColor=Color.White},26,419,446,151);
        TextAt(bottom,"已绑定设备",22,9,210,33,12,true);
        TextAt(bottom,"",192,9,230,33,9,false,Teal,last,ContentAlignment.MiddleRight);
        SelectBox(bottom,devices,24,51,293);
        Btn(bottom,revoke,"解除绑定",329,48,93,33);
        revoke.ForeColor=Danger;revoke.BackColor=Color.FromArgb(253,239,234);
        TextAt(bottom,"",22,89,405,49,9,false,Faint,deviceInfo);
        TextAt(this,"仅连接所选窗口。最小化简连可保持连接，关闭简连会断开所有手机。",26,576,780,33,9,false,Faint);
        refresh.Click+=(_,_)=>RefreshSources();
        toggle.Click+=async (_,_)=>await Toggle();
        issue.Click+=(_,_)=>auth.Issue();
        cancel.Click+=(_,_)=>auth.Cancel();
        readOnly.CheckedChanged+=(_,_)=>{if(server!=null)server.ReadOnly=readOnly.Checked;Tick();};
        networks.SelectedIndexChanged+=(_,_)=>Hint();
        devices.SelectedIndexChanged+=(_,_)=>DeviceChanged();
        revoke.Click+=(_,_)=>Revoke();
        auth.Changed+=OnChanged;
        timer.Tick+=(_,_)=>Tick();
        Shown+=(_,_)=>{RefreshSources();LoadDevices();Tick();timer.Start();panel=new LocalPanel(PanelCommand);};
        FormClosing+=async (_,e)=>
        {
            if(closing) return;
            if(working){e.Cancel=true;return;}
            closing=true;
            timer.Stop();auth.Changed-=OnChanged;panel?.Dispose();
            if(server!=null)
            {
                e.Cancel=true;
                try{await server.DisposeAsync();}catch{}
                var old=peer;peer=null;
                if(old!=null)await Task.Run(old.Dispose);
                server=null;BeginInvoke(Close);
            }
        };
        FormClosed+=(_,_)=>{qr.Image?.Dispose();logo.Image?.Dispose();timer.Dispose();};
        ResumeLayout();
    }

    private void Post(Action a) {if(!closing && IsHandleCreated && !IsDisposed) try{BeginInvoke(a);}catch(InvalidOperationException){}}
    private Task<PhoneStatus> PanelCommand(string command)
    {
        var result=new TaskCompletionSource<PhoneStatus>(TaskCreationOptions.RunContinuationsAsynchronously);
        Post(async ()=>
        {
            try
            {
                if(command=="show"){Show();WindowState=FormWindowState.Normal;Activate();BringToFront();}
                if(command=="pause" && server!=null && !working)await Toggle();
                result.TrySetResult(new(server!=null||working,server!=null && seenId!=null && (DateTime.UtcNow-lastSeen).TotalSeconds<12,
                    auth.Devices.Length,readOnly.Checked,peer?.Online==true));
            }
            catch(Exception e){result.TrySetException(e);}
        });
        return result.Task;
    }
    private void OnChanged()=>Post(()=>{LoadDevices();Tick();});
    private void LoadDevices()
    {
        var before=(devices.SelectedItem as BoundDevice)?.Id;
        devices.DisplayMember="Name";
        devices.Items.Clear();devices.Items.AddRange(auth.Devices);
        if(devices.Items.Count>0)
            devices.SelectedItem=devices.Items.Cast<BoundDevice>().FirstOrDefault(item=>item.Id==before)??devices.Items[^1];
        DeviceChanged();
    }
    private void DeviceChanged()
    {
        var d=devices.SelectedItem as BoundDevice;
        revoke.Enabled=d!=null;
        deviceInfo.Text=d==null?"暂无设备。首次绑定需使用右侧的一次性配对码。":
         "设备特征码   "+Wire.Group(d.Id[..16])+"\n绑定时间      "+d.Created.LocalDateTime.ToString("yyyy-MM-dd  HH:mm");
    }
    private void Revoke()
    {
        if(devices.SelectedItem is not BoundDevice d) return;
        if(MessageBox.Show(this,"解除与 "+d.Name+" 的绑定？\n手机将立即失去访问权限，需要重新配对。","解除绑定",MessageBoxButtons.OKCancel,MessageBoxIcon.Warning)!=DialogResult.OK) return;
        try{auth.Revoke(d.Id);if(d.Id==seenId) seenId=null;}catch{MessageBox.Show(this,"保存失败，请先停止连接并检查本机存储。");}
    }
    private void RefreshSources()
    {
        if(server!=null) return;
        var old=(networks.SelectedItem as Endpoint)?.Address;var before=(windows.SelectedItem as Target)?.Handle;
        windows.Items.Clear();networks.Items.Clear();
        try
        {
            windows.Items.AddRange(Target.Find().ToArray());
            networks.Items.Add(new Endpoint(IPAddress.Loopback,"自动跨网 · 推荐",false));
            networks.Items.AddRange(Endpoint.List().ToArray());
            if(windows.Items.Count>0)windows.SelectedItem=windows.Items.Cast<Target>().FirstOrDefault(w=>w.Handle==before)??windows.Items[0];
            if(networks.Items.Count>0)networks.SelectedItem=networks.Items.Cast<Endpoint>().FirstOrDefault(n=>n.Address.Equals(old))??networks.Items[0];
        }
        catch {help.Text="获取网络或窗口失败，稍后点击刷新。";}
        Hint();
    }
    private void Hint()
    {
        if(windows.Items.Count==0)help.Text="请先打开这台电脑的 ChatGPT 窗口，再点击刷新。";
        else if(networks.SelectedItem is not Endpoint ep) help.Text="未找到可用网络，请联网后刷新。";
        else if(IPAddress.IsLoopback(ep.Address))help.Text="手机可用移动数据。优先直连，必要时使用 iroh 加密中继。";
        else help.Text=ep.Overlay?"两端都要连接同一 Tailscale 网络。":"仅限同一局域网，不使用公共中继。";
        toggle.Enabled=!working && (server!=null || windows.SelectedItem!=null && networks.SelectedItem!=null);
    }
    private async Task Toggle()
    {
        if(working) return;
        working=true;
        toggle.Enabled=false;refresh.Enabled=false;windows.Enabled=false;networks.Enabled=false;
        try
        {
            if(server!=null)
            {
                var previous=server;server=null;
                await previous.DisposeAsync();
                var running=peer;peer=null;
                if(running!=null)await Task.Run(running.Dispose);
                seenId=null;
            }
            else if (windows.SelectedItem is Target target && networks.SelectedItem is Endpoint net)
            {
                target.Check(true);
                var next=new Server(auth,new WindowLink(target)){ReadOnly=readOnly.Checked};
                next.Seen+=id=>Post(()=>{if(server==next){lastSeen=DateTime.UtcNow;seenId=id;}});
                var usePeer=IPAddress.IsLoopback(net.Address);
                await next.Start(net.Address,usePeer?0:Wire.Port);
                if(usePeer)
                {
                    try{peer=new Peer(Locations.Channel,Locations.Data,next.Port);started=DateTime.UtcNow;}
                    catch{await next.DisposeAsync();throw;}
                }
                server=next;
                if(auth.Devices.Length==0) auth.Issue();
            }
        }
        catch(LinkError e) {MessageBox.Show(this,e.Key=="locked"?"请先解锁本机桌面。":"窗口已关闭，请点击刷新后重选。","简连");}
        catch(Exception) {MessageBox.Show(this,"无法开启连接。请确认所选网络仍在线、端口 47321 可用，再刷新重试。","简连");}
        finally
        {
            working=false;
            windows.Enabled=networks.Enabled=refresh.Enabled=server==null;
            Hint();Tick();
        }
    }
    private void Tick()
    {
        if(closing)return;
        bool on=server!=null;
        string? host=peer!=null?peer.Host:(networks.SelectedItem as Endpoint)?.Address.ToString();
        bool waiting=peer!=null && (peer.Exited || peer.Host==null || (!peer.Online && (DateTime.UtcNow-started).TotalSeconds<9));
        status.Text=on?(readOnly.Checked?"●   已开启  ·  只读":"●   已开启  ·  可操作"):"●   未开启";
        status.ForeColor=on?Teal:Faint;
        last.Text=on && seenId!=null && (DateTime.UtcNow-lastSeen).TotalSeconds<12?"●  手机在线":"";
        toggle.Text=on?"停止连接":"开启连接";
        toggle.BackColor=on?Ink:Teal;
        var ticket=auth.Ticket;
        issue.Enabled=on && !working;
        cancel.Visible=ticket!=null && on;
        address.Text=on?(peer!=null?(peer.Exited?"联网组件已退出":peer.Online?"跨网就绪  ·  查看连接 ID":waiting?"正在建立连接…":"中继暂时不可用"):host+":"+Wire.Port):"";
        if(peer!=null)help.Text=peer.Exited?"启动失败。请停止后重新开启，也可以选择局域网。":
            peer.Online?"手机可用移动数据。连接已加密，优先直连。":
            waiting?"正在建立加密连接，无需安装其他联网软件。":"请检查电脑网络。扫码可尝试局域网直连，跨网连接尚未确认。";
        trustLabel.Text=on?"电脑指纹   "+Wire.Group(auth.Pin[..16]):"";
        if(!on || ticket==null || waiting)
        {
            if(qr.Image!=null){var old=qr.Image;qr.Image=null;old.Dispose();}
            currentCode=null;
            qrEmpty.Text=on?(auth.Devices.Length>0?"已绑定手机可直接连接\n\n添加设备时生成新配对码":"等待绑定\n\n请生成一次性配对码"):"先选择窗口和网络\n再开启连接";
            if(waiting)qrEmpty.Text=peer?.Exited==true?"请停止后重试":"正在准备连接…";
            qr.Visible=false;qrEmpty.Visible=true;digits.Text="";countdown.Text=on?"在手机「简连」中扫描二维码":"";
            issue.Text="生成一次性配对码";return;
        }
        int left=Math.Max(0,(int)Math.Ceiling((ticket.Until-DateTimeOffset.UtcNow).TotalSeconds));
        countdown.Text=$"仅限本人扫码    ·    {left/60:D2}:{left%60:D2} 后失效";
        issue.Text="刷新配对码";
        if(currentCode==ticket.Code+host) return;
        currentCode=ticket.Code+host;
        qrEmpty.Visible=false;qr.Visible=true;
        digits.Text=Wire.Group(ticket.Code);
        string data=$"jianlian://pair/v1?host={Uri.EscapeDataString(host!)}&port={Wire.Port}&pin={auth.Pin}&code={ticket.Code}";
        using var generator=new QRCodeGenerator();
        using var code=generator.CreateQrCode(data,QRCodeGenerator.ECCLevel.M);
        using var png=new PngByteQRCode(code);
        using var bytes=new MemoryStream(png.GetGraphic(8));
        using var original=Image.FromStream(bytes);
        var img=new Bitmap(original);
        var oldQr=qr.Image;qr.Image=img;oldQr?.Dispose();
    }
}
