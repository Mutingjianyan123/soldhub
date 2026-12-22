using System.Text.RegularExpressions;

namespace Jianlian;

internal sealed class Peer : IDisposable
{
    private readonly Process worker;
    private readonly object gate=new();
    private bool closed;
    private string? route;
    private string? node;
    private bool connected;
    internal string? Host { get {lock(gate)return route;} }
    internal string? Node { get {lock(gate)return node;} }
    internal bool Online { get {lock(gate)return connected;} }
    internal bool Exited {get{lock(gate)return closed||worker.HasExited;}}
    internal Peer(string home,string storage,int port)
    {
        Directory.CreateDirectory(storage);
        var file=Path.Combine(storage,"route-v1.dpapi");
        byte[] seed;
        if(File.Exists(file)) seed=ProtectedData.Unprotect(File.ReadAllBytes(file),null,DataProtectionScope.CurrentUser);
        else
        {
            seed=RandomNumberGenerator.GetBytes(32);
            using var f=new FileStream(file,FileMode.CreateNew,FileAccess.Write,FileShare.None);
            f.Write(ProtectedData.Protect(seed,null,DataProtectionScope.CurrentUser));
        }
        if(seed.Length!=32 || port<1024 || port>65535) throw new InvalidDataException();
        var start=new ProcessStartInfo(Path.Combine(home,"jre","bin","java.exe"))
        {
            WorkingDirectory=home,UseShellExecute=false, CreateNoWindow=true, RedirectStandardInput=true,
            RedirectStandardError=true,RedirectStandardOutput=true,StandardOutputEncoding=Encoding.UTF8
        };
        foreach(string key in new[]{"JAVA_TOOL_OPTIONS","_JAVA_OPTIONS","JDK_JAVA_OPTIONS","CLASSPATH"}) start.Environment.Remove(key);
        foreach(string arg in new[]{"-Xms12m","-Xmx96m","-XX:ActiveProcessorCount=2","-cp","lib/*","cn.jianlian.net.DesktopChannel",port.ToString()}) start.ArgumentList.Add(arg);
        worker=new Process{StartInfo=start};
        worker.OutputDataReceived+=(_,e)=>
        {
            if(e.Data==null||!e.Data.StartsWith("LINK|"))return;
            var fields=e.Data.Split('|');
            if(fields.Length!=4||!Regex.IsMatch(fields[1],"^[0-9a-f]{64}$"))return;
            var relay=fields[2].TrimEnd('/').TrimEnd('.');
            if(relay.Length>0 && (!Uri.TryCreate(relay,UriKind.Absolute,out var r) ||r.Scheme!="https"|| !r.IsDefaultPort ||
               !r.Host.EndsWith(".iroh.link",StringComparison.OrdinalIgnoreCase))) relay="";
            string direct=fields[3];
            if(!IPEndPoint.TryParse(direct,out var end)||!Endpoint.IsLan(end.Address)||end.Port<1)direct="";
            lock(gate)
            {
                node=fields[1];
                connected=relay.Length!=0;
                route=node+"@"+(connected?new Uri(relay).Host:"")+","+direct;
            }
        };
        worker.ErrorDataReceived+=(_,_)=>{};
        worker.Start();
        worker.BeginOutputReadLine();worker.BeginErrorReadLine();
        worker.StandardInput.WriteLine(Convert.ToBase64String(seed));
        worker.StandardInput.Flush();
        CryptographicOperations.ZeroMemory(seed);
    }
    public void Dispose()
    {
        lock(gate){if(closed)return;closed=true;connected=false;route=null;}
        try{worker.StandardInput.Close();}catch{}
        try{if(!worker.WaitForExit(3000))worker.Kill(true);}catch{}
        worker.Dispose();
    }
}

internal static class Locations
{
    internal static string Data => Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),"Jianlian");
    internal static string Bin => Path.GetDirectoryName(Environment.ProcessPath!)!;
    internal static string Channel => Path.Combine(Bin,"peer");
    internal static string Card => Path.Combine(Bin,"..","assets","card.html");
}
