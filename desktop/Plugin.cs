using System.IO.Pipes;

namespace Jianlian;

// The local plugin never receives pairing credentials, images, messages or keystrokes.
internal record PhoneStatus(bool Active, bool Online, int Count, bool ReadOnly, bool CrossNetwork=false);
internal sealed class LocalPanel : IDisposable
{
    private const string PipeName="Jianlian-Desktop-Panel-v1";
    private readonly CancellationTokenSource stop=new();
    private readonly Func<string,Task<PhoneStatus>> handle;
    internal LocalPanel(Func<string,Task<PhoneStatus>> action) { handle=action;_=Task.Run(Listen); }
    private async Task Listen()
    {
        while(!stop.IsCancellationRequested)
        {
            try
            {
                using var pipe=new NamedPipeServerStream(PipeName,PipeDirection.InOut,1,PipeTransmissionMode.Byte,
                    PipeOptions.Asynchronous|PipeOptions.CurrentUserOnly,1024,2048);
                await pipe.WaitForConnectionAsync(stop.Token);
                using var limit=CancellationTokenSource.CreateLinkedTokenSource(stop.Token);
                limit.CancelAfter(7000);
                byte[] command=new byte[1];
                await pipe.ReadExactlyAsync(command,limit.Token);
                string? action=command[0] switch {1=>"status",2=>"show",3=>"pause",_=>null};
                if(action==null) continue;
                var status=await handle(action).WaitAsync(limit.Token);
                var reply=JsonSerializer.SerializeToUtf8Bytes(status,Wire.Json);
                await pipe.WriteAsync(reply,limit.Token);
                await pipe.FlushAsync(limit.Token);
            }
            catch(OperationCanceledException) when(stop.IsCancellationRequested){break;}
            catch(Exception){await Task.Delay(150);}
        }
    }
    internal static async Task<PhoneStatus?> Request(byte command,int timeout=500)
    {
        using var pipe=new NamedPipeClientStream(".",PipeName,PipeDirection.InOut,PipeOptions.Asynchronous|PipeOptions.CurrentUserOnly);
        using var limit=new CancellationTokenSource(TimeSpan.FromSeconds(9));
        try
        {
            await pipe.ConnectAsync(timeout,limit.Token);
            await pipe.WriteAsync(new byte[]{command},limit.Token);
            await pipe.FlushAsync(limit.Token);
            var bytes=new byte[1024];
            int size=await pipe.ReadAsync(bytes,limit.Token);
            return JsonSerializer.Deserialize<PhoneStatus>(bytes.AsSpan(0,size),Wire.Json);
        }
        catch(Exception e) when(e is TimeoutException or IOException or OperationCanceledException or UnauthorizedAccessException){return null;}
    }
    public void Dispose(){stop.Cancel();}
}

internal static class Plugin
{
    private const string CardId="ui://jianlian/phone.html";
    private const string Mime="text/html;profile=mcp-app";
    private static object Tool(string name,string title,string description,bool read)
    {
        var meta=new Dictionary<string,object>{
            ["ui"]=new {resourceUri=CardId,visibility=new[]{"model","app"}},
            ["openai/outputTemplate"]=CardId,["openai/widgetAccessible"]=true
        };
        return new{name,title,description,inputSchema=new{type="object",properties=new{},additionalProperties=false},
            annotations=new{readOnlyHint=read,destructiveHint=false,idempotentHint=true,openWorldHint=false},_meta=meta};
    }
    private static async Task<object> Use(string? name)
    {
        byte op=name switch {"connect_phone"=>2,"phone_status"=>1,"pause_phone"=>3,_=>0};
        if(op==0)throw new ArgumentException();
        PhoneStatus? status=await LocalPanel.Request(op);
        if(op==2 && status==null)
        {
            var command=new ProcessStartInfo(Environment.ProcessPath!){UseShellExecute=false,WorkingDirectory=Locations.Bin};
            command.ArgumentList.Add("--panel");
            using var p=Process.Start(command);
            status=await LocalPanel.Request(2,6000);
        }
        string text;
        bool error=false;
        if(status==null)
        {
            if(op==2){error=true;text="无法打开授权面板。请在这台电脑的本地对话中使用，或从插件目录打开简连。";}
            else if(op==3){error=true;text="未能联系授权面板。请在本机确认已停止连接。";}
            else text="没有检测到正在运行的简连面板。";
            status=new(false,false,0,false);
        }
        else if(op==2) text=status.Active?"已打开简连面板，可在电脑上管理手机或生成一次性配对码。":"已打开电脑授权面板。请选择 ChatGPT 窗口，点「开启连接」，用安卓简连扫码。";
        else if(op==3) {error=status.Active;text=status.Active?"仍在运行，请在面板中停止。":"已停止手机连接。";}
        else text=(status.Active?(status.Online?"手机在线":"已开启，等待手机"):"连接已关闭")+"。已绑定 "+status.Count+" 台手机。"+(status.ReadOnly?"只读模式。":"");
        return new{isError=error,content=new[]{new{type="text",text}},structuredContent=status};
    }
    internal static async Task Run()
    {
        using var input=new StreamReader(Console.OpenStandardInput(),new UTF8Encoding(false));
        using var output=new StreamWriter(Console.OpenStandardOutput(),new UTF8Encoding(false)){AutoFlush=true,NewLine="\n"};
        object[] tools=[
            Tool("connect_phone","连接手机","仅在用户请求手机配对或管理设备时，打开本机授权面板。共享和配对都需要用户在电脑上开启。",false),
            Tool("phone_status","手机连接状态","查看是否已开启简连、在线状态和设备数量。不会读取聊天。",true),
            Tool("pause_phone","停止手机连接","按用户要求停止这台电脑的手机连接，保留已有设备绑定。",false)
        ];
        string? line;
        while((line=await input.ReadLineAsync())!=null)
        {
            JsonElement? id=null;
            try
            {
                if(line.Length>1048576)continue;
                using var data=JsonDocument.Parse(line);
                var msg=data.RootElement;
                if(!msg.TryGetProperty("id",out var ident))continue;
                id=ident.Clone();
                string method=msg.Get("method");
                msg.TryGetProperty("params",out var param);
                object result;
                switch(method)
                {
                    case "initialize":
                        string version=param.ValueKind==JsonValueKind.Object ? param.Get("protocolVersion"):"";
                        if(version is not ("2025-11-25" or "2025-06-18" or "2025-03-26" or "2024-11-05"))version="2025-11-25";
                        result=new {protocolVersion=version,capabilities=new{tools=new{listChanged=false},resources=new{listChanged=false}},serverInfo=new{name="jianlian",title="简连 · 连接手机",version="1.0.0"}};
                        break;
                    case "ping":result=new{};break;
                    case "tools/list":result=new{tools};break;
                    case "tools/call":
                        if(param.TryGetProperty("arguments",out var args)&&args.ValueKind!=JsonValueKind.Null&&
                           (args.ValueKind!=JsonValueKind.Object || args.EnumerateObject().Any())) throw new ArgumentException();
                        result=await Use(param.Get("name"));break;
                    case "resources/list":result=new{resources=new[]{new{uri=CardId,name="连接手机",mimeType=Mime,description="在当前对话查看简连状态，打开或停止本机连接。"}}};break;
                    case "resources/templates/list":result=new{resourceTemplates=Array.Empty<object>()};break;
                    case "resources/read":
                        if(param.Get("uri",180)!=CardId)throw new ArgumentException();
                        result=new{contents=new[]{new{uri=CardId,mimeType=Mime,text=await File.ReadAllTextAsync(Locations.Card),
                            _meta=new{ui=new{prefersBorder=false,csp=new{connectDomains=Array.Empty<string>(),resourceDomains=Array.Empty<string>()}}}}}};break;
                    default:
                        await output.WriteLineAsync(JsonSerializer.Serialize(new{jsonrpc="2.0",id,error=new{code=-32601,message="Method not found"}}));
                        continue;
                }
                await output.WriteLineAsync(JsonSerializer.Serialize(new{jsonrpc="2.0",id,result},Wire.Json));
            }
            catch(Exception e)
            {
                int code=e is JsonException ? -32700 : e is ArgumentException or InvalidOperationException ? -32602:-32603;
                await output.WriteLineAsync(JsonSerializer.Serialize(new{jsonrpc="2.0",id,error=new{code,message="Request failed"}}));
            }
        }
    }
}
