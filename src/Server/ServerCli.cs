// 명령줄: 서버 쪽 (SNCNow server …)
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Text;
using System.Threading;
using NowKit;
using NowNet;
using NowNet.Ssh;

namespace SNCNow
{
    internal static partial class Program
    {
        static int Serve(List<string> a)
        {
            if (Background.Up) { Cli.Err("로그인하기 전에 켜진 서버가 이미 뒤에서 돌고 있습니다. 끄려면: syncpier server off  (다시 켜려면 server on)"); return 1; }
            if (ServerConfig.Damaged) { Cli.Err(ServerConfig.DamagedText); return 1; }
            if (Hub.Config.Users.Count == 0) Cli.Out(I18n.T("사용자가 없습니다. 먼저 'SyncPier server user add <이름> --path <폴더>' 로 만드세요."));
            Hub.Logged += e => { if (!Cli.Quiet) Console.WriteLine($"{e.At:HH:mm:ss}  {e.Proto,-9} {e.User,-10} {e.Remote,-15} {I18n.T(e.Text)}"); };
            Servers.Force = true;   // 창의 서버 스위치와 상관없이 이 창에서는 켬
            Servers.Apply();
            foreach (var l in Servers.All) if (l == Servers.Now ? Servers.Now.Shared : l.Running) Cli.Out($"  {l.Name,-10} :{l.Port}");
            if (!Servers.All.Any(l => l == Servers.Now ? Servers.Now.Shared : l.Running)) { Cli.Err(I18n.T("켜진 서버가 없습니다.")); return 1; }
            Cli.Out(I18n.T("주소") + ": " + string.Join(", ", Net.LocalIPs()) + "   (Ctrl+C)");
            var done = new ManualResetEvent(false);
            Roles.Changed += () => { if (!Roles.Server) { Cli.Out(I18n.T("서버 기능을 꺼서 멈춥니다.")); done.Set(); } };
            Console.CancelKeyPress += (s, e) => { e.Cancel = true; done.Set(); };
#if LINUX
            using var term = System.Runtime.InteropServices.PosixSignalRegistration.Create(System.Runtime.InteropServices.PosixSignal.SIGTERM, c => { c.Cancel = true; done.Set(); });
#endif
            // 다른 곳(GUI · CLI)에서 설정을 바꾸면 다시 읽음
            using (var w = Watch()) done.WaitOne();
            Servers.StopAll();
            return 0;
        }

        /// <summary>server.json 이 바뀌면 다시 읽고 적용</summary>
        public static FileSystemWatcher Watch()
        {
            Directory.CreateDirectory(Path.GetDirectoryName(ServerConfig.FilePath));
            var w = new FileSystemWatcher(Path.GetDirectoryName(ServerConfig.FilePath), "*.json") { NotifyFilter = NotifyFilters.LastWrite | NotifyFilters.FileName };
            System.Threading.Timer t = null, tr = null;
            void Role() { bool was = Roles.Server; Roles.Reload(); if (was != Roles.Server) Servers.Apply(); }   // 서버 기능을 끄면 돌고 있던 서버도 멈춤
            FileSystemEventHandler h = (s, e) =>
            {
                if (string.Equals(e.Name, "role.json", StringComparison.OrdinalIgnoreCase)) { tr?.Dispose(); tr = new System.Threading.Timer(_ => { try { Role(); } catch (Exception ex) { Kit.Log("role.json: " + ex.Message); } }, null, 100, Timeout.Infinite); return; }
                if (!string.Equals(e.Name, "server.json", StringComparison.OrdinalIgnoreCase)) return;
                t?.Dispose();
                t = new System.Threading.Timer(_ => { try { var c = ServerConfig.Reload(); if (c == null) return; Hub.Config = c; Servers.Apply(); } catch { } }, null, 400, Timeout.Infinite);
            };
            w.Changed += h; w.Created += h; w.Renamed += (s, e) => h(s, e);
#if LINUX
            // 이 계정의 inotify 한도가 찼으면: 5초마다 직접 봄
            try { w.EnableRaisingEvents = true; }
            catch (IOException)
            {
                Kit.Log("inotify 한도가 차서 설정 파일을 5초마다 봄"); var seen = new Dictionary<string, DateTime>(); DateTime At(string n) => File.GetLastWriteTimeUtc(Path.Combine(Kit.DataDir, n)); foreach (var n in new[] { "server.json", "role.json" }) seen[n] = At(n);
                var poll = new System.Threading.Timer(_ => { lock (seen) foreach (var n in seen.Keys.ToList()) if (At(n) is var x && x != seen[n]) { seen[n] = x; h(null, new FileSystemEventArgs(WatcherChangeTypes.Changed, w.Path, n)); } }, null, 5000, 5000); w.Disposed += (a, b) => poll.Dispose();
            }
#else
            w.EnableRaisingEvents = true;
#endif
            try { if (File.Exists(ServerConfig.FilePath) && File.GetLastWriteTimeUtc(ServerConfig.FilePath) >= ServerConfig.LoadedUtc.AddSeconds(-1)) h(null, new FileSystemEventArgs(WatcherChangeTypes.Changed, w.Path, "server.json")); } catch { }
            try { Role(); } catch { }
            return w;
        }

        static string OnOff(bool b) => b ? I18n.T("켜짐") : I18n.T("꺼짐");

        /// <summary>설정 파일에 생긴 일 (깨짐 · 예비로 되살림 · 지워진 사용자)</summary>
        static void ConfigNews()
        {
            if (ServerConfig.Damaged) Cli.Err(ServerConfig.DamagedText);
            else if (ServerConfig.Notice == "restored") Cli.Err("서버 설정 파일이 깨지거나 비어 있어 예비로 되살렸습니다. 사용자와 공유 폴더를 한 번 확인해 주세요.");
            else { var l = ServerConfig.LostUsers(); if (l.Count > 0) Cli.Err(ServerConfig.LostText(l)); }
        }
        static int Status()
        {
            var c = Hub.Config; ConfigNews();
            if (Cli.Json)
            {
                Cli.JsonOut(MiniJson.O("on", c.On, "running", LocalLink.Up, "name", c.ServerName, "sftp", c.Sftp, "sftpPort", (double)c.SftpPort, "ftp", c.Ftp, "ftpPort", (double)c.FtpPort, "dav", c.Dav, "davPort", (double)c.DavPort,
                    "now", c.Now, "nowPort", (double)c.NowPort, "lanOnly", c.LanOnly, "addresses", Net.LocalIPs().Cast<object>().ToList(), "users", c.Users.Select(u => (object)u.Name).ToList(),
                    "autostart", Sys.AutoStart, "background", Background.Up));
                return 0;
            }
            Cli.Out(I18n.T("서버") + ": " + OnOff(c.On) + (LocalLink.Up ? " · " + I18n.T("실행 중") : c.On ? " · " + I18n.T("SyncPier 를 열면 켜집니다") : ""));
            Cli.Table(new[] { I18n.T("프로토콜"), I18n.T("상태"), I18n.T("포트") }, new List<IList<string>>
            {
                new[] { "SFTP / SCP", OnOff(c.Sftp), c.SftpPort.ToString() },
                new[] { "FTP / FTPS", OnOff(c.Ftp), c.FtpPort.ToString() + (c.FtpTlsRequired ? " (TLS)" : "") },
                new[] { "WebDAV", OnOff(c.Dav), c.DavPort.ToString() + (c.DavTls ? " (HTTPS)" : "") },
                new[] { "NOW", OnOff(c.Now), c.NowPort.ToString() },
            });
            Cli.Out(I18n.T("이름") + ": " + c.ServerName + "   " + I18n.T("주소") + ": " + string.Join(", ", Net.LocalIPs()));
            Cli.Out(I18n.T("로컬 네트워크만") + ": " + OnOff(c.LanOnly) + "   " + I18n.T("자동 실행") + ": " + OnOff(Sys.AutoStart));
            Cli.Out(I18n.T("사용자") + ": " + (c.Users.Count == 0 ? I18n.T("없음") : string.Join(", ", c.Users.Select(u => u.Name + (u.Enabled ? "" : " (" + I18n.T("꺼짐") + ")")))));
            return 0;
        }

        static string ReadSecret(string prompt)
        {
            Console.Error.Write(I18n.T(prompt) + ": ");
            if (Console.IsInputRedirected) return Console.ReadLine() ?? "";
            var sb = new System.Text.StringBuilder();
            while (true)
            {
                var k = Console.ReadKey(true);
                if (k.Key == ConsoleKey.Enter) break;
                if (k.Key == ConsoleKey.Backspace) { if (sb.Length > 0) sb.Length--; continue; }
                if (!char.IsControl(k.KeyChar)) sb.Append(k.KeyChar);
            }
            Console.Error.WriteLine();
            return sb.ToString();
        }
        static string NewPassword(List<string> a)
        {
            var pw = Cli.Opt(a, "--password");
            if (pw != null) return pw;
            pw = ReadSecret("비밀번호");
            if (ReadSecret("비밀번호 확인") != pw) throw new Exception(I18n.T("비밀번호가 서로 다릅니다."));
            return pw;
        }

        static int UserCmd(List<string> a)
        {
            var c = Hub.Config;
            string sub = a.Count > 0 ? a[0].ToLowerInvariant() : "list"; if (a.Count > 0) a.RemoveAt(0);
            if (sub == "list" || sub == "ls")
            {
                if (Cli.Json) { Cli.JsonOut(c.Users.Select(u => (object)MiniJson.O("name", u.Name, "enabled", u.Enabled, "lastLogin", u.LastLogin, "mounts", u.Mounts.Select(m => (object)MiniJson.O("name", m.Name, "path", m.Path, "write", m.Write)).ToList())).ToList()); return 0; }
                if (c.Users.Count == 0) { Cli.Out(I18n.T("사용자가 없습니다.")); return 0; }
                Cli.Table(new[] { I18n.T("이름"), I18n.T("상태"), I18n.T("폴더"), I18n.T("마지막 로그인") },
                    c.Users.Select(u => (IList<string>)new[] { u.Name, OnOff(u.Enabled), string.Join("; ", u.Mounts.Select(m => m.Name + "=" + m.Path + (m.Write ? " (R/W)" : " (R)"))), u.LastLogin }));
                return 0;
            }
            string name = a.Count > 0 ? a[0] : null; if (name == null) { Cli.Err(I18n.T("사용자 이름을 주세요.")); return 2; }
            a.RemoveAt(0);
            var u0 = c.Find(name);
            switch (sub)
            {
                case "add":
                    {
                        if (u0 != null) { Cli.Err(I18n.F("이미 있는 사용자: {0}", name)); return 1; }
                        if (!ValidName(name)) { Cli.Err(I18n.T("사용자 이름은 영문 · 숫자 · . _ - 로 1~32자")); return 2; }
                        string path = Cli.Opt(a, "--path"); bool write = Cli.Flag(a, "--write");
                        var u = new User { Name = name };
                        string ex = Cli.Opt(a, "--expires");
                        if (ex != null) { if (User.ParseDay(ex) == null) { Cli.Err(I18n.T("날짜는 yyyy-MM-dd 로")); return 2; } u.Expires = ex.Trim(); }
                        u.SetPassword(NewPassword(a));
                        if (path != null)
                        {
                            path = Path.GetFullPath(path);
                            if (!Directory.Exists(path)) { Cli.Err(I18n.F("폴더가 없습니다: {0}", path)); return 1; }
                            u.Mounts.Add(new Mount { Name = MountName(path), Path = path, Write = write });
                        }
                        c.Users.Add(u); c.Save();
                        Cli.Out(I18n.F("사용자를 만들었습니다: {0}", name));
                        return 0;
                    }
                case "del": case "rm": case "remove":
                    if (u0 == null) { Cli.Err(I18n.F("없는 사용자: {0}", name)); return 1; }
                    if (!Cli.Confirm(I18n.F("사용자 {0} 을(를) 지울까요?", name))) return 1;
                    c.Users.Remove(u0); c.Save(); Cli.Out(I18n.T("지웠습니다.")); return 0;
                case "passwd": case "password":
                    if (u0 == null) { Cli.Err(I18n.F("없는 사용자: {0}", name)); return 1; }
                    u0.SetPassword(NewPassword(a)); c.Save(); Cli.Out(I18n.T("비밀번호를 바꿨습니다.")); return 0;
                case "key": case "keys":
                    {
                        if (u0 == null) { Cli.Err(I18n.F("없는 사용자: {0}", name)); return 1; }
                        string op = a.Count > 0 ? a[0].ToLowerInvariant() : "list"; if (a.Count > 0) a.RemoveAt(0);
                        if (op == "list" || op == "ls")
                        {
                            if (Cli.Json) { Cli.JsonOut(u0.Keys.Select(k => (object)MiniJson.O("key", k, "fp", NowNet.Ssh.HostKey.Fingerprint(User.KeyBlob(k)))).ToList()); return 0; }
                            if (u0.Keys.Count == 0) { Cli.Out(I18n.T("공개 키가 없습니다.")); return 0; }
                            for (int i = 0; i < u0.Keys.Count; i++) { var kb = User.KeyBlob(u0.Keys[i]); Cli.Out((i + 1) + "  " + NowNet.Ssh.HostKey.KeyType(kb) + "  " + NowNet.Ssh.HostKey.Fingerprint(kb) + "  " + Comment(u0.Keys[i])); }
                            return 0;
                        }
                        if (op == "add")
                        {
                            if (a.Count == 0) { Cli.Err("server user key <name> add <file.pub | \"ssh-ed25519 AAAA…\">"); return 2; }
                            var src = string.Join(" ", a);
                            var lines = File.Exists(src) ? File.ReadAllLines(src).ToList() : new List<string> { src };
                            int n = 0;
                            foreach (var l in lines.Select(x => x.Trim()).Where(x => x.Length > 0 && !x.StartsWith("#")))
                            {
                                var kb = User.KeyBlob(l);
                                if (kb == null) { Cli.Err(I18n.F("공개 키 형식이 아닙니다: {0}", l.Length > 40 ? l.Substring(0, 40) + "…" : l)); return 1; }
                                if (u0.HasKey(kb)) continue;
                                u0.Keys.Add(l); n++;
                            }
                            c.Save(); Cli.Out(I18n.F("공개 키 {0}개를 더했습니다.", n)); return 0;
                        }
                        if (op == "del" || op == "rm" || op == "remove")
                        {
                            if (a.Count == 0 || !int.TryParse(a[0], out var idx) || idx < 1 || idx > u0.Keys.Count) { Cli.Err(I18n.T("지울 키 번호를 주세요 (user key <name> list).")); return 2; }
                            u0.Keys.RemoveAt(idx - 1); c.Save(); Cli.Out(I18n.T("지웠습니다.")); return 0;
                        }
                        Cli.Err(I18n.F("알 수 없는 명령: {0}", op)); return 2;
                    }
                case "expire": case "expires":
                    {
                        if (u0 == null) { Cli.Err(I18n.F("없는 사용자: {0}", name)); return 1; }
                        string d = a.Count > 0 ? a[0].Trim() : "";
                        if (d == "never" || d == "none" || d == "off" || d == "") u0.Expires = "";
                        else if (User.ParseDay(d) == null) { Cli.Err(I18n.T("날짜는 yyyy-MM-dd 로")); return 2; }
                        else u0.Expires = d;
                        c.Save(); Cli.Out(u0.Expires.Length > 0 ? u0.Name + " → " + u0.Expires : I18n.T("기한 없음")); return 0;
                    }
                case "enable": case "disable":
                    if (u0 == null) { Cli.Err(I18n.F("없는 사용자: {0}", name)); return 1; }
                    u0.Enabled = sub == "enable"; c.Save(); Cli.Out(OnOff(u0.Enabled)); return 0;
                default: Cli.Err(I18n.F("알 수 없는 명령: {0}", sub)); return 2;
            }
        }
        static string Comment(string line) { var p = line.Split(new[] { ' ' }, 3, StringSplitOptions.RemoveEmptyEntries); return p.Length > 2 ? p[2] : ""; }
        public static bool ValidName(string n) => n.Length >= 1 && n.Length <= 32 && n.All(ch => char.IsLetterOrDigit(ch) && ch < 128 || ch == '.' || ch == '_' || ch == '-');
        public static string MountName(string path)
        {
            var n = Path.GetFileName(path.TrimEnd(Path.DirectorySeparatorChar));
#if LINUX
            if (string.IsNullOrEmpty(n)) n = "root";
#endif
            if (string.IsNullOrEmpty(n)) n = path.Substring(0, 1).ToUpperInvariant() + "-drive";
            return n;
        }

        static int MountCmd(List<string> a)
        {
            var c = Hub.Config;
            string sub = a.Count > 0 ? a[0].ToLowerInvariant() : ""; if (a.Count > 0) a.RemoveAt(0);
            string name = Cli.Opt(a, "--name"); bool write = Cli.Flag(a, "--write");
            if (a.Count < 2) { Cli.Err("mount add <user> <path> | mount del <user> <name>"); return 2; }
            var u = c.Find(a[0]); if (u == null) { Cli.Err(I18n.F("없는 사용자: {0}", a[0])); return 1; }
            if (sub == "add")
            {
                var path = Path.GetFullPath(a[1]);
                if (!Directory.Exists(path)) { Cli.Err(I18n.F("폴더가 없습니다: {0}", path)); return 1; }
                name = name ?? MountName(path);
                if (u.Mounts.Any(m => m.Name.Equals(name, StringComparison.OrdinalIgnoreCase))) { Cli.Err(I18n.F("이미 있는 이름: {0}", name)); return 1; }
                u.Mounts.Add(new Mount { Name = name, Path = path, Write = write }); c.Save();
                Cli.Out(I18n.F("{0} 에게 {1} 을(를) 공유했습니다.", u.Name, path)); return 0;
            }
            if (sub == "del" || sub == "rm")
            {
                int n = u.Mounts.RemoveAll(m => m.Name.Equals(a[1], StringComparison.OrdinalIgnoreCase));
                if (n == 0) { Cli.Err(I18n.F("없는 이름: {0}", a[1])); return 1; }
                c.Save(); Cli.Out(I18n.T("지웠습니다.")); return 0;
            }
            Cli.Err(I18n.F("알 수 없는 명령: {0}", sub)); return 2;
        }

        static int SetCmd(List<string> a)
        {
            if (a.Count < 2) { Cli.Err("set <key> <value>"); return 2; }
            var c = Hub.Config; string k = a[0].ToLowerInvariant(), v = a[1];
            bool B() { var x = v.ToLowerInvariant(); if (x == "on" || x == "true" || x == "1" || x == "yes") return true; if (x == "off" || x == "false" || x == "0" || x == "no") return false; throw new Exception(I18n.T("on 또는 off 를 주세요.")); }
            int P() { if (!int.TryParse(v, out var p) || p < 1 || p > 65535) throw new Exception(I18n.T("포트는 1~65535")); return p; }
            switch (k)
            {
                case "sftp": c.Sftp = B(); break; case "ftp": c.Ftp = B(); break; case "dav": case "webdav": c.Dav = B(); break; case "now": case "clientnow": c.Now = B(); break;
                case "web": c.Web = B(); break; case "web-tls": c.WebTls = B(); break; case "web-port": c.WebPort = P(); break;
                case "admin-password":
                    if (v.Length < 8) throw new Exception(I18n.T("관리자 비밀번호는 8자 이상이어야 합니다."));
                    c.Admin = new User { Name = "admin" }; c.Admin.SetPassword(v); c.Save(); Cli.Out(I18n.T("웹 관리자 비밀번호를 정했습니다.")); return 0;
                case "admin-off": c.Admin = new User { Name = "admin" }; c.Save(); Cli.Out(I18n.T("웹 관리를 껐습니다.")); return 0;
                case "discovery": c.Discovery = B(); break; case "lan-only": c.LanOnly = B(); break; case "ftp-tls-required": c.FtpTlsRequired = B(); break; case "dav-tls": c.DavTls = B(); break;
                case "sftp-port": c.SftpPort = P(); break; case "ftp-port": c.FtpPort = P(); break; case "dav-port": c.DavPort = P(); break; case "now-port": c.NowPort = P(); break;
                case "pasv-min": c.PasvMin = P(); break; case "pasv-max": c.PasvMax = P(); break;
                case "name": c.ServerName = v; break;
                case "recycle": c.Recycle = B(); break;
                case "allow-ips": case "deny-ips":
                    {
                        var bad = IpList.Invalid(v);
                        if (bad.Count > 0) throw new Exception(I18n.T("주소 형식이 아닙니다") + ": " + string.Join(", ", bad));
                        if (k == "allow-ips") c.AllowIps = IpList.Normalize(v); else c.DenyIps = IpList.Normalize(v);
                        v = IpList.Normalize(v); break;
                    }
                default: Cli.Err(I18n.F("알 수 없는 설정: {0}", k)); return 2;
            }
            c.Save(); Cli.Out(k + " = " + v);
            return 0;
        }

        static int LinksCmd(List<string> a)
        {
            var c = Hub.Config;
            string sub = a.Count > 0 ? a[0].ToLowerInvariant() : "list"; if (a.Count > 0) a.RemoveAt(0);
            switch (sub)
            {
                case "list": case "ls":
                    if (Cli.Json) { Cli.JsonOut(c.Links.Select(l => l.Public()).ToList()); return 0; }
                    if (c.Links.Count == 0) { Cli.Out(I18n.T("공유 링크가 없습니다.")); return 0; }
                    Cli.Table(new[] { "id", I18n.T("사용자"), I18n.T("경로"), I18n.T("기한"), I18n.T("받은 횟수"), I18n.T("상태") },
                        c.Links.Select(l => (IList<string>)new[] { l.Id, l.User, l.Path, l.Expires.Length > 0 ? l.Expires : "-", l.Max > 0 ? l.Count + "/" + l.Max : l.Count.ToString(), l.Dead ? I18n.T("끝남") : I18n.T("켜짐") }));
                    return 0;
                case "del": case "rm":
                    if (a.Count == 0) { Cli.Err("links del <id>"); return 2; }
                    if (!ShareLink.Remove(a[0])) { Cli.Err(I18n.F("없는 이름: {0}", a[0])); return 1; }
                    Cli.Out(I18n.T("지웠습니다.")); return 0;
                case "clear":
                    if (!Cli.Confirm(I18n.T("공유 링크를 모두 끊을까요? 받은 사람들은 더 이상 받을 수 없습니다."))) return 1;
                    c.Links.Clear(); c.Save(); Cli.Out(I18n.T("지웠습니다.")); return 0;
            }
            Cli.Err(I18n.F("알 수 없는 명령: {0}", sub)); return 2;
        }

        /// <summary>UPnP: scan 은 공유기를 찾기만 함 (아무것도 바꾸지 않음). on/off 는 설정만 바꾸고 실행 중인 ServerNow 가 열고 닫음</summary>
        static int UpnpCmd(List<string> a)
        {
            var c = Hub.Config;
            string sub = a.Count > 0 ? a[0].ToLowerInvariant() : "status"; if (a.Count > 0) a.RemoveAt(0);
            switch (sub)
            {
                case "status":
                    if (Cli.Json) { Cli.JsonOut(MiniJson.O("on", c.Upnp, "ports", c.UpnpWhat, "lanOnly", c.LanOnly)); return 0; }
                    Cli.Out("UPnP: " + OnOff(c.Upnp) + "   " + I18n.T("열 서버") + ": " + c.UpnpWhat + (c.Upnp && c.LanOnly ? "   (" + I18n.T("'같은 네트워크에서만' 이 켜져 있어 포트를 열지 않습니다") + ")" : ""));
                    return 0;
                case "scan":
                    {
                        var l = Upnp.Discover(3000);
                        if (Cli.Json) { Cli.JsonOut(l.Select(g => (object)MiniJson.O("name", g.Name, "control", g.Control, "service", g.Service, "local", g.LocalIp)).ToList()); return 0; }
                        if (l.Count == 0) { Cli.Out(I18n.T("공유기를 찾지 못했습니다 — 공유기가 UPnP 를 지원하지 않거나 꺼져 있습니다")); return 1; }
                        foreach (var g in l) Cli.Out(g.Name + "  " + g.Service + "  " + g.Control + "  (" + g.LocalIp + ")");
                        return 0;
                    }
                case "on":
                    Cli.Out(I18n.T(UpnpWarning));
                    if (!Cli.Confirm("이해했고 켭니다")) return 1;
                    c.Upnp = true; c.LanOnly = false; c.Save();
                    Cli.Out(I18n.T("UPnP 를 켰습니다. 실행 중인 SyncPier 가 공유기 포트를 엽니다 ('같은 네트워크에서만' 은 꺼짐)."));
                    return 0;
                case "off":
                    c.Upnp = false; c.Save();
                    try { Upnp.RemoveAll(); } catch { }
                    Cli.Out(I18n.T("UPnP 를 껐습니다. 공유기에 연 포트를 닫았습니다.")); return 0;
                case "ports":
                    {
                        var l = string.Join(",", a).Split(',').Select(x => x.Trim().ToLowerInvariant()).Where(x => x.Length > 0).Distinct().ToList();
                        var bad = l.Where(x => !Upnp.Kinds.Contains(x)).ToList();
                        if (bad.Count > 0 || l.Count == 0) { Cli.Err("upnp ports sftp,now,web,dav"); return 2; }
                        c.UpnpWhat = string.Join(",", l); c.Save(); Cli.Out("upnp ports = " + c.UpnpWhat); return 0;
                    }
            }
            Cli.Err("upnp status | scan | on | off | ports <list>"); return 2;
        }

        public const string UpnpWarning = "UPnP 로 공유기 포트를 열면 이 PC 가 인터넷에 노출됩니다.\n\n• 인터넷의 누구나 이 PC 의 서버에 접속을 시도할 수 있습니다 (비밀번호 대입 공격 등). 사용자마다 길고 다른 비밀번호를 쓰세요.\n• '같은 네트워크에서만 접속 허용' 이 꺼집니다.\n• FTP 는 열지 않습니다. 암호화되는 SFTP · NOW (또는 HTTPS 로 켠 웹 · WebDAV) 만 여는 것을 권합니다.\n• 공유기 설정이 바뀝니다 — 끄거나, SyncPier 를 끝내거나, 제거하면 연 포트를 닫습니다 (임대 1시간, 20분마다 다시 등록).";

#if !LINUX
        static int SmbCmd(List<string> a)
        {
            string sub = a.Count > 0 ? a[0].ToLowerInvariant() : "list"; if (a.Count > 0) a.RemoveAt(0);
            if (sub == "list" || sub == "ls")
            {
                var l = Sys.Shares().Where(s => !s.Special).ToList();
                if (Cli.Json) { Cli.JsonOut(l.Select(s => (object)MiniJson.O("name", s.Name, "path", s.Path, "access", s.Access)).ToList()); return 0; }
                if (l.Count == 0) { Cli.Out(I18n.T("공유한 폴더가 없습니다.")); return 0; }
                Cli.Table(new[] { I18n.T("이름"), I18n.T("폴더"), I18n.T("권한") }, l.Select(s => (IList<string>)new[] { "\\\\" + Environment.MachineName + "\\" + s.Name, s.Path, s.Access }));
                return 0;
            }
            if (!Cli.NeedAdmin()) return 1;
            string user = Cli.Opt(a, "--user"); bool write = Cli.Flag(a, "--write");
            if (sub == "add")
            {
                if (a.Count < 2) { Cli.Err("smb add <name> <path> [--user U] [--write]"); return 2; }
                if (!Sys.AddShare(a[0], Path.GetFullPath(a[1]), user ?? "everyone", write, out var err)) { Cli.Err(err); return 1; }
                Cli.Out(I18n.F("공유했습니다: {0}", "\\\\" + Environment.MachineName + "\\" + a[0])); return 0;
            }
            if (sub == "del" || sub == "rm")
            {
                if (a.Count < 1) { Cli.Err("smb del <name>"); return 2; }
                if (!Sys.RemoveShare(a[0], out var err)) { Cli.Err(err); return 1; }
                Cli.Out(I18n.T("공유를 끝냈습니다.")); return 0;
            }
            Cli.Err(I18n.F("알 수 없는 명령: {0}", sub)); return 2;
        }

        static int AutoCmd(List<string> a) => AutoStart.Cli(a);
#endif

        /// <summary>NowLink: 이 PC 에 따로 설치한 ClientNow 를 비밀번호 없이 연결 (토큰은 이 PC(127.0.0.1)에서만 통함)</summary>
        static int LinkCmd(List<string> a)
        {
            string sub = a.Count > 0 ? a[0].ToLowerInvariant() : "status"; if (a.Count > 0) a.RemoveAt(0);
            var c = Hub.Config;
            switch (sub)
            {
                case "pair":
                    {
                        var name = Cli.Opt(a, "--user");
                        var u = name != null ? c.Find(name) : c.Users.FirstOrDefault(x => x.Enabled);
                        if (u == null) { Cli.Err(name != null ? I18n.F("그런 사용자가 없습니다: {0}", name) : I18n.T("먼저 사용자를 만드세요 (SyncPier server user add <이름>).")); return 1; }
                        var o = Hub.NowLinkPair(u);
                        if (Cli.Json) Cli.JsonOut(o);
                        else
                        {
                            Cli.Out(I18n.F("NowLink 를 만들었습니다 — 사용자 {0}, now://127.0.0.1:{1}", u.Name, c.NowPort));
                            Cli.Out(I18n.T("따로 설치한 ClientNow 에 넣으려면 --json 으로 받아 'ClientNow sites import' 에 넘기세요. SyncPier 안에서는 자동으로 이어져 있습니다."));
                        }
                        if (!c.Now) Cli.Err(I18n.T("NOW 서버가 꺼져 있습니다 — SyncPier server set now on"));
                        return 0;
                    }
                case "unpair": case "off":
                    Hub.NowLinkUnpair(); Cli.Out(I18n.T("NowLink 를 끊었습니다.")); return 0;
                case "status":
                    {
                        var u = Hub.NowLinkUser;
                        if (Cli.Json) Cli.JsonOut(MiniJson.O("paired", u != null, "user", u?.Name));
                        else Cli.Out(u != null ? I18n.F("NowLink: 연결됨 (사용자 {0})", u.Name) : I18n.T("NowLink: 없음"));
                        return u != null ? 0 : 1;
                    }
                default: Cli.Err(I18n.F("알 수 없는 명령: {0}", sub)); return 2;
            }
        }

        static int Fingerprints()
        {
            var ssh = SshServer.LoadKey().Fingerprint();
            var tls = Cert.Fingerprint();
            if (Cli.Json) { Cli.JsonOut(MiniJson.O("ssh", ssh, "tls", tls)); return 0; }
            Cli.Out("SSH (RSA)  " + ssh);
            Cli.Out("TLS        SHA256 " + tls);
            return 0;
        }

        /// <summary>암호 구현 점검 (알려진 답 · 왕복)</summary>
        static int SelfTest()
        {
            string Hex(byte[] b) => BitConverter.ToString(b).Replace("-", "").ToLowerInvariant();
            byte[] Un(string h) => Enumerable.Range(0, h.Length / 2).Select(i => Convert.ToByte(h.Substring(i * 2, 2), 16)).ToArray();
            int bad = 0;
            void Check(string name, bool ok) { Cli.Out((ok ? "OK    " : "FAIL  ") + name); if (!ok) bad++; }
            Check("SHA3-256(abc)", Hex(Keccak.Sha3_256(System.Text.Encoding.ASCII.GetBytes("abc"))) == "3a985da74fe225b2045c172d6bd390bd855f086e3e9d525b46bfe24511431532");
            Check("SHA3-512('')", Hex(Keccak.Sha3_512(new byte[0])).StartsWith("a69f73cca23a9ac5c8b567dc185a756e97c982164fe25859e0d1dcc1475c80a6"));
            Check("SHAKE128('')", Hex(Keccak.Shake128().Squeeze(32)) == "7f9c2ba4e88f827d616045507605853ed73b8093f6efbc88eb1a6eacfa66ef26");
            Check("SHAKE256('')", Hex(Keccak.Shake256(32, new byte[0])) == "46b9dd2b0ba88d13233b3feb743eeb243fcd52ea62b81b82b50c27646ed5762f");
            Check("X25519 RFC7748", Hex(X25519.ScalarMult(Un("a546e36bf0527c9d3b16154b82465edd62144c0ac1fc5a18506a2244ba449ac4"), Un("e6db6867583030db3594c1a424b15f7c726624ec26b3353b10a903a6d0ab1c4c"))) == "c3da55379de9c6908e94ea4df28d084f32eccf03491c71f754b4075577a28552");
            var (a1, b1) = X25519.KeyPair(); var (a2, b2) = X25519.KeyPair();
            Check("X25519 DH", Hex(X25519.Shared(a1, b2)) == Hex(X25519.Shared(a2, b1)));
            var epub = Un("d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a");
            var esig = Un("e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e065224901555fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b");
            Check("Ed25519 RFC8032", Ed25519.Verify(epub, esig, new byte[0]));
            var eseed = Un("9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60");
            Check("Ed25519 pubkey", Hex(Ed25519.PublicKey(eseed)) == Hex(epub));
            Check("Ed25519 sign RFC8032", Hex(Ed25519.Sign(eseed, new byte[0])) == Hex(esig));
            esig[3] ^= 1; Check("Ed25519 forged rejected", !Ed25519.Verify(epub, esig, new byte[0]));
            var sw = System.Diagnostics.Stopwatch.StartNew(); bool all = true;
            for (int i = 0; i < 20; i++) { var (ek, dk) = MlKem768.KeyGen(); var (k1, ct) = MlKem768.Encaps(ek); all &= Hex(MlKem768.Decaps(dk, ct)) == Hex(k1); if (i == 0) { ct[5] ^= 1; all &= Hex(MlKem768.Decaps(dk, ct)) != Hex(k1); } }
            Check("ML-KEM-768 x20 (" + sw.ElapsedMilliseconds / 20 + " ms)", all);
#if !LINUX
            // 실험실 시스템 튜닝의 백업 · 복원 (임시 키 HKCU\Software\NowTest 에서만, 끝나면 지움)
            const string tp = @"Software\NowTest\SyncPier";
            try
            {
                var hk = Microsoft.Win32.Registry.CurrentUser;
                object Val() { using (var k = hk.OpenSubKey(tp)) return k?.GetValue("V"); }
                bool hadBackup = NowLabs.SysBackup.Has("selftest.reg");
                Check("lab backup: apply on missing value", NowLabs.RegTweak.Apply("selftest.reg", hk, tp, "V", unchecked((int)0xFFFFFFFF), Microsoft.Win32.RegistryValueKind.DWord) == null && Val() is int v1 && v1 == -1 && NowLabs.SysBackup.Has("selftest.reg"));
                Check("lab backup: revert deletes value", NowLabs.RegTweak.RevertReg("selftest.reg", hk, tp, "V") == null && Val() == null && !NowLabs.SysBackup.Has("selftest.reg"));
                using (var k = hk.CreateSubKey(tp)) k.SetValue("V", 10, Microsoft.Win32.RegistryValueKind.DWord);
                NowLabs.RegTweak.Apply("selftest.reg", hk, tp, "V", unchecked((int)0xFFFFFFFF), Microsoft.Win32.RegistryValueKind.DWord);
                Check("lab backup: revert restores DWORD 10", NowLabs.RegTweak.RevertReg("selftest.reg", hk, tp, "V") == null && Val() is int v2 && v2 == 10);
                using (var k = hk.CreateSubKey(tp)) k.SetValue("V", "%TEMP%\\x", Microsoft.Win32.RegistryValueKind.ExpandString);
                NowLabs.RegTweak.Apply("selftest.reg", hk, tp, "V", 1, Microsoft.Win32.RegistryValueKind.DWord);
                NowLabs.RegTweak.RevertReg("selftest.reg", hk, tp, "V");
                using (var k = hk.OpenSubKey(tp)) Check("lab backup: revert restores kind + raw text", k.GetValueKind("V") == Microsoft.Win32.RegistryValueKind.ExpandString && (string)k.GetValue("V", null, Microsoft.Win32.RegistryValueOptions.DoNotExpandEnvironmentNames) == "%TEMP%\\x");
                Check("lab backup: no leftover", hadBackup || !NowLabs.SysBackup.Has("selftest.reg"));
            }
            finally { try { Microsoft.Win32.Registry.CurrentUser.DeleteSubKeyTree(@"Software\NowTest", false); } catch { } }
#endif
            // UPnP: 설명 XML 해석 + 가짜 공유기(127.0.0.1)로 SOAP 왕복 — 진짜 공유기는 건드리지 않음
            Check("UPnP SSDP LOCATION", Upnp.ParseLocation("HTTP/1.1 200 OK\r\nST: x\r\nLocation: http://192.168.0.1:5000/rootDesc.xml\r\n\r\n") == "http://192.168.0.1:5000/rootDesc.xml");
            var gd = Upnp.ParseDescription("<root><device><friendlyName>Test Router</friendlyName><serviceList><service><serviceType>urn:schemas-upnp-org:service:Layer3Forwarding:1</serviceType><controlURL>/l3f</controlURL></service>"
                + "<service><serviceType>urn:schemas-upnp-org:service:WANPPPConnection:1</serviceType><controlURL>/ppp</controlURL></service><service><serviceType>urn:schemas-upnp-org:service:WANIPConnection:1</serviceType><controlURL>ctl/IPConn</controlURL></service></serviceList></device></root>", "http://192.168.0.1:5000/desc/root.xml");
            Check("UPnP description → WANIPConnection controlURL", gd != null && gd.Control == "http://192.168.0.1:5000/desc/ctl/IPConn" && gd.Service.EndsWith("WANIPConnection:1") && gd.Name == "Test Router");
            var fake = new System.Net.Sockets.TcpListener(System.Net.IPAddress.Loopback, 0); fake.Start();
            var got = new List<string>();
            var srv = new Thread(() =>
            {
                try
                {
                    for (int n = 0; n < 5; n++)
                        using (var cl = fake.AcceptTcpClient())
                        {
                            var ns = cl.GetStream(); var hdr = new StringBuilder(); int len = 0;
                            while (!hdr.ToString().EndsWith("\r\n\r\n")) { int ch = ns.ReadByte(); if (ch < 0) break; hdr.Append((char)ch); }
                            var mm = System.Text.RegularExpressions.Regex.Match(hdr.ToString(), @"Content-Length:\s*(\d+)", System.Text.RegularExpressions.RegexOptions.IgnoreCase); if (mm.Success) len = int.Parse(mm.Groups[1].Value);
                            var bb = new byte[len]; int r = 0; while (r < len) { int k = ns.Read(bb, r, len - r); if (k <= 0) break; r += k; }
                            string body = Encoding.UTF8.GetString(bb); lock (got) got.Add(body);
                            bool fail = body.Contains("AddPortMapping") && body.Contains("<NewLeaseDuration>3600<");
                            string resp = fail ? "<s:Envelope><s:Body><s:Fault><detail><UPnPError><errorCode>725</errorCode><errorDescription>OnlyPermanentLeasesSupported</errorDescription></UPnPError></detail></s:Fault></s:Body></s:Envelope>"
                                : body.Contains("GetExternalIPAddress") ? "<s:Envelope><s:Body><u:GetExternalIPAddressResponse><NewExternalIPAddress>203.0.113.5</NewExternalIPAddress></u:GetExternalIPAddressResponse></s:Body></s:Envelope>" : "<s:Envelope><s:Body/></s:Envelope>";
                            var rb = Encoding.UTF8.GetBytes(resp);
                            var h = Encoding.ASCII.GetBytes((fail ? "HTTP/1.1 500 Internal Server Error" : "HTTP/1.1 200 OK") + "\r\nContent-Type: text/xml\r\nContent-Length: " + rb.Length + "\r\nConnection: close\r\n\r\n");
                            ns.Write(h, 0, h.Length); ns.Write(rb, 0, rb.Length);
                        }
                }
                catch { }
            }) { IsBackground = true };
            srv.Start();
            var fg = new Upnp.Gateway { Control = "http://127.0.0.1:" + ((System.Net.IPEndPoint)fake.LocalEndpoint).Port + "/ctl", Service = "urn:schemas-upnp-org:service:WANIPConnection:1", LocalIp = "192.168.0.6", Name = "fake" };
            Check("UPnP AddPortMapping (725 → permanent lease)", Upnp.Add(fg, 40022, "SyncPier test") == null && got.Count == 2 && got[1].Contains("<NewLeaseDuration>0<") && got[1].Contains("<NewInternalClient>192.168.0.6<"));
            Check("UPnP GetExternalIPAddress", Upnp.ExternalIp(fg) == "203.0.113.5");
            Check("UPnP DeletePortMapping", Upnp.Delete(fg, 40022) == null && got.Count == 4 && got[3].Contains("DeletePortMapping") && got[3].Contains("<NewExternalPort>40022<"));
            fake.Stop();
#if !LINUX
            // 읽기만 (시스템 값은 바꾸지 않음)
            var sch = Labs.ActiveScheme(); var (wac, wdc) = Labs.WifiIdx(sch);
            Cli.Out("INFO  power scheme " + (sch ?? "-") + " · Wi-Fi power saving AC " + wac + " DC " + wdc + " · adapters allowing power-off " + Labs.NicsAllowingOff().Count);
#endif
            return bad == 0 ? 0 : 1;
        }

        static int LogCmd(List<string> a)
        {
            int n = int.TryParse(Cli.Opt(a, "-n", "50"), out var x) ? x : 50;
            var f = Path.Combine(Kit.DataDir, "activity.log");
            if (!File.Exists(f)) { Cli.Out(I18n.T("기록이 없습니다.")); return 0; }
            foreach (var l in File.ReadAllLines(f).Reverse().Take(n).Reverse()) Console.WriteLine(l.Replace('\t', ' '));
            return 0;
        }
    }
}
