// 따로 쓰던 ServerNow · ClientNow 에서 옮겨 오기: 옛 폴더에서 '복사' 만 하고 옛 파일은 바꾸거나 지우지 않음.
//   같은 포트를 쓰는 옛 ServerNow 가 켜져 있으면 다른 포트를 쓰거나 (단추를 눌렀을 때만) 끌 수 있음.
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Net;
using System.Net.Sockets;
using System.Text;
using System.Threading;
using NowKit;
using NowNet;
using SncClient;

namespace SNCNow
{
    public static class OldApps
    {
        public static string DefaultDir(string app) => SimSys.On ? Path.Combine(SimSys.Get("old") + "\\none", "..", app) : Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "NAMU.LABS", app);
        static object Json(string dir, string file) { try { var p = Path.Combine(dir ?? "", file); return File.Exists(p) ? MiniJson.Parse(File.ReadAllText(p, Encoding.UTF8)) : null; } catch { return null; } }

        /// <summary>포터블이면 exe 폴더를 골라도 알아듣게 (폴더 또는 그 안의 data)</summary>
        public static string Resolve(string dir, string marker)
        {
            if (string.IsNullOrEmpty(dir)) return null;
            foreach (var d in new[] { dir, Path.Combine(dir, "data") }) if (File.Exists(Path.Combine(d, marker))) return d;
            return null;
        }
        public static string ServerDir => Resolve(DefaultDir("ServerNow"), "server.json");
        public static string ClientDir => Resolve(DefaultDir("ClientNow"), "sites.json") ?? Resolve(DefaultDir("ClientNow"), "settings.json");

        public sealed class Peek { public int Users, Folders, Sites; }
        public static Peek Look(string server, string client)
        {
            var users = MiniJson.Arr(MiniJson.Get(Json(server, "server.json"), "users")) ?? new List<object>();
            return new Peek { Users = users.Count, Folders = users.Sum(u => (MiniJson.Arr(MiniJson.Get(u, "mounts")) ?? new List<object>()).Count), Sites = (MiniJson.Arr(Json(client, "sites.json")) ?? new List<object>()).Count };
        }

        static void CopyFile(string from, string name)
        {
            var src = Path.Combine(from, name); if (!File.Exists(src)) return;
            File.Copy(src, Path.Combine(Kit.DataDir, name), true);
        }
        static void KeepOld(string name) { var p = Path.Combine(Kit.DataDir, name); if (File.Exists(p)) File.Copy(p, p + ".before-import", true); }
        /// <summary>옛 앱의 실험실이 바꾼 시스템 값의 '원래 값' 도 가져옴 (여기서 꺼도 정확히 되돌아가게)</summary>
        static void Labs(string dir)
        {
            foreach (var kv in MiniJson.Obj(Json(dir, "labs-backup.json")) ?? new Dictionary<string, object>()) if (!NowLabs.SysBackup.Has(kv.Key)) NowLabs.SysBackup.Put(kv.Key, kv.Value);
        }
        static void Options(string dir, params string[] keys)
        {
            var o = MiniJson.Obj(Json(dir, "settings.json")); if (o == null) return;
            foreach (var kv in o) if (keys.Contains(kv.Key) || kv.Key.StartsWith("lab.")) Kit.Set(kv.Key, kv.Value);
            if (o.TryGetValue("boot.anim", out var b) && b is bool on && !on) Kit.Set("boot.anim", false);
            // 두 앱의 모양이 다르면 '자동' 이 아닌 쪽, 둘 다 골라 두었으면 나중에 가져온 쪽(ClientNow)
            foreach (var k in new[] { "theme", "lang" }) if (o.TryGetValue(k, out var v) && v is string s && s != "auto" && s.Length > 0) Kit.Set(k, s);
        }

        /// <summary>ServerNow → 사용자 · 폴더 · 포트 · 호스트 키 · 인증서 · 제한 · 공유 링크 · 옵션 · 활동 기록</summary>
        public static void ImportServer(string dir)
        {
            var o = MiniJson.Obj(Json(dir, "server.json")) ?? throw new Exception(I18n.T("ServerNow 설정을 읽지 못했습니다."));
            KeepOld("server.json");
            foreach (var f in new[] { "ssh_host_rsa_key", "server-cert.pfx.dpapi" }) CopyFile(dir, f);
            if (!File.Exists(Path.Combine(Kit.DataDir, "activity.log"))) CopyFile(dir, "activity.log");
            // ServerNow 는 창이 켜져 있으면 늘 서버가 켜진 상태였음 → 사용자가 있으면 켠 상태로
            o["on"] = (MiniJson.Arr(o.TryGetValue("users", out var u) ? u : null) ?? new List<object>()).Count > 0;
            File.WriteAllText(ServerConfig.FilePath, MiniJson.Write(o), new UTF8Encoding(false));
            Options(dir, "tray"); Labs(dir);
            Cert.Forget();
            Hub.Config = ServerConfig.Load();
            Kit.Set("imported.server", DateTime.Now.ToString("yyyy-MM-dd HH:mm:ss"));
            Kit.Log("가져오기: ServerNow — 사용자 " + Hub.Config.Users.Count + "명");
        }

        /// <summary>ClientNow → 사이트(저장한 비밀번호 포함) · 기억한 서버 · 전송 옵션. 같은 이름의 사이트가 있으면 새 이름으로. 더한 수를 돌려줌</summary>
        public static int ImportClient(string dir, bool dropLocalLink)
        {
            KeepOld("sites.json"); KeepOld("trusted.json");
            Sites.Load();
            int n = 0;
            foreach (var s in Sites.Read(Path.Combine(dir, "sites.json")))
            {
                if (dropLocalLink && s.Link && s.IsLocal) continue;   // 옛 ServerNow 와의 NowLink → '이 PC' 가 대신함
                if (Sites.All.Any(x => x.Name == s.Name && x.Url == s.Url)) continue;
                var name = s.Name; int k = 2; while (Sites.All.Any(x => string.Equals(x.Name, s.Name, StringComparison.OrdinalIgnoreCase))) s.Name = name + " " + k++;
                Sites.All.Add(s); n++;
            }
            Sites.Save();
            foreach (var kv in MiniJson.Obj(Json(dir, "trusted.json")) ?? new Dictionary<string, object>()) if (kv.Value is string fp && Trust.Get(kv.Key) == null) Trust.Set(kv.Key, fp);
            Options(dir, "view", "parallel", "conflict", "hidden", "local.dir", "last.addr"); Labs(dir);
            Kit.Set("imported.client", DateTime.Now.ToString("yyyy-MM-dd HH:mm:ss"));
            Kit.Log("가져오기: ClientNow — 사이트 " + n + "개");
            return n;
        }

        // ═══════════ 같은 포트를 쓰는 옛 ServerNow ═══════════
        public static bool Running { get { try { var l = Process.GetProcessesByName("ServerNow"); foreach (var p in l) p.Dispose(); return l.Length > 0; } catch { return false; } } }

        static bool Free(int port)
        {
            try { var l = new TcpListener(NowNet.Net.LoopbackOnly ? IPAddress.Loopback : IPAddress.IPv6Any, port); if (!NowNet.Net.LoopbackOnly) l.Server.DualMode = true; l.Server.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.ExclusiveAddressUse, true); l.Start(); l.Stop(); return true; }
            catch { return false; }
        }
        /// <summary>켜려는 서버 중 다른 프로그램이 쓰고 있는 포트 (이 앱이 이미 듣고 있는 것은 뺌)</summary>
        public static List<(string name, int port)> Busy(ServerConfig c)
        {
            var want = new List<(string, int, IListener)>();
            if (c.Sftp) want.Add(("SFTP", c.SftpPort, Servers.Ssh)); if (c.Ftp) want.Add(("FTP", c.FtpPort, Servers.Ftp)); if (c.Dav) want.Add(("WebDAV", c.DavPort, Servers.Dav));
            if (c.Now) want.Add(("NOW", c.NowPort, Servers.Now)); if (c.Web) want.Add(("Web", c.WebPort, Servers.Web));
            return want.Where(w => !(w.Item3.Running && w.Item3.Port == w.Item2) && !Free(w.Item2)).Select(w => (w.Item1, w.Item2)).ToList();
        }

        /// <summary>막힌 포트만 비어 있는 다른 번호로. 바꾼 것을 글로 돌려줌</summary>
        public static string MovePorts(ServerConfig c)
        {
            var busy = Busy(c); if (busy.Count == 0) return "";
            var used = new HashSet<int> { c.SftpPort, c.FtpPort, c.DavPort, c.NowPort, c.WebPort };
            int Next(int start) { for (int p = start; p < 65000; p++) if (!used.Contains(p) && Free(p)) { used.Add(p); return p; } return start; }
            var r = new List<string>();
            foreach (var (name, port) in busy)
            {
                int n = Next(port == 22 ? 2222 : port == 21 ? 2121 : port < 1024 ? port + 2000 : port + 10);
                if (name == "SFTP") c.SftpPort = n; else if (name == "FTP") { c.FtpPort = n; if (c.PasvMax + 200 < 65535) { c.PasvMin += 200; c.PasvMax += 200; } }
                else if (name == "WebDAV") c.DavPort = n; else if (name == "NOW") c.NowPort = n; else c.WebPort = n;
                r.Add(name + " " + port + " → " + n);
            }
            c.Upnp = false;   // 공유기 포트는 옛 ServerNow 가 쓰고 있을 수 있음 → 필요하면 다시 켜게
            c.Save();
            return string.Join(", ", r);
        }

        /// <summary>옛 ServerNow 끄기 (관리자 권한으로 돌고 있으므로 UAC 한 번). 데이터는 건드리지 않음</summary>
        public static bool Stop(bool noAutostart, out string err) => Admin.Run("stop-old" + (noAutostart ? " --no-autostart" : ""), out err);

        /// <summary>(관리자 쪽) 돌고 있는 ServerNow.exe 를 끝냄</summary>
        public static int StopNow(bool noAutostart)
        {
            var exes = new List<string>();
            foreach (var p in Process.GetProcessesByName("ServerNow"))
                using (p)
                {
                    try { exes.Add(p.MainModule.FileName); } catch { }
                    try { p.Kill(); p.WaitForExit(8000); } catch (Exception ex) { Console.Error.WriteLine(I18n.T("ServerNow 를 끄지 못했습니다.") + " " + ex.Message); return 1; }
                }
            var inst = NowPair.FindExe("ServerNow"); if (inst != null) exes.Add(inst);
            if (noAutostart) foreach (var e in exes.Distinct(StringComparer.OrdinalIgnoreCase)) if (File.Exists(e)) Kit.Run(e, "autostart off", out _, 20000);
            Thread.Sleep(300);
            return 0;
        }
    }
}
