using System.Drawing;
using System.Drawing.Imaging;
using System.Runtime.InteropServices;
using System.Text.RegularExpressions;

namespace Jianlian;

internal record Target(IntPtr Handle, int Pid, string Label)
{
    public override string ToString() => Label;
    internal static List<Target> Find()
    {
        var result = new List<Target>();
        Win.EnumWindows((hwnd,_) =>
        {
            if (!Win.IsWindowVisible(hwnd) || Win.GetWindow(hwnd,4)!=0) return true;
            Win.GetWindowThreadProcessId(hwnd,out int pid);
            try
            {
                using var p = Process.GetProcessById(pid);
                if (!p.ProcessName.Equals("ChatGPT",StringComparison.OrdinalIgnoreCase)) return true;
                var file = p.MainModule?.FileName ?? "";
                string programs = Environment.GetFolderPath(Environment.SpecialFolder.ProgramFiles);
                if (!file.StartsWith(programs+@"\WindowsApps\", StringComparison.OrdinalIgnoreCase) &&
                    !Regex.IsMatch(file,@"^[A-Za-z]:\\WindowsApps\\", RegexOptions.IgnoreCase)) return true;
                if (!Regex.IsMatch(file,@"\\WindowsApps\\OpenAI\.(Codex|ChatGPT)(-Desktop)?_[^\\]+__2p2nqsd0c76g0\\(app\\)?ChatGPT\.exe$",RegexOptions.IgnoreCase)) return true;
                string title = Win.Title(hwnd);
                if (title.Length==0 || !Win.GetClientRect(hwnd,out var rc) || rc.W<320 || rc.H<200) return true;
                result.Add(new Target(hwnd,pid,"ChatGPT  ·  "+(title.Length>48 ? title[..48]+"…" : title)));
            }
            catch { /* Other processes can exit or be protected while enumerating. */ }
            return true;
        },0);
        return result;
    }
    internal void Check(bool allowMinimized=false)
    {
        if (!Win.IsWindowVisible(Handle) || Win.GetWindowThreadProcessId(Handle,out int current)==0 || current!=Pid)
            throw new LinkError("closed");
        if (!Win.DesktopAvailable()) throw new LinkError("locked");
        if (!allowMinimized && Win.IsIconic(Handle)) throw new LinkError("minimized");
    }
}

internal static class Win
{
    [StructLayout(LayoutKind.Sequential)]
    internal struct Rect
    {
        internal int Left, Top, Right, Bottom;
        internal int W => Right-Left;
        internal int H => Bottom-Top;
    }
    internal delegate bool EnumProc(IntPtr hwnd,IntPtr arg);
    [DllImport("user32.dll")] internal static extern bool EnumWindows(EnumProc callback,IntPtr arg);
    [DllImport("user32.dll")] internal static extern bool IsWindowVisible(IntPtr hwnd);
    [DllImport("user32.dll")] internal static extern bool IsIconic(IntPtr hwnd);
    [DllImport("user32.dll")] internal static extern bool GetClientRect(IntPtr hwnd,out Rect rect);
    [DllImport("user32.dll")] internal static extern bool GetWindowRect(IntPtr hwnd,out Rect rect);
    [DllImport("user32.dll")] internal static extern bool ClientToScreen(IntPtr hwnd,ref Point pt);
    [DllImport("user32.dll")] internal static extern uint GetWindowThreadProcessId(IntPtr hwnd,out int pid);
    [DllImport("user32.dll")] internal static extern IntPtr GetWindow(IntPtr hwnd,uint cmd);
    [DllImport("user32.dll")] internal static extern bool ShowWindowAsync(IntPtr hwnd,int cmd);
    [DllImport("user32.dll",CharSet=CharSet.Unicode)] private static extern int GetWindowText(IntPtr hwnd,StringBuilder text,int length);
    [DllImport("user32.dll")] private static extern IntPtr OpenInputDesktop(int flags,bool inherit,uint access);
    [DllImport("user32.dll")] private static extern bool CloseDesktop(IntPtr desktop);
    [DllImport("user32.dll")] private static extern bool PrintWindow(IntPtr hwnd, IntPtr hdc,uint flags);
    [DllImport("user32.dll", CharSet=CharSet.Unicode)] private static extern IntPtr SendMessageTimeout(IntPtr hwnd,
        uint msg, IntPtr wp, IntPtr lp, uint flags, uint timeout, out IntPtr result);
    [DllImport("user32.dll")] internal static extern IntPtr GetAncestor(IntPtr hwnd,uint flags);
    [DllImport("user32.dll")] internal static extern bool IsChild(IntPtr ancestor,IntPtr hwnd);
    [DllImport("user32.dll")] internal static extern IntPtr ChildWindowFromPointEx(IntPtr parent,Point point,uint flags);
    [DllImport("user32.dll")] private static extern bool ScreenToClient(IntPtr hwnd,ref Point pt);
    internal static bool DesktopAvailable()
    {
        const uint DESKTOP_READOBJECTS = 0x0001;
        IntPtr d = OpenInputDesktop(0,false,DESKTOP_READOBJECTS);
        if (d==0) return false;
        CloseDesktop(d);
        return true;
    }
    internal static string Title(IntPtr hwnd)
    {
        var b = new StringBuilder(512);
        GetWindowText(hwnd,b,b.Capacity);
        return b.ToString();
    }
    internal static Bitmap Capture(Target target)
    {
        target.Check();
        if (!GetClientRect(target.Handle,out var r) || r.W<10 || r.H<10 || r.W>8192 || r.H>8192 || r.W*(long)r.H>34000000) throw new LinkError("no_frame");
        var img = new Bitmap(r.W,r.H,PixelFormat.Format24bppRgb);
        bool success;
        using (var g = Graphics.FromImage(img))
        {
            var hdc=g.GetHdc();
            try { success=PrintWindow(target.Handle,hdc,3); } // Only this window's client area, never the desktop.
            finally { g.ReleaseHdc(hdc); }
        }
        if (!success || !HasDetail(img))
        {
            img.Dispose();
            throw new LinkError("no_frame");
        }
        target.Check();
        return img;
    }
    private static bool HasDetail(Bitmap img)
    {
        var initial=img.GetPixel(1,1);
        for (int y=0; y<img.Height; y+=Math.Max(1,img.Height/50))
        for (int x=0; x<img.Width; x+=Math.Max(1,img.Width/80))
        {
            var c=img.GetPixel(x,y);
            if (Math.Abs(c.R-initial.R)+Math.Abs(c.G-initial.G)+Math.Abs(c.B-initial.B)>45) return true;
        }
        return false;
    }
    internal static byte[] Jpeg(Bitmap img)
    {
        double scale=Math.Min(1.0,2048.0/Math.Max(img.Width,img.Height));
        using var resized=scale<1 ? new Bitmap(img,(int)(img.Width*scale),(int)(img.Height*scale)) : null;
        using var stream=new MemoryStream();
        using var quality=new EncoderParameters(1);
        quality.Param[0]=new EncoderParameter(System.Drawing.Imaging.Encoder.Quality,85L);
        (resized ?? img).Save(stream,ImageCodecInfo.GetImageEncoders().First(c=>c.FormatID==ImageFormat.Jpeg.Guid),quality);
        return stream.ToArray();
    }
    private static IntPtr Pack(int x,int y) => (IntPtr)((y<<16)|(x&0xffff));
    internal static void Dispatch(IntPtr handle,uint msg,IntPtr wp,IntPtr lp)
    {
        if(SendMessageTimeout(handle,msg,wp,lp,0x0002|0x0020,1500,out _)==0) throw new LinkError("unavailable");
    }
    internal static void PointAction(Target target,int x,int y,int wheel=0)
    {
        // Resolve descendants by this HWND only. Do not use SendInput, the cursor, or a screen hit test.
        target.Check();
        if (!GetClientRect(target.Handle,out var rc) || x<0 || y<0 || x>=rc.W || y>=rc.H) throw new LinkError("changed");
        var pt=new Point(x,y);
        if (!ClientToScreen(target.Handle,ref pt)) throw new LinkError("changed");
        var local=new Point(x,y);
        var child=target.Handle;
        for (int i=0; i<8; i++)
        {
            var next=ChildWindowFromPointEx(child,local,7);
            if (next==0 || next==child || !IsChild(target.Handle,next)) break;
            GetWindowThreadProcessId(next,out int pid);
            if(pid!=target.Pid) throw new LinkError("changed");
            child=next;
            local=pt;
            if (!ScreenToClient(child,ref local)) throw new LinkError("changed");
        }
        target.Check();
        if (wheel!=0) { Dispatch(child,0x020A,(IntPtr)(wheel<<16),Pack(pt.X,pt.Y)); return; }
        var coords=Pack(local.X,local.Y);
        Dispatch(child,0x0200,0,coords);
        Dispatch(child,0x0201,1,coords);
        Dispatch(child,0x0202,0,coords);
    }
}
