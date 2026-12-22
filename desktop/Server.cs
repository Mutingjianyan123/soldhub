using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Security.Authentication;
using System.Threading.RateLimiting;
using Microsoft.AspNetCore.Builder;
using Microsoft.AspNetCore.Hosting;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Server.Kestrel.Core;
using Microsoft.AspNetCore.RateLimiting;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.Logging;
using Microsoft.Extensions.Hosting;

namespace Jianlian;

internal record Endpoint(IPAddress Address, string Label, bool Overlay)
{
    public override string ToString() => IPAddress.IsLoopback(Address)?Label:Label + "   ·   " + Address;
    internal static bool IsTail(IPAddress addr)
    {
        var b = addr.GetAddressBytes();
        return b.Length == 4 && b[0] == 100 && b[1] >= 64 && b[1] <= 127;
    }
    internal static bool IsLan(IPAddress addr)
    {
        var b = addr.GetAddressBytes();
        return b.Length == 4 && (b[0] == 10 || b[0] == 192 && b[1] == 168 ||
                              b[0] == 172 && b[1] >= 16 && b[1] <= 31);
    }
    internal static List<Endpoint> List()
    {
        var list = new List<(int rank, Endpoint item)>();
        foreach (var net in NetworkInterface.GetAllNetworkInterfaces())
        {
            if (net.OperationalStatus != OperationalStatus.Up || net.NetworkInterfaceType == NetworkInterfaceType.Loopback) continue;
            var props = net.GetIPProperties();
            bool overlay = (net.Name+" "+net.Description).Contains("Tailscale", StringComparison.OrdinalIgnoreCase);
            foreach (var nic in props.UnicastAddresses)
            {
                var ip = nic.Address;
                if (ip.AddressFamily != AddressFamily.InterNetwork) continue;
                if (overlay && IsTail(ip)) list.Add((0,new Endpoint(ip, "异网 · Tailscale",true)));
                else if (IsLan(ip))
                {
                    var label = net.Name.Length > 19 ? net.Name[..19]+"…" : net.Name;
                    list.Add((props.GatewayAddresses.Count > 0 ? 1:2, new Endpoint(ip, "局域网 · "+label,false)));
                }
            }
        }
        return list.OrderBy(pair=>pair.rank).Select(pair=>pair.item).DistinctBy(i=>i.Address).ToList();
    }
}

internal sealed class Server(Pairing auth, IWindowLink window) : IAsyncDisposable
{
    private readonly SemaphoreSlim serial = new(1,1);
    private WebApplication? app;
    private volatile bool readOnly;
    private static readonly HashSet<string> Safe = ["state","frame","ping"];
    private static readonly HashSet<string> Operations = ["state","frame","ping","invoke","scroll","tap","send","write","restore"];
    internal bool ReadOnly { get => readOnly; set => readOnly = value; }
    internal event Action<string>? Seen;
    internal int Port { get; private set; }
    internal async Task Start(IPAddress address, int port = Wire.Port)
    {
        if (app != null || !(Endpoint.IsLan(address) || Endpoint.IsTail(address) || IPAddress.IsLoopback(address))) throw new ArgumentException();
        var config = new WebApplicationOptions { Args=[], ApplicationName=typeof(Server).Assembly.GetName().Name, ContentRootPath=AppContext.BaseDirectory };
        var builder = WebApplication.CreateSlimBuilder(config);
        builder.Logging.ClearProviders();
        builder.WebHost.UseKestrel((_,o) =>
        {
            o.AddServerHeader = false;
            o.Limits.MaxConcurrentConnections = 16;
            o.Limits.MaxRequestBodySize = 96*1024;
            o.Limits.MaxRequestHeadersTotalSize = 12*1024;
            o.Limits.RequestHeadersTimeout = TimeSpan.FromSeconds(8);
            o.Limits.KeepAliveTimeout = TimeSpan.FromSeconds(20);
            o.Listen(address,port,listen =>
            {
                listen.Protocols = HttpProtocols.Http1;
                listen.UseHttps(h =>
                {
                    h.ServerCertificate = auth.Certificate;
                    h.SslProtocols = SslProtocols.Tls12 | SslProtocols.Tls13;
                    h.HandshakeTimeout = TimeSpan.FromSeconds(6);
                });
            });
        });
        builder.Services.AddRateLimiter(o =>
        {
            o.RejectionStatusCode = 429;
            o.GlobalLimiter = PartitionedRateLimiter.Create<HttpContext,string>(_ =>
                RateLimitPartition.GetTokenBucketLimiter("link",_ => new TokenBucketRateLimiterOptions
                { TokenLimit=30, TokensPerPeriod=14, ReplenishmentPeriod=TimeSpan.FromSeconds(1), AutoReplenishment=true, QueueLimit=0 }));
        });
        var web = builder.Build();
        web.UseRateLimiter();
        web.Run(async context =>
        {
            context.Response.Headers.CacheControl = "no-store";
            context.Response.Headers.XContentTypeOptions = "nosniff";
            var peer = context.Connection.RemoteIpAddress;
            if (peer == null || !(IPAddress.IsLoopback(peer) || (Endpoint.IsTail(address)? Endpoint.IsTail(peer):Endpoint.IsLan(peer))) ||
                !HttpMethods.IsPost(context.Request.Method) || context.Request.Headers.ContainsKey("Origin") ||
                !context.Request.HasJsonContentType() || (context.Request.Path != "/v1/challenge" && context.Request.Path != "/v1/rpc"))
            {
                context.Response.StatusCode=404;
                return;
            }
            object reply;
            try
            {
                using var body = await JsonDocument.ParseAsync(context.Request.Body, new JsonDocumentOptions{MaxDepth=5},context.RequestAborted);
                if (body.RootElement.ValueKind!=JsonValueKind.Object) throw new LinkError("invalid");
                reply = context.Request.Path == "/v1/challenge" ? new { ok=true, nonce=auth.Challenge() }
                                                               : await Handle(body.RootElement,context.RequestAborted);
            }
            catch (LinkError e) { reply = new {ok=false,error=e.Key}; }
            catch (OperationCanceledException) { return; }
            catch (Exception e) when (e is JsonException or FormatException or InvalidOperationException or CryptographicException or ArgumentException or Microsoft.AspNetCore.Http.BadHttpRequestException)
            { reply = new {ok=false,error="invalid"}; }
            catch (Exception) { reply = new {ok=false,error="unavailable"}; }
            await context.Response.WriteAsJsonAsync(reply,Wire.Json,context.RequestAborted);
        });
        try
        {
            await web.StartAsync();
            Port = new Uri(web.Urls.Single()).Port;
            auth.SetRunning(true);
            app = web;
        }
        catch
        {
            await web.DisposeAsync();
            throw;
        }
    }

    private async Task<object> Handle(JsonElement request, CancellationToken cancellation)
    {
        var authz = auth.Authorize(request);
        var op = authz.Payload.Get("op",20);
        if (!auth.IsBound(authz.Id)) throw new LinkError("unbound");
        Seen?.Invoke(authz.Id);
        object result;
        if (authz.NewBinding || op=="ping")
            result = new { id=authz.Id, computer=Environment.MachineName };
        else
        {
            if (!Operations.Contains(op)) throw new LinkError("invalid");
            if (!await serial.WaitAsync(400,cancellation)) throw new LinkError("busy");
            try
            {
                cancellation.ThrowIfCancellationRequested();
                if (!auth.IsBound(authz.Id)) throw new LinkError("unbound");
                if (readOnly && !Safe.Contains(op)) throw new LinkError("readonly");
                // Do not release the gate on a UI Automation timeout until that call has actually returned.
                result = await Task.Run(()=>window.Execute(authz.Payload), cancellation);
            }
            finally { serial.Release(); }
        }
        if (!auth.IsBound(authz.Id)) throw new LinkError("unbound");
        return new {ok=true, next=auth.Challenge(), readOnly, result};
    }
    public async ValueTask DisposeAsync()
    {
        auth.SetRunning(false);
        var server = app;
        app = null;
        if (server!=null)
        {
            using var deadline = new CancellationTokenSource(TimeSpan.FromSeconds(3));
            try { await server.StopAsync(deadline.Token); } catch (OperationCanceledException) { }
            await server.DisposeAsync();
        }
    }
}
