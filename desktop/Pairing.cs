using System.Globalization;

namespace Jianlian;

internal record BoundDevice(string Id, string PublicKey, string Name, DateTimeOffset Created);
internal record PairTicket(string Code, DateTimeOffset Until);
internal record Authenticated(string Id, JsonElement Payload, bool NewBinding);
internal sealed class Pairing : IDisposable
{
    private sealed record Stored(byte[] Certificate, List<BoundDevice> Devices);
    private readonly object gate = new();
    private readonly string file;
    private readonly byte[] pfx;
    private readonly Dictionary<string, DateTimeOffset> nonces = new();
    private List<BoundDevice> devices;
    private PairTicket? ticket;
    private int failures;
    private bool enabled;
    private readonly TimeProvider time;
    internal X509Certificate2 Certificate { get; }
    internal string Pin { get; }
    internal event Action? Changed;

    internal Pairing(string folder, TimeProvider? clock = null)
    {
        time = clock ?? TimeProvider.System;
        Directory.CreateDirectory(folder);
        file = Path.Combine(folder, "trusted-v1.dpapi");
        if (File.Exists(file))
        {
            var bytes = ProtectedData.Unprotect(File.ReadAllBytes(file), null, DataProtectionScope.CurrentUser);
            var data = JsonSerializer.Deserialize<Stored>(bytes) ?? throw new InvalidDataException();
            pfx = data.Certificate;
            devices = data.Devices;
        }
        else
        {
            using var ec = ECDsa.Create(ECCurve.NamedCurves.nistP256);
            var req = new CertificateRequest("CN=Jianlian local bridge", ec, HashAlgorithmName.SHA256);
            req.CertificateExtensions.Add(new X509BasicConstraintsExtension(false,false,0,true));
            req.CertificateExtensions.Add(new X509KeyUsageExtension(X509KeyUsageFlags.DigitalSignature,true));
            req.CertificateExtensions.Add(new X509EnhancedKeyUsageExtension(new OidCollection { new("1.3.6.1.5.5.7.3.1") }, true));
            using var c = req.CreateSelfSigned(DateTimeOffset.UtcNow.AddDays(-2), DateTimeOffset.UtcNow.AddYears(10));
            pfx = c.Export(X509ContentType.Pkcs12);
            devices = [];
            Save(devices);
        }
        // Schannel on Windows requires a non-ephemeral key handle while the service is active.
        Certificate = new X509Certificate2(pfx,(string?)null,X509KeyStorageFlags.UserKeySet);
        Pin = Wire.Hash(Certificate.RawData);
    }

    private void Save(List<BoundDevice> next)
    {
        var bytes = JsonSerializer.SerializeToUtf8Bytes(new Stored(pfx,next));
        string temp = file + ".tmp";
        File.WriteAllBytes(temp, ProtectedData.Protect(bytes, null, DataProtectionScope.CurrentUser));
        File.Move(temp,file,true);
        devices = next;
    }

    internal BoundDevice[] Devices { get { lock(gate) return devices.ToArray(); } }
    internal PairTicket? Ticket { get { lock(gate) return ticket?.Until > time.GetUtcNow() ? ticket : null; } }
    internal void SetRunning(bool status)
    {
        lock(gate) { enabled = status; ticket = null; nonces.Clear(); }
        Changed?.Invoke();
    }
    internal void Issue()
    {
        lock (gate)
        {
            if (!enabled) throw new LinkError("offline");
            ticket = new PairTicket(RandomNumberGenerator.GetInt32(100_000_000).ToString("D8",CultureInfo.InvariantCulture),
                                    time.GetUtcNow().AddMinutes(5));
            failures = 0;
        }
        Changed?.Invoke();
    }
    internal void Cancel()
    {
        lock(gate) ticket = null;
        Changed?.Invoke();
    }
    internal void Revoke(string id)
    {
        lock (gate)
        {
            Save(devices.Where(d => d.Id != id).ToList());
            ticket = null;
            nonces.Clear();
        }
        Changed?.Invoke();
    }
    internal bool IsBound(string id)
    {
        lock(gate) return enabled && devices.Any(d => d.Id == id);
    }
    internal string Challenge()
    {
        lock (gate)
        {
            if (!enabled) throw new LinkError("offline");
            var now = time.GetUtcNow();
            foreach (var obsolete in nonces.Where(n => n.Value <= now).Select(n=>n.Key).ToArray()) nonces.Remove(obsolete);
            if (nonces.Count >= 512) throw new LinkError("busy");
            string value = Wire.RandomId();
            nonces[value] = now.AddSeconds(90);
            return value;
        }
    }

    private static string DeviceName(string name)
    {
        string safe = new(name.Where(c => char.IsLetterOrDigit(c) || " -_.".Contains(c)).Take(35).ToArray());
        return string.IsNullOrWhiteSpace(safe) ? "Android 手机" : safe.Trim();
    }

    internal Authenticated Authorize(JsonElement message)
    {
        string nonce = message.Get("nonce",48);
        var publicKey = Convert.FromBase64String(message.Get("key",200));
        var signature = Convert.FromBase64String(message.Get("signature",180));
        string data = message.Get("payload",80000);
        lock(gate)
        {
            if (!enabled || !nonces.Remove(nonce,out var until) || until <= time.GetUtcNow()) throw new LinkError("expired");
        }
        var id = Wire.Hash(publicKey);
        using var ecdsa = ECDsa.Create();
        ecdsa.ImportSubjectPublicKeyInfo(publicKey,out var read);
        if (read != publicKey.Length || ecdsa.ExportParameters(false).Curve.Oid.Value != "1.2.840.10045.3.1.7" ||
            !ecdsa.ExportSubjectPublicKeyInfo().AsSpan().SequenceEqual(publicKey)) throw new LinkError("invalid");
        string signed = "JIANLIAN/1\n" + Pin + "\n" + nonce + "\n" + data;
        if (!ecdsa.VerifyData(Encoding.UTF8.GetBytes(signed),signature,HashAlgorithmName.SHA256,
                              DSASignatureFormat.Rfc3279DerSequence)) throw new LinkError("bad_signature");
        using var doc = JsonDocument.Parse(Convert.FromBase64String(data), new JsonDocumentOptions{MaxDepth=5});
        var body = doc.RootElement.Clone();
        string op = body.Get("op",20);
        if (op != "pair")
        {
            if (!IsBound(id)) throw new LinkError("unbound");
            return new Authenticated(id,body,false);
        }

        lock(gate)
        {
            if (!enabled || ticket == null || ticket.Until <= time.GetUtcNow()) throw new LinkError("no_code");
            string code = body.Get("code",16);
            if (!CryptographicOperations.FixedTimeEquals(Encoding.ASCII.GetBytes(code), Encoding.ASCII.GetBytes(ticket.Code)))
            {
                if (++failures >= 5) { ticket = null; Changed?.Invoke(); throw new LinkError("no_code"); }
                throw new LinkError("wrong_code");
            }
            var next = devices.Where(d => d.Id != id).ToList();
            if (next.Count >= 5) throw new LinkError("too_many");
            next.Add(new BoundDevice(id,Convert.ToBase64String(publicKey),DeviceName(body.Get("device",128)),time.GetUtcNow()));
            Save(next);
            ticket = null;
        }
        Changed?.Invoke();
        return new Authenticated(id,body,true);
    }

    public void Dispose()
    {
        SetRunning(false);
        Certificate.Dispose();
        CryptographicOperations.ZeroMemory(pfx);
    }
}
