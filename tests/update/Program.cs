using System; using System.IO; using System.Net; using System.Net.Http; using System.Reflection; using System.Text; using System.Threading; using System.Threading.Tasks; using NowKit;
class Fake : HttpMessageHandler
{
    public static string Mode = "site"; public static byte[] Zip = Encoding.ASCII.GetBytes("PK-fake-portable-zip");
    static string Assets(string v) => "[" + string.Join(",", Array.ConvertAll(new[] { "SyncPier-" + v + "-Setup.exe", "SyncPier-" + v + "-Portable.zip", "SyncPier-" + v + ".apk" }, n => "{\"name\":\"" + n + "\",\"size\":" + (n.EndsWith("zip") ? Zip.Length : 1000) + ",\"browser_download_url\":\"https://github.com/kgy9948/SyncPier/releases/download/v" + v + "/" + n + "\"}")) + "]";
    static string Rel(string v) => "{\"tag_name\":\"v" + v + "\",\"prerelease\":false,\"body\":\"notes\",\"published_at\":\"2027-01-01T00:00:00Z\",\"html_url\":\"https://github.com/kgy9948/SyncPier/releases/tag/v" + v + "\",\"assets\":" + Assets(v) + "}";
    protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage q, CancellationToken ct)
    {
        string u = q.RequestUri.ToString(); var r = new HttpResponseMessage(HttpStatusCode.NotFound) { Content = new StringContent("") };
        void J(string s) => r = new HttpResponseMessage(HttpStatusCode.OK) { Content = new StringContent(s) };
        if (u.EndsWith("releases.json") && Mode == "site") J("{\"generated\":" + DateTimeOffset.UtcNow.ToUnixTimeSeconds() + ",\"repos\":{\"SyncPier\":[" + Rel("1.2.0") + "]}}");
        else if (u.EndsWith("releases.json")) J("{\"generated\":" + DateTimeOffset.UtcNow.ToUnixTimeSeconds() + ",\"repos\":{}}");
        else if (u.Contains("api.github.com/repos/kgy9948/SyncPier/releases/latest") && Mode == "api") J(Rel("1.1.0"));
        else if (u.Contains("api.github.com/repos/kgy9948/SyncPier/releases/latest") && Mode == "same") J(Rel("1.0.0"));
        else if (u.EndsWith("Portable.zip")) r = new HttpResponseMessage(HttpStatusCode.OK) { Content = new ByteArrayContent(Zip) };
        return Task.FromResult(r);
    }
}
static class P
{
    static int bad; static void Ck(string n, bool ok, object i = null) { if (!ok) bad++; Console.WriteLine((ok ? "OK   " : "FAIL ") + n + (ok ? "" : "  " + i)); }
    static int Main()
    {
        Console.OutputEncoding = new UTF8Encoding(false);
        Kit.Meta = new AppMeta { Name = "SyncPier", OldNames = new[] { "SNCNow" }, Repo = "kgy9948/SyncPier" };
        typeof(Updater).GetField("_http", BindingFlags.NonPublic | BindingFlags.Static).SetValue(null, new HttpClient(new Fake()));
        var r = Updater.LatestAsync("kgy9948/SyncPier", "SyncPier").Result;
        Ck("releases.json → 1.2.0 + 자산 이름", r.VerText == "1.2.0" && r.SetupUrl.EndsWith("SyncPier-1.2.0-Setup.exe") && r.PortableUrl.EndsWith("SyncPier-1.2.0-Portable.zip"), r.Error);
        Updater.CheckAsync(true).Wait(); Ck("새 버전을 받아 둠 (포터블 zip)", Updater.Pending?.VerText == "1.2.0" && File.ReadAllBytes(Updater.PendingFile).Length == Fake.Zip.Length, Updater.LastError);
        try { File.Delete(Updater.PendingFile); } catch { }
        Fake.Mode = "api"; r = Updater.LatestAsync("kgy9948/SyncPier", "SyncPier").Result; Ck("GitHub API 로 대신 → 1.1.0", r.VerText == "1.1.0" && r.SetupUrl != null, r.Error);
        Fake.Mode = "same"; Updater.CheckAsync(true).Wait(); Ck("같은 버전이면 알리지 않음", Updater.Pending == null, Updater.Pending?.VerText);
        Fake.Mode = "none"; r = Updater.LatestAsync("kgy9948/SyncPier", "SyncPier").Result; Ck("릴리스가 없으면 안내", r.Error == "아직 릴리스가 없습니다", r.Error);
        return bad;
    }
}
