// UPnP 포트 열기 (공유기 IGD): 켜 둔 서버 포트를 공유기에 '포트 포워딩' 으로 연다. 기본 꺼짐.
//   SSDP(239.255.255.250:1900) 로 공유기를 찾고 WANIPConnection / WANPPPConnection 의 AddPortMapping 을 부름.
//   임대 1시간 · 20분마다 다시 등록(공유기 재부팅 · 주소 바뀜에도 유지), 끄거나 · 끝내거나 · 제거할 때 지움.
//   연 것은 data\upnp.json 에 기록 → 비정상 종료 뒤에도 다음 실행 · 제거 때 지울 수 있음.
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Net;
using System.Net.Sockets;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;
using NowKit;

namespace NowNet
{
    public static class Upnp
    {
        public sealed class Gateway { public string Control, Service, LocalIp, Name; }
        public sealed class Map { public int Port; public string What; }

        /// <summary>UPnP 로 열 수 있는 서버 (FTP 는 수동 포트가 많고 암호화가 없어 제외)</summary>
        public static readonly string[] Kinds = { "sftp", "now", "web", "dav" };
        public static string KindLabel(string k) => k == "sftp" ? "SFTP · SCP" : k == "now" ? "ClientNow" : k == "web" ? "웹 (브라우저)" : "WebDAV";

        /// <summary>지금 상태 (화면 표시용)</summary>
        public static string Status = "", External = "";
        public static bool Ok;
        public static event Action Changed;
        static readonly object Lk = new object();
        static Timer _timer;
        static int _busy;
        const int Lease = 3600;
        static string RecordPath => Path.Combine(Kit.DataDir, "upnp.json");

        /// <summary>설정대로 열거나 닫기 (배경에서). 서버 적용 · 20분마다 부름</summary>
        public static void SyncAsync()
        {
            ThreadPool.QueueUserWorkItem(_ => { try { Sync(); } catch (Exception ex) { Kit.Log("UPnP: " + ex.Message); } });
        }

        static List<Map> Wanted()
        {
            var c = Hub.Config; var r = new List<Map>();
            if (!c.Upnp || c.LanOnly) return r;
            var what = (c.UpnpWhat ?? "").Split(',').Select(x => x.Trim().ToLowerInvariant()).ToList();
            if (what.Contains("sftp") && c.Sftp && Servers.Ssh.Running) r.Add(new Map { Port = c.SftpPort, What = "sftp" });
            if (what.Contains("now") && c.Now && Servers.Now.Running) r.Add(new Map { Port = c.NowPort, What = "now" });
            if (what.Contains("web") && c.Web && Servers.Web.Running) r.Add(new Map { Port = c.WebPort, What = "web" });
            if (what.Contains("dav") && c.Dav && Servers.Dav.Running) r.Add(new Map { Port = c.DavPort, What = "dav" });
            return r;
        }

        public static void Sync()
        {
            if (Interlocked.Exchange(ref _busy, 1) == 1) return;
            try
            {
                var want = Wanted();
                var (gw, had) = LoadRecord();
                // 바라는 것이 없으면 기록된 것만 지움
                if (want.Count == 0)
                {
                    if (had.Count > 0) RemoveAll();
                    _timer?.Dispose(); _timer = null;
                    Set(false, Hub.Config.Upnp && Hub.Config.LanOnly ? "'같은 네트워크에서만' 이 켜져 있어 포트를 열지 않았습니다" : "", "");
                    return;
                }
                var g = Discover(3000).FirstOrDefault();
                if (g == null) { Set(false, "공유기를 찾지 못했습니다 — 공유기가 UPnP 를 지원하지 않거나 꺼져 있습니다", ""); Schedule(); return; }
                // 더는 원하지 않는 것은 닫기
                foreach (var m in had.Where(h => !want.Any(w => w.Port == h.Port)).ToList())
                    try { Delete(gw ?? g, m.Port); } catch { }
                var done = new List<Map>(); var errs = new List<string>();
                foreach (var m in want)
                {
                    string err = Add(g, m.Port, "ServerNow " + KindLabel(m.What));
                    if (err == null) done.Add(m); else errs.Add(KindLabel(m.What) + " " + m.Port + ": " + err);
                }
                SaveRecord(g, done);
                string ext = ""; try { ext = ExternalIp(g); } catch { }
                if (errs.Count > 0) Set(done.Count > 0, I18n.T("일부 포트를 열지 못했습니다") + " — " + string.Join(", ", errs), ext);
                else Set(true, I18n.F("{0} 에서 열었습니다", g.Name) + " — " + string.Join(", ", done.Select(x => I18n.T(KindLabel(x.What)) + " " + x.Port)), ext);
                Schedule();
            }
            finally { Interlocked.Exchange(ref _busy, 0); }
        }

        static void Schedule()
        {
            if (_timer != null) return;
            _timer = new Timer(_ => SyncAsync(), null, TimeSpan.FromMinutes(20), TimeSpan.FromMinutes(20));
        }

        static void Set(bool ok, string status, string ext)
        {
            Ok = ok; Status = status ?? ""; External = ext ?? "";
            if (status?.Length > 0) Kit.Log("UPnP: " + status + (ext.Length > 0 ? " (" + ext + ")" : ""));
            Changed?.Invoke();
        }

        /// <summary>이 앱이 연 포트를 모두 닫기 (끄기 · 끝내기 · 제거). 기록이 없으면 아무것도 안 함</summary>
        public static void RemoveAll()
        {
            _timer?.Dispose(); _timer = null;
            var (gw, had) = LoadRecord();
            if (had.Count == 0) return;
            var g = gw;
            var left = new List<Map>();
            foreach (var m in had)
            {
                string err = null;
                try { err = Delete(g, m.Port); } catch (Exception ex) { err = ex.Message; }
                // 714 = 이미 없음 → 지운 것으로 봄
                if (err != null && !err.Contains("714"))
                {
                    // 기록한 공유기 주소가 바뀌었을 수 있으니 한 번 다시 찾아서
                    try { var ng = Discover(2500).FirstOrDefault(); if (ng != null) { g = ng; err = Delete(ng, m.Port); } } catch { }
                    if (err != null && !err.Contains("714")) left.Add(m);
                }
            }
            SaveRecord(g, left);
            Set(false, "", "");
        }

        // ═══════════ 기록 ═══════════
        static (Gateway, List<Map>) LoadRecord()
        {
            lock (Lk)
            {
                try
                {
                    if (!File.Exists(RecordPath)) return (null, new List<Map>());
                    var o = MiniJson.Parse(File.ReadAllText(RecordPath, Encoding.UTF8));
                    var g = new Gateway { Control = MiniJson.Str(o, "control"), Service = MiniJson.Str(o, "service"), LocalIp = MiniJson.Str(o, "local"), Name = MiniJson.Str(o, "name") ?? "" };
                    var l = (MiniJson.Arr(MiniJson.Get(o, "maps")) ?? new List<object>()).Select(m => new Map { Port = (int)MiniJson.Num(m, 0, "port"), What = MiniJson.Str(m, "what") ?? "" }).Where(m => m.Port > 0).ToList();
                    return (g.Control == null ? null : g, l);
                }
                catch { return (null, new List<Map>()); }
            }
        }
        static void SaveRecord(Gateway g, List<Map> maps)
        {
            lock (Lk)
            {
                try
                {
                    if (maps.Count == 0 || g == null) { if (File.Exists(RecordPath)) File.Delete(RecordPath); return; }
                    File.WriteAllText(RecordPath, MiniJson.Write(MiniJson.O("control", g.Control, "service", g.Service, "local", g.LocalIp, "name", g.Name,
                        "maps", maps.Select(m => (object)MiniJson.O("port", (double)m.Port, "what", m.What)).ToList())), new UTF8Encoding(false));
                }
                catch (Exception ex) { Kit.Log("UPnP 기록 저장 실패: " + ex.Message); }
            }
        }

        // ═══════════ 찾기 (SSDP) ═══════════
        /// <summary>같은 네트워크의 인터넷 공유기 찾기 (읽기만 · 아무것도 바꾸지 않음)</summary>
        public static List<Gateway> Discover(int ms)
        {
            var locs = new Dictionary<string, string>();   // LOCATION → 보낸 쪽 LAN 주소
            const string st = "urn:schemas-upnp-org:device:InternetGatewayDevice:1";
            var msg = Encoding.ASCII.GetBytes("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: " + st + "\r\n\r\n");
            var socks = new List<(UdpClient u, string ip)>();
            try
            {
                foreach (var ip in Net.LocalIPs())
                {
                    try
                    {
                        var u = new UdpClient(new IPEndPoint(IPAddress.Parse(ip), 0));
                        u.Send(msg, msg.Length, new IPEndPoint(IPAddress.Parse("239.255.255.250"), 1900));
                        u.Send(msg, msg.Length, new IPEndPoint(IPAddress.Parse("239.255.255.250"), 1900));
                        socks.Add((u, ip));
                    }
                    catch { }
                }
                var end = DateTime.UtcNow.AddMilliseconds(ms);
                while (DateTime.UtcNow < end && socks.Count > 0)
                {
                    bool any = false;
                    foreach (var (u, ip) in socks)
                    {
                        while (u.Available > 0)
                        {
                            any = true;
                            IPEndPoint from = null; byte[] b;
                            try { b = u.Receive(ref from); } catch { break; }
                            var loc = ParseLocation(Encoding.ASCII.GetString(b));
                            if (loc != null && !locs.ContainsKey(loc)) locs[loc] = ip;
                        }
                    }
                    if (!any) Thread.Sleep(50);
                }
            }
            finally { foreach (var (u, _) in socks) try { u.Close(); } catch { } }
            var r = new List<Gateway>();
            foreach (var kv in locs)
            {
                try
                {
                    var g = ParseDescription(Http("GET", kv.Key, null, null, out _), kv.Key);
                    if (g != null) { g.LocalIp = kv.Value; r.Add(g); }
                }
                catch (Exception ex) { Kit.Log("UPnP 설명 읽기 실패 " + kv.Key + ": " + ex.Message); }
            }
            return r;
        }

        public static string ParseLocation(string resp)
        {
            var m = Regex.Match(resp ?? "", @"^LOCATION:\s*(\S+)", RegexOptions.IgnoreCase | RegexOptions.Multiline);
            return m.Success ? m.Groups[1].Value.Trim() : null;
        }

        /// <summary>장치 설명 XML 에서 WANIPConnection(2 · 1) 또는 WANPPPConnection 의 제어 주소</summary>
        public static Gateway ParseDescription(string xml, string location)
        {
            if (string.IsNullOrEmpty(xml)) return null;
            string name = Regex.Match(xml, @"<friendlyName>\s*([^<]*)</friendlyName>", RegexOptions.IgnoreCase).Groups[1].Value.Trim();
            string bas = Regex.Match(xml, @"<URLBase>\s*([^<]*)</URLBase>", RegexOptions.IgnoreCase).Groups[1].Value.Trim();
            foreach (var want in new[] { "WANIPConnection:2", "WANIPConnection:1", "WANPPPConnection:1" })
                foreach (Match sm in Regex.Matches(xml, @"<service>(.*?)</service>", RegexOptions.IgnoreCase | RegexOptions.Singleline))
                {
                    string type = Regex.Match(sm.Groups[1].Value, @"<serviceType>\s*([^<]*)</serviceType>", RegexOptions.IgnoreCase).Groups[1].Value.Trim();
                    if (!type.EndsWith(want, StringComparison.OrdinalIgnoreCase)) continue;
                    string ctl = Regex.Match(sm.Groups[1].Value, @"<controlURL>\s*([^<]*)</controlURL>", RegexOptions.IgnoreCase).Groups[1].Value.Trim();
                    if (ctl.Length == 0) continue;
                    var u = new Uri(new Uri(bas.Length > 0 ? bas : location), ctl);
                    return new Gateway { Control = u.ToString(), Service = type, Name = name.Length > 0 ? name : u.Host };
                }
            return null;
        }

        // ═══════════ SOAP ═══════════
        internal static string Add(Gateway g, int port, string desc)
        {
            string Call(int lease) => Soap(g, "AddPortMapping",
                ("NewRemoteHost", ""), ("NewExternalPort", port.ToString()), ("NewProtocol", "TCP"), ("NewInternalPort", port.ToString()),
                ("NewInternalClient", g.LocalIp), ("NewEnabled", "1"), ("NewPortMappingDescription", desc), ("NewLeaseDuration", lease.ToString()));
            string e = Call(Lease);
            if (e != null && e.Contains("725")) e = Call(0);   // 영구 임대만 되는 공유기
            if (e != null && e.Contains("718")) return I18n.T("다른 기기가 이미 이 포트를 쓰고 있음") + " (718)";
            return e;
        }
        internal static string Delete(Gateway g, int port) => Soap(g, "DeletePortMapping", ("NewRemoteHost", ""), ("NewExternalPort", port.ToString()), ("NewProtocol", "TCP"));
        internal static string ExternalIp(Gateway g)
        {
            var body = Http("POST", g.Control, Envelope(g.Service, "GetExternalIPAddress"), g.Service + "#GetExternalIPAddress", out int code);
            return code == 200 ? Regex.Match(body, @"<NewExternalIPAddress>\s*([^<]*)<", RegexOptions.IgnoreCase).Groups[1].Value.Trim() : "";
        }

        static string Envelope(string service, string action, params (string k, string v)[] args)
        {
            var sb = new StringBuilder("<?xml version=\"1.0\"?><s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>");
            sb.Append("<u:").Append(action).Append(" xmlns:u=\"").Append(service).Append("\">");
            foreach (var (k, v) in args) sb.Append('<').Append(k).Append('>').Append(System.Security.SecurityElement.Escape(v ?? "")).Append("</").Append(k).Append('>');
            sb.Append("</u:").Append(action).Append("></s:Body></s:Envelope>");
            return sb.ToString();
        }
        /// <summary>성공이면 null, 실패면 오류 (UPnP 오류 번호 포함)</summary>
        static string Soap(Gateway g, string action, params (string k, string v)[] args)
        {
            var body = Http("POST", g.Control, Envelope(g.Service, action, args), g.Service + "#" + action, out int code);
            if (code == 200) return null;
            var ec = Regex.Match(body ?? "", @"<errorCode>\s*(\d+)", RegexOptions.IgnoreCase).Groups[1].Value;
            var ed = Regex.Match(body ?? "", @"<errorDescription>\s*([^<]*)<", RegexOptions.IgnoreCase).Groups[1].Value;
            return ec.Length > 0 ? ed + " (" + ec + ")" : "HTTP " + code;
        }
        static string Http(string method, string url, string body, string soapAction, out int code)
        {
            var rq = (HttpWebRequest)WebRequest.Create(url);
            rq.Method = method; rq.Timeout = rq.ReadWriteTimeout = 4000; rq.Proxy = null; rq.KeepAlive = false;
            if (body != null)
            {
                rq.ContentType = "text/xml; charset=\"utf-8\"";
                rq.Headers["SOAPAction"] = "\"" + soapAction + "\"";
                var b = Encoding.UTF8.GetBytes(body);
                rq.ContentLength = b.Length;
                using (var s = rq.GetRequestStream()) s.Write(b, 0, b.Length);
            }
            try
            {
                using (var rs = (HttpWebResponse)rq.GetResponse())
                using (var sr = new StreamReader(rs.GetResponseStream(), Encoding.UTF8)) { code = (int)rs.StatusCode; return sr.ReadToEnd(); }
            }
            catch (WebException ex) when (ex.Response is HttpWebResponse er)
            {
                using (er) using (var sr = new StreamReader(er.GetResponseStream(), Encoding.UTF8)) { code = (int)er.StatusCode; return sr.ReadToEnd(); }
            }
        }
    }
}
