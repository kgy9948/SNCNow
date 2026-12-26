// SNCNow: 파일 서버(옛 ServerNow) + 파일 전송(옛 ClientNow) 을 한 창 · 한 알림 아이콘 · 한 명령줄로
using System;
using System.Collections.Generic;
using System.Drawing;
using System.IO;
using System.Linq;
using System.Windows.Forms;
using NowKit;
using NowNet;
using NowNet.Ssh;
using SncClient;

namespace SNCNow
{
    internal static partial class Program
    {
        static bool IsUrl(string a) => a.Contains("://") || a.StartsWith("\\\\");

        [STAThread]
        static int Main(string[] args)
        {
            SimSys.Begin();
            Kit.Meta = new AppMeta
            {
                Name = "SyncPier", OldNames = new[] { "SNCNow" }, Repo = "kgy9948/SyncPier", Brand = Color.FromArgb(0x1F, 0x5B, 0xD8), BrandDark = Color.FromArgb(0x69, 0x93, 0xEA),
                DescKo = "파일 서버와 파일 전송을 한 앱에서", DescEn = "File server and file transfer in one app",
                UpdateKo = "설치하는 동안 서버가 잠깐 멈추고 접속한 기기의 전송이 끊깁니다. 내가 보내고 받는 파일이 있으면 모두 끝난 뒤에 설치합니다. 사용자 · 공유 폴더 · 저장한 사이트는 그대로입니다.",
                UpdateEn = "The server pauses briefly while this installs, and devices connected to it are cut off. If you are sending or receiving files, it waits until they finish. Users, shared folders and saved sites are kept.",
                NeedsAdmin = false, ExtraThemes = true, Cli = true, TrayArg = "--autostart normal", Auto = Sys.Auto,
            };
            Transport.Log = Kit.Log;
            if (Updater.HandleApplyUpdate(args)) return 0;
            if (AutoStart.Handle(args, out int ac)) return ac;
            Roles.Load(!(args.Length > 0 && (args[0] == "--admin" || args[0] == "--unregister" || args[0].StartsWith("--shot") || args[0] == "version" || args[0] == "help")));
            RoleTexts();
            string a0 = args.Length > 0 ? args[0] : "";
            if (args.Length >= 2 && a0 == "--shot-firstrun") { MainForm.Demo(); Setup.Demo = true; FirstRun.Shot(args[1], args.Contains("--en"), Setup.Steps); return 0; }
            if (args.Length >= 2 && a0 == "--shot") { DevShot.Run(args, () => { MainForm.Demo(); return new MainForm(); }); return 0; }
            if (a0 == "--demo") { MainForm.Demo(); Instance.First(""); Kit.RunGui(() => new MainForm()); return 0; }   // 예시 화면 (서버를 켜지 않음)
            if (a0 == "--unregister") { Unregister(); return 0; }
            if (a0 == "--admin") { _admin = true; Cli.Begin(); return Admin.Serve(() => CliMain(args.Skip(1).ToArray())); }
            if (a0 == "--help" || a0 == "-h" || a0 == "/?") return CliMain(new[] { "help" });
            if (a0.Length > 0 && !a0.StartsWith("--") && !IsUrl(a0)) return CliMain(args);

            var auto = AutoStart.Begin(args);
            if (auto?.Boot == true) return Background.Run();   // 로그인하기 전: 화면 없이 서버만
            bool old = auto == null && args.Contains("--tray"), tray = old || auto != null && !auto.Window;
            // 서버 기능을 껐는데 자동 실행이 남아 있었으면 (끄는 도중 꺼졌거나 관리자 확인을 취소한 경우): 치울 수 있으면 치우고 조용히 끝
            if ((old || auto != null) && !Roles.Server) { Roles.Finish(false, out _); return 0; }
            // 로그온 자동 실행(알림 방식): UAC 를 취소하면 오류 창 없이 조용히 끝
            if (old && !Sys.Elevated) { Kit.RelaunchElevated(string.Join(" ", args)); return 0; }
            if (auto != null && AutoStart.Gate(args, auto, false)) return 0;
            if (auto == null && !old) AutoStart.Handover();   // 로그인 전에 도는 복사본보다 새 버전을 열었으면 그것도 새 버전으로
            string url = args.FirstOrDefault(IsUrl);
            int pi = Array.IndexOf(args, "--page"); string page = pi >= 0 && pi + 1 < args.Length ? args[pi + 1] : null;
            if (args.Contains("--first-run")) Kit.Set(FirstRun.DoneKey, false);   // 처음 설정 다시 (시험 · 지원용)
            if (!Instance.First(url != null ? "url:" + url : page != null ? "page:" + page : tray ? "tray" : "")) return 0;
            Hub.Config = ServerConfig.Load(); Sites.Load();
            try { if (Roles.Server && Hub.Config.On) Sys.EnsureFirewall(); } catch (Exception ex) { Kit.Log("방화벽 규칙 실패: " + ex.Message); }
            Background.Follow();   // 로그인 전에 켜진 서버가 있으면 거기에 붙음 (두 번 켜지 않음)
            Servers.Apply();
            MainForm.StartInTray = tray; MainForm.StartUrl = url; MainForm.StartPage = page;
            Kit.RunGui(() => new MainForm());
            Background.Unfollow(); Servers.StopAll();
            return Kit.ExitCode;
        }

        /// <summary>제거할 때: 자동 실행 · 방화벽 규칙 · 실험실이 바꾼 Windows 설정 · 공유기에 연 포트를 원래대로 (설정 · 사이트 · 사용자는 data 에 남김)</summary>
        static void Unregister()
        {
            AutoStart.RemoveRun();
            // 작업 스케줄러 · 방화벽 · 시스템 값은 관리자 권한이 필요 → 있으면 올려서 다시 (끝날 때까지 기다림)
            if (!Sys.Elevated && (AutoStart.NeedsAdminToRemove || Sys.FirewallRuleExists() || NowLabs.SysBackup.Any)) { Admin.Run("unregister", out _); return; }
            try { if (NowLabs.SysBackup.Any) foreach (var e in Labs.RevertAll()) Kit.Log("제거: 실험실 되돌리기 실패 — " + e); } catch { }
            AutoStart.RemoveAll();
            try { Sys.RemoveFirewall(); } catch { }
            try { Upnp.RemoveAll(); } catch { }
        }

        // ═══════════ CLI ═══════════
        static readonly string[] ServerVerbs = { "serve", "status", "user", "users", "mount", "folder", "set", "smb", "autostart", "nowlink", "link", "fingerprint", "keys", "log", "links", "link-list", "upnp", "selftest", "firewall" };
        static readonly string[] ClientVerbs = { "ls", "dir", "list", "get", "download", "put", "upload", "rm", "del", "delete", "mkdir", "mv", "rename", "sites", "site", "discover", "find", "trust" };
        static bool _admin;   // 창이 관리자 권한으로 부른 명령

        /// <summary>꺼 둔 기능의 명령: 쉬운 말로 알리고 켜는 방법까지</summary>
        static int RoleOff(bool server)
        {
            if (Cli.Json) Cli.JsonOut(MiniJson.O("ok", false, "error", server ? "server-disabled" : "client-disabled", "role", Roles.Name, "message", I18n.T(server ? Roles.ServerOff : Roles.ClientOff), "fix", "syncpier role both"));
            else Cli.Err(server ? Roles.ServerOff : Roles.ClientOff);
            return 1;
        }

        /// <summary>업데이트 안내 문구를 쓰는 기능에 맞춤</summary>
        internal static void RoleTexts()
        {
            Kit.Meta.UpdateKo = Roles.Name == "client" ? "보내고 받는 파일이 있으면 모두 끝난 뒤에 설치합니다. 저장한 사이트와 기억한 서버는 그대로입니다."
                : Roles.Name == "server" ? "설치하는 동안 서버가 잠깐 멈추고 접속한 기기의 전송이 끊깁니다. 사용자 · 공유 폴더 · 포트는 그대로입니다."
                : "설치하는 동안 서버가 잠깐 멈추고 접속한 기기의 전송이 끊깁니다. 내가 보내고 받는 파일이 있으면 모두 끝난 뒤에 설치합니다. 사용자 · 공유 폴더 · 저장한 사이트는 그대로입니다.";
            Kit.Meta.UpdateEn = Roles.Name == "client" ? "If you are sending or receiving files, it waits until they finish. Saved sites and remembered servers are kept."
                : Roles.Name == "server" ? "The server pauses briefly while this installs, and devices connected to it are cut off. Users, shared folders and ports are kept."
                : "The server pauses briefly while this installs, and devices connected to it are cut off. If you are sending or receiving files, it waits until they finish. Users, shared folders and saved sites are kept.";
        }

        /// <summary>role [client|server|both]: 이 PC 에서 쓸 기능 보기 · 바꾸기</summary>
        static int RoleCmd(List<string> a)
        {
            string want = a.Count > 0 ? a[0].ToLowerInvariant() : null;
            if (want != null && want != "client" && want != "server" && want != "both") { Cli.Err("role client | server | both"); return 2; }
            string err = null;
            if (want != null && (want != Roles.Name || Roles.Pending))
            {
                bool s = want != "client", c = want != "server";
                if (Roles.Server && !s && LocalLink.Up && !Cli.Confirm("서버가 켜져 있습니다. 접속한 기기는 끊깁니다. 서버 기능을 끌까요?")) { Cli.Err("바꾸지 않았습니다."); return 1; }
                Roles.Switch(s, c, false, out err);
            }
            if (want != null) Roles.Asked();   // 명령줄로 골랐으면 처음 켤 때 다시 묻지 않음
            var left = Roles.Left();
            if (Cli.Json) { Cli.JsonOut(MiniJson.O("role", Roles.Name, "server", Roles.Server, "client", Roles.Client, "pending", left)); return 0; }
            Cli.Out(I18n.T("쓰는 기능") + ": " + I18n.T(Roles.Label(Roles.Name)));
            if (want == null) Cli.Out("  syncpier role client | server | both");
            if (left.Count > 0) Cli.Out(I18n.F(Roles.Server ? "전에 쓰던 것 중 관리자 권한이 필요해 되돌리지 못한 것: {0}. 관리자 터미널에서 같은 명령을 한 번 더 실행하거나 SyncPier 창을 여세요." : "관리자 권한이 필요해 아직 남은 것: {0}. 관리자 터미널에서 같은 명령을 한 번 더 실행하거나 SyncPier 창을 여세요.",
                string.Join(", ", left.Select(x => I18n.T(x == "firewall" ? "방화벽 규칙" : "자동 실행")))));
            else if (err != null) Cli.Err(err);
            return 0;
        }

        static int CliMain(string[] argv)
        {
            Cli.Begin(); I18n.Init(Kit.Get("lang", "auto"));
            var a = Cli.Parse(argv);
            string cmd = a.Count > 0 ? a[0].ToLowerInvariant() : "help"; if (a.Count > 0) a.RemoveAt(0);
            Hub.Config = ServerConfig.Load(); Sites.Load();
            Trust.Ask = CliTrust;
            try
            {
                if (cmd == "server")
                {
                    if (a.Count == 0) return Roles.Server ? Status() : RoleOff(true);
                    cmd = a[0].ToLowerInvariant(); a.RemoveAt(0);
                    if ((cmd == "on" || cmd == "off") && !Roles.Server) return RoleOff(true);
                    if (cmd == "on" || cmd == "off") return Power(cmd == "on");
                    if (cmd == "start-over") { if (!ServerConfig.Damaged) { Cli.Out(I18n.T("설정 파일은 멀쩡합니다. 아무것도 하지 않았습니다.")); return 0; } if (!Cli.Confirm("깨진 설정은 .broken 으로 남겨 두고 새로 시작할까요? 사용자를 다시 만들어야 합니다.")) return 1; ServerConfig.StartOver(); Cli.Out(I18n.T("새로 시작했습니다.")); return 0; }
                    if (!ServerVerbs.Contains(cmd) && !new[] { "lab", "labs", "version", "help" }.Contains(cmd)) { Cli.Err(I18n.F("알 수 없는 명령: {0}", "server " + cmd)); Help(); return 2; }
                }
                if (ServerVerbs.Contains(cmd)) return Roles.Server || _admin ? ServerCmd(cmd, a) : RoleOff(true);
                if (ClientVerbs.Contains(cmd) && !Roles.Client) return RoleOff(false);
                switch (cmd)
                {
                    case "ls": case "dir": case "list": return Ls(a);
                    case "get": case "download": return Get(a);
                    case "put": case "upload": return Put(a);
                    case "rm": case "del": case "delete": return Rm(a);
                    case "mkdir": return Mk(a);
                    case "mv": case "rename": return Mv(a);
                    case "sites": case "site": return SiteCmd(a);
                    case "discover": case "find": return DiscoverCmd();
                    case "trust": return TrustCmd(a);
                    case "lab": case "labs": return LabCmd(a);
                    case "import": return ImportCmd(a);
                    case "role": case "roles": return RoleCmd(a);
                    case "role-system": return !Sys.Elevated && !Cli.NeedAdmin() ? 1 : Roles.RunSystem(a.Count > 0 && a[0] == "on", a.Contains("--task"), a.Contains("--firewall")) ? 0 : 1;
                    case "unregister" when _admin: Unregister(); return 0;
                    case "stop-old": return !Cli.NeedAdmin() ? 1 : OldApps.StopNow(Cli.Flag(a, "--no-autostart"));
                    case "network-private": if (!Cli.NeedAdmin()) return 1; if (Sys.SetPrivate(out var pe)) return 0; Cli.Err(pe); return 1;
                    case "version": Cli.Out("SyncPier " + Kit.Version); return 0;
                    case "help": Help(); return 0;
                    default: Cli.Err(I18n.F("알 수 없는 명령: {0}", cmd)); Help(); return 2;
                }
            }
            catch (Exception ex) { Cli.ProgressEnd(); Cli.Err(ex is RemoteException ? ex.Message : ex.GetBaseException() is System.Net.Sockets.SocketException ? Remotes.Friendly(ex) : ex.GetBaseException().Message); return 1; }
        }

        static int ServerCmd(string cmd, List<string> a)
        {
            switch (cmd)
            {
                case "serve": return Serve(a);
                case "status": return Status();
                case "user": case "users": return UserCmd(a);
                case "mount": case "folder": return MountCmd(a);
                case "set": return SetCmd(a);
                case "smb": return SmbCmd(a);
                case "autostart": return AutoCmd(a);
                case "nowlink": case "link": return LinkCmd(a);
                case "fingerprint": case "keys": return Fingerprints();
                case "log": return LogCmd(a);
                case "links": case "link-list": return LinksCmd(a);
                case "upnp": return UpnpCmd(a);
                case "firewall": return FirewallCmd(a);
                default: return SelfTest();
            }
        }

        static int Power(bool on)
        {
            Hub.Config.On = on; Hub.Config.Save();
            Cli.Out(I18n.T("서버") + ": " + OnOff(on) + (on && !LocalLink.Up ? "   (" + I18n.T("SyncPier 창이 켜져 있으면 바로, 아니면 열 때 켜집니다. 이 창에서 켜려면 SyncPier server serve") + ")" : ""));
            return 0;
        }

        static int FirewallCmd(List<string> a)
        {
            string sub = a.Count > 0 ? a[0].ToLowerInvariant() : "status";
            if (sub == "status") { bool ok = Sys.FirewallOk; if (Cli.Json) Cli.JsonOut(MiniJson.O("ok", ok)); else Cli.Out(I18n.T("방화벽 규칙") + ": " + I18n.T(ok ? "있음" : "없음")); return ok ? 0 : 1; }
            if (sub != "on" && sub != "off") { Cli.Err("firewall status | on | off"); return 2; }
            if (!Cli.NeedAdmin()) return 1;
            if (sub == "off") { Sys.RemoveFirewall(); Cli.Out(I18n.T("방화벽 규칙") + ": " + I18n.T("없음")); return 0; }
            if (!Sys.AllowFirewall(out var err)) { Cli.Err(err); return 1; }
            Cli.Out(I18n.T("방화벽 규칙") + ": " + I18n.T("있음")); return 0;
        }

        /// <summary>옛 ServerNow · ClientNow 설정을 복사해 옴 (옛 파일은 그대로)</summary>
        static int ImportCmd(List<string> a)
        {
            string so = Cli.Opt(a, "--server"), co = Cli.Opt(a, "--client"); bool only = so != null || co != null;
            string sd = only ? OldApps.Resolve(so, "server.json") : OldApps.ServerDir, cd = only ? OldApps.Resolve(co, "sites.json") ?? OldApps.Resolve(co, "settings.json") : OldApps.ClientDir;
            if ((so != null && sd == null) || (co != null && cd == null) || (sd == null && cd == null)) { Cli.Err(I18n.T("가져올 ServerNow · ClientNow 설정을 찾지 못했습니다.")); return 1; }
            var p = OldApps.Look(sd, cd);
            if (sd != null) Cli.Out("ServerNow: " + sd + " — " + I18n.F("사용자 {0}명 · 폴더 {1}개", p.Users, p.Folders));
            if (cd != null) Cli.Out("ClientNow: " + cd + " — " + I18n.F("사이트 {0}개", p.Sites));
            if (sd != null && Hub.Config.Users.Count > 0 && !Cli.Confirm("지금 SyncPier 의 사용자 · 서버 설정을 ServerNow 것으로 바꿀까요?")) return 1;
            if (sd != null) OldApps.ImportServer(sd);
            if (cd != null) OldApps.ImportClient(cd, sd != null);
            Cli.Out(I18n.T("가져왔습니다. 옛 앱의 파일은 그대로 두었습니다."));
            if (Roles.Ask && Hub.Config.Users.Count + Sites.All.Count > 0)
            {
                Roles.Fit(sd != null, cd != null);   // 처음 쓰는 PC: 쓰던 앱에 맞춤
                Cli.Out(I18n.F("쓰던 앱에 맞춰 정했습니다 — 쓰는 기능: {0}. 바꾸려면: syncpier role client | server | both", I18n.T(Roles.Label(Roles.Name))));
            }
            else { if (sd != null && !Roles.Server) Cli.Out(Roles.ServerOff); if (cd != null && !Roles.Client) Cli.Out(Roles.ClientOff); }
            if (Roles.Server && Hub.Config.On && !LocalLink.Up) foreach (var b in OldApps.Busy(Hub.Config)) Cli.Err(I18n.F("{0} 포트 {1} 을(를) 다른 프로그램이 쓰고 있습니다.", b.name, b.port));
            return 0;
        }

        static int LabCmd(List<string> a)
        {
            string sub = a.Count > 0 ? a[0].ToLowerInvariant() : "list"; if (a.Count > 0) a.RemoveAt(0);
            if (sub == "list" || sub == "ls")
            {
                if (Cli.Json) { Cli.JsonOut(Labs.All.Select(x => (object)MiniJson.O("name", x.Key, "on", Labs.On(x.Key), "system", x.Sys, "title", I18n.T(x.Name))).ToList()); return 0; }
                Cli.Out(I18n.T("실험 기능은 불안정하거나 예고 없이 바뀌거나 빠질 수 있습니다. 문제가 생기면 끄세요."));
                Cli.Table(new[] { I18n.T("이름"), I18n.T("상태"), I18n.T("내용") }, Labs.All.Select(x => (IList<string>)new[] { x.Key, OnOff(Labs.On(x.Key)), I18n.T(x.Name) }));
                return 0;
            }
            if ((sub == "on" || sub == "off") && a.Count > 0)
            {
                var it = Labs.Find(a[0]);
                if (it == null) { Cli.Err(I18n.F("없는 이름: {0}", a[0])); return 1; }
                if (it.Sys && !Cli.NeedAdmin()) return 1;
                if (sub == "on" && it.Warn != null) { Cli.Out(I18n.T(it.Warn)); if (!Cli.Confirm("이해했고 켭니다")) return 1; }
                if (sub == "on" && it.Confirm != null && !Cli.Confirm(I18n.T(it.Confirm))) return 1;
                var err = Labs.Turn(it, sub == "on");
                if (err != null) { Cli.Err(I18n.T(err)); return 1; }
                Cli.Out(it.Key + " = " + OnOff(sub == "on") + (it.Sys ? "" : "  (" + I18n.T("실행 중인 SyncPier 는 다시 시작하면 따릅니다") + ")"));
                return 0;
            }
            if (sub == "revert-all" || sub == "reset")
            {
                if (NowLabs.SysBackup.Any && !Cli.NeedAdmin()) return 1;
                var errs = Labs.RevertAll();
                foreach (var e in errs) Cli.Err(e);
                if (errs.Count == 0) Cli.Out(I18n.T("실험실을 모두 되돌렸습니다."));
                return errs.Count == 0 ? 0 : 1;
            }
            Cli.Err("lab list | lab on|off <name> | lab revert-all"); return 2;
        }


        static void Help()
        {
            void H(string c, string d) => Cli.Out("  " + c.PadRight(52) + (c.Length >= 52 && d.Length > 0 ? "\n" + new string(' ', 54) : "") + I18n.T(d));
            Cli.Out("SyncPier " + Kit.Version + " — " + I18n.T("파일 서버와 파일 전송을 한 앱에서"));
            Cli.Out("");
            if (!Roles.Client) Cli.Out(Roles.ClientOff);
            else {
            Cli.Out(I18n.T("파일 전송") + ": SyncPier <" + I18n.T("명령") + "> <" + I18n.T("주소 또는 사이트 이름") + "> …");
            H("ls <target> [path]", "원격 폴더 목록");
            H("get <target> <remote-path>… [--to DIR]", "받기 (폴더는 통째로)");
            H("put <target> <local-path>… [--to PATH]", "올리기 (폴더는 통째로)");
            H("rm <target> <path>… | mkdir <target> <path>", "지우기 · 폴더 만들기");
            H("mv <target> <from> <to>", "이름 바꾸기 · 옮기기");
            H("sites [list] | add <name> <url> [--save-password]", "저장한 사이트");
            H("sites del <name> | import <nowlink.json> | has-local", "지우기 · NowLink 가져오기 · 이 PC 서버가 있는지");
            H("discover", "같은 네트워크의 SyncPier · ServerNow 찾기");
            H("trust list | trust del <key>", "기억한 서버 키 · 인증서");
            Cli.Out("  target = sftp://user@host[:port][/path] | ftp:// | ftpes:// | ftps:// | dav:// | davs:// | now://host | \\\\host\\share | " + I18n.T("사이트 이름") + " | \"" + I18n.T("이 PC") + "\" (this-pc)");
            Cli.Out("  --password P (" + I18n.T("또는 환경 변수") + " SNCNOW_PASSWORD)  --key FILE (SFTP)  --parallel N  --overwrite | --resume | --skip | --newer");
            }
            Cli.Out("");
            if (!Roles.Server) Cli.Out(Roles.ServerOff);
            else {
            Cli.Out(I18n.T("서버") + ": SyncPier server <" + I18n.T("명령") + ">   (" + I18n.T("'server' 는 빼도 됨") + ")");
            H("server on | off", "서버 켜기 · 끄기 (창이 켜져 있으면 바로 적용)");
            H("server serve", "설정대로 서버를 켜고 이 창에서 실행 (Ctrl+C 로 끝)");
            H("server status", "프로토콜 · 포트 · 사용자 · 주소");
            H("server user list | add <name> [--password P] [--path DIR] [--write]", "");
            H("server user del|passwd|enable|disable <name>", "");
            H("server user expire <name> <yyyy-MM-dd|never>", "사용 기한 (그날까지 로그인 가능)");
            H("server user key <name> list|add <file.pub>|del <n>", "SFTP 공개 키 로그인");
            H("server mount add <user> <path> [--name N] [--write]", "사용자에게 폴더 공유");
            H("server mount del <user> <name>", "");
            H("server set sftp|ftp|dav|now|web on|off", "프로토콜 켜기 · 끄기");
            H("server set sftp-port|ftp-port|dav-port|now-port|web-port <n>", "포트");
            H("server set pasv-min|pasv-max <n> | name <text>", "");
            H("server set discovery|lan-only|ftp-tls-required|dav-tls|web-tls on|off", "");
            H("server set admin-password <pw> | admin-off x", "웹 (탐색기 · 관리)");
            H("server set recycle on|off | allow-ips \"…\" | deny-ips \"…\"", "휴지통 · IP 허용 · 차단 (빈 값 \"\" = 없음)");
            H("server links [list] | del <id> | clear", "웹 공유 링크");
            H("server upnp status | scan | on | off | ports sftp,now,web,dav", "UPnP 로 공유기 포트 열기 (인터넷에 노출, 기본 꺼짐)");
            H("server smb list | add <name> <path> [--user U] [--write] | del <name>", "Windows 파일 공유 (관리자)");
            H("server " + AutoStart.CliHelp, "Windows 와 함께 켜기: normal = 로그인하면 조용히, admin-uac = 관리자 확인 창을 보고, boot = 로그인하기 전에 서버만 (정할 때 한 번 확인)");
            H("server firewall status | on | off", "Windows 방화벽 허용 (관리자)");
            H("server nowlink pair [--user U] | unpair | status", "이 PC 에 따로 설치한 ClientNow 를 비밀번호 없이 연결");
            H("server fingerprint | log [-n 50] | selftest", "지문 · 최근 활동 · 암호 구현 점검");
            }
            Cli.Out("");
            H("import [--server DIR] [--client DIR]", "옛 ServerNow · ClientNow 설정 복사해 오기");
            H("lab list | lab on|off <name> | lab revert-all", "실험실 (불안정할 수 있음)");
            H("role [client | server | both]", "이 PC 에서 쓸 기능 보기 · 고르기 (설정은 지우지 않음)");
            H("version | help", "");
            Cli.Out(I18n.T("공통 옵션") + ": --json  -q  -y (" + I18n.T("처음 보는 서버 키를 묻지 않고 받아들임") + ")");
        }
    }
}
