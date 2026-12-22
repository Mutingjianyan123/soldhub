global using System;
global using System.Collections.Generic;
global using System.Diagnostics;
global using System.IO;
global using System.Linq;
global using System.Net;
global using System.Security.Cryptography;
global using System.Security.Cryptography.X509Certificates;
global using System.Text;
global using System.Text.Json;
global using System.Threading;
global using System.Threading.Tasks;
namespace Jianlian;

internal static class Wire
{
    internal const int Port = 47321;
    internal static string Hash(byte[] bytes) => Convert.ToHexString(SHA256.HashData(bytes));
    internal static string Hash(string value) => Hash(Encoding.UTF8.GetBytes(value));
    internal static string RandomId(int size = 24) => Convert.ToBase64String(RandomNumberGenerator.GetBytes(size));
    internal static readonly JsonSerializerOptions Json = new(JsonSerializerDefaults.Web);
    internal static string Get(this JsonElement obj, string key, int max = 128, string fallback = "")
    {
        if (!obj.TryGetProperty(key, out var v) || v.ValueKind != JsonValueKind.String) return fallback;
        string s = v.GetString() ?? fallback;
        if (s.Length > max || s.Contains('\0')) throw new LinkError("invalid");
        return s;
    }
    internal static double Number(this JsonElement obj, string key)
    {
        if (!obj.TryGetProperty(key,out var v) || !v.TryGetDouble(out var n) || !double.IsFinite(n) || n < 0 || n > 1)
            throw new LinkError("invalid");
        return n;
    }
    internal static string Group(string s) => string.Join(" ",s.Chunk(4).Select(c => new string(c)));
}
internal sealed class LinkError(string key) : Exception(key)
{
    internal string Key => Message;
}
internal interface IWindowLink
{
    object Execute(JsonElement payload);
}
