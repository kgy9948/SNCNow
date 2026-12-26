// 시작과 명령줄 (리눅스). 명령의 뜻 · 옵션은 Windows 판과 같고, 대부분 ../src/Server/ServerCli.cs · ../src/Client/ClientCli.cs 그대로
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Security.Cryptography;
using NowKit;
using NowNet;
using NowNet.Ssh;
using SncClient;

namespace SNCNow
{
    internal static partial class Program
    {
        static readonly string[] ServerVerbs = { "serve", "background", "status", "user", "users", "mount", "folder", "set", "autostart", "nowlink", "link", "fingerprint", "keys", "log", "links", "link-list", "upnp", "firewall", "selftest" };
        static readonly string[] ClientVerbs = { "ls", "dir", "list", "get", "download", "put", "upload", "rm", "del", "delete", "mkdir", "mv", "rename", "sites", "site", "discover", "find", "trust" };

        [STAThread]
        static int Main(string[] args)
        {
            var meta = new AppMeta
            {
                Name = "SyncPier", OldNames = new[] { "SNCNow" }, Repo = "kgy9948/SyncPier", Brand = System.Drawing.Color.FromArgb(0x1F, 0x5B, 0xD8), BrandDark = System.Drawing.Color.FromArgb(0x69, 0x93, 0xEA), DescKo = "파일 서버와 파일 전송을 한 앱에서", DescEn = "File server and file transfer in one app",
                UpdateKo = "설치하는 동안 서버가 잠깐 멈추고 접속한 기기의 전송이 끊깁니다. 내가 보내고 받는 파일이 있으면 모두 끝난 뒤에 설치합니다. 사용자 · 공유 폴더 · 저장한 사이트는 그대로입니다.", UpdateEn = "The server pauses briefly while this installs, and devices connected to it are cut off. If you are sending or receiving files, it waits until they finish. Users, shared folders and saved sites are kept.",
                Categories = "Network;FileTransfer;", CanAutostart = false, Boot = () => (BootScene.Light, BootScene.Dark, BootScene.Ms, BootScene.Parts),
            };
            Transport.Log = Kit.Log; return NowApp.Run(args, meta, () => { Prepare(); return new MainWindow(); }, Run, Help);
        }
        static void Prepare() { Roles.Load(); Hub.Config = ServerConfig.Load(); Sites.Load(); }
        static int RoleOff(bool server) { Cli.Err(server ? Roles.ServerOff : Roles.ClientOff); return 1; }

        static int? Run(string cmd, List<string> a)
        {
            Prepare(); Trust.Ask = CliTrust; try
            {
                if (cmd == "server")
                {
                    if (a.Count == 0) return Roles.Server ? Status() : RoleOff(true); cmd = a[0].ToLowerInvariant(); a.RemoveAt(0); if (cmd == "start-over") { if (!ServerConfig.Damaged) { Cli.Out("설정 파일은 멀쩡합니다. 아무것도 하지 않았습니다."); return 0; } if (!Cli.Confirm("깨진 설정은 .broken 으로 남겨 두고 새로 시작할까요? 사용자를 다시 만들어야 합니다.")) return 1; ServerConfig.StartOver(); Cli.Out("새로 시작했습니다."); return 0; } if (cmd is "on" or "off") return Roles.Server ? Power(cmd == "on") : RoleOff(true); if (!ServerVerbs.Contains(cmd) && cmd is not ("lab" or "labs")) { Cli.Err(I18n.F("알 수 없는 명령: {0}", "server " + cmd)); return 2; }
                }
                if (ServerVerbs.Contains(cmd) && !Roles.Server) return cmd == "background" ? 0 : RoleOff(true); if (ClientVerbs.Contains(cmd) && !Roles.Client) return RoleOff(false);
                switch (cmd)
                {
                    case "serve": return Serve(a); case "background": return Background.Run(); case "status": return Status(); case "user": case "users": return UserCmd(a); case "mount": case "folder": return MountCmd(a);
                    case "set": { int r = SetCmd(a); if (r == 0 && a.Count > 1 && a[0].EndsWith("-port") && int.TryParse(a[1], out int p) && Sys.LowPort(p)) { Cli.Err(I18n.F("{0} 번 포트는 관리자만 열 수 있습니다. 열려면 이 명령을 직접 실행하세요:", p)); Cli.Err("  " + Sys.LowCommand(p)); } return r; }
                    case "nowlink": case "link": return LinkCmd(a); case "fingerprint": case "keys": return Fingerprints(); case "log": return LogCmd(a); case "links": case "link-list": return LinksCmd(a); case "upnp": return UpnpCmd(a); case "selftest": return SelfTest(); case "autostart": return AutoCmd(a); case "firewall": return FirewallCmd();
                    case "ls": case "dir": case "list": return Ls(a); case "get": case "download": return Get(a); case "put": case "upload": return Put(a); case "rm": case "del": case "delete": return Rm(a); case "mkdir": return Mk(a); case "mv": case "rename": return Mv(a);
                    case "sites": case "site": { bool save = a.Contains("--save-password"); int r = SiteCmd(a); if (r == 0 && save) Cli.Out(I18n.T(ProtectedData.InFile ? "이 데스크톱에는 쓸 수 있는 열쇠고리가 없어, 비밀번호를 푸는 열쇠를 나만 읽을 수 있는 파일에 두었습니다." : "비밀번호를 푸는 열쇠는 데스크톱의 열쇠고리에 있습니다.")); return r; }
                    case "discover": case "find": return DiscoverCmd(); case "trust": return TrustCmd(a); case "lab": case "labs": return LabCmd(a); case "role": case "roles": return RoleCmd(a);
                    case "smb": Cli.Err("리눅스판은 Windows 공유(SMB)를 관리하지 않습니다. 파일 관리자의 '공유' 나 Samba 를 쓰세요."); return 1; default: return null;
                }
            }
            catch (Exception ex) when (ex is not OperationCanceledException) { Cli.ProgressEnd(); Cli.Err(ex is RemoteException ? ex.Message : ex.GetBaseException() is System.Net.Sockets.SocketException ? Remotes.Friendly(ex) : ex.GetBaseException().Message); return 1; }
        }
        static int Power(bool on) { Hub.Config.On = on; Hub.Config.Save(); Cli.Out(I18n.T("서버") + ": " + OnOff(on) + (on && !LocalLink.Up ? "   (" + I18n.T("창이 켜져 있으면 바로, 아니면 열 때 켜집니다. 이 터미널에서 켜려면 syncpier server serve, 늘 켜 두려면 syncpier server autostart on") + ")" : "")); return 0; }
        static int FirewallCmd() { var f = Sys.Firewall(Hub.Config); if (Cli.Json) { Cli.JsonOut(MiniJson.O("ok", f == null, "firewall", f?.name, "command", f?.cmd)); return f == null ? 0 : 1; } if (f == null) { Cli.Out("막고 있는 방화벽(ufw · firewalld)을 찾지 못했습니다."); return 0; } Cli.Out(I18n.F("{0} 방화벽이 켜져 있습니다. 다른 기기가 접속하지 못하면 이 명령을 직접 실행하세요:", f.Value.name)); Console.WriteLine("  " + f.Value.cmd); return 1; }
        static int AutoCmd(List<string> a)
        {
            string s = a.FirstOrDefault()?.ToLowerInvariant() ?? "status"; if (s is "on" or "off" or "service" or "login")
            {
                string m = s == "on" ? Service.Has ? "service" : "login" : s; if (m == "service" && !Hub.Config.On) { Hub.Config.On = true; Hub.Config.Save(); } if (!Service.Set(m, out var err)) { Cli.Err(err ?? "바꾸지 못했습니다."); return 1; }
            }
            else if (s != "status") { Cli.Err("server autostart status | on | off | service | login"); return 2; }
            string now = Service.Mode; if (Cli.Json) { Cli.JsonOut(MiniJson.O("mode", now, "systemd", Service.Has, "linger", Service.Lingers)); return now == "off" ? 1 : 0; } Cli.Out(I18n.T(now == "service" ? "켜짐: 내 계정의 systemd 서비스 (syncpier.service)" : now == "login" ? "켜짐: 로그인하면 창을 숨긴 채" : "꺼짐")); if (now == "service" && !Service.Lingers) { Cli.Out("로그인하기 전에도 돌게 하려면 이 명령을 직접 실행하세요:"); Console.WriteLine("  " + Service.Linger); } return now == "off" ? 1 : 0;
        }
        static int RoleCmd(List<string> a)
        {
            string r = a.FirstOrDefault()?.ToLowerInvariant(); if (r != null) { if (r is not ("client" or "server" or "both")) { Cli.Err("role client | server | both"); return 2; } Roles.Asked(); Roles.Switch(r != "client", r != "server", false, out var err); if (err != null) Cli.Err(err); }
            if (Cli.Json) Cli.JsonOut(MiniJson.O("role", Roles.Name, "server", Roles.Server, "client", Roles.Client)); else Cli.Out(I18n.T("쓰는 기능") + ": " + I18n.T(Roles.Label(Roles.Name))); return 0;
        }
        static int LabCmd(List<string> a)
        {
            string s = a.FirstOrDefault()?.ToLowerInvariant() ?? "list"; if (s is "on" or "off" && a.Count > 1) { var it = Labs.Find(a[1]); if (it == null) { Cli.Err(I18n.F("없는 이름: {0}", a[1])); return 1; } if (s == "on" && it.Confirm != null && !Cli.Confirm(I18n.T(it.Confirm))) return 1; Labs.Turn(it, s == "on"); Cli.Out(it.Key + " = " + OnOff(s == "on")); return 0; }
            if (s == "revert-all") { Labs.RevertAll(); Cli.Out("실험실을 모두 되돌렸습니다."); return 0; } if (s is not ("list" or "ls")) { Cli.Err("lab list | lab on|off <name> | lab revert-all"); return 2; }
            if (Cli.Json) { Cli.JsonOut(Labs.All.Select(x => (object)MiniJson.O("name", x.Key, "on", Labs.On(x.Key), "title", I18n.T(x.Name))).ToList()); return 0; } Cli.Table(new[] { "이름", "상태", "내용" }, Labs.All.Select(x => (IList<string>)new[] { x.Key, OnOff(Labs.On(x.Key)), I18n.T(x.Name) })); return 0;
        }

        static void Help()
        {
            void H(string c, string d) => Cli.Out("  " + c.PadRight(52) + (c.Length >= 52 && d.Length > 0 ? "\n" + new string(' ', 54) : "") + I18n.T(d)); Cli.Out("SyncPier " + Kit.Version + " — " + I18n.T("파일 서버와 파일 전송을 한 앱에서")); Cli.Out("");
            Cli.Out(I18n.T("파일 전송") + ": syncpier <" + I18n.T("명령") + "> <" + I18n.T("주소 또는 사이트 이름") + "> …"); H("ls <target> [path]", "원격 폴더 목록"); H("get <target> <remote-path>… [--to DIR]", "받기 (폴더는 통째로)"); H("put <target> <local-path>… [--to PATH]", "올리기 (폴더는 통째로)"); H("rm <target> <path>… | mkdir <target> <path>", "지우기 · 폴더 만들기"); H("mv <target> <from> <to>", "이름 바꾸기 · 옮기기"); H("sites [list] | add <name> <url> [--save-password]", "저장한 사이트"); H("discover", "같은 네트워크의 SyncPier · ServerNow 찾기"); H("trust list | trust del <key>", "기억한 서버 키 · 인증서");
            Cli.Out("  target = sftp://user@host[:port][/path] | ftp:// | ftpes:// | ftps:// | dav:// | davs:// | now://host | " + I18n.T("사이트 이름") + " | this-pc"); Cli.Out("  --password P (" + I18n.T("또는 환경 변수") + " SYNCPIER_PASSWORD)  --key FILE (SFTP)  --parallel N  --overwrite | --resume | --skip | --newer"); Cli.Out("");
            Cli.Out(I18n.T("서버") + ": syncpier server <" + I18n.T("명령") + ">"); H("server on | off", "서버 켜기 · 끄기 (창이 켜져 있으면 바로 적용)"); H("server serve", "설정대로 서버를 켜고 이 창에서 실행 (Ctrl+C 로 끝)"); H("server autostart on | off | status", "창 없이 늘 켜 두기 (내 계정의 systemd 서비스, 없으면 로그인할 때)"); H("server status", "프로토콜 · 포트 · 사용자 · 주소"); H("server user list | add <name> [--password P] [--path DIR] [--write]", ""); H("server user del|passwd|enable|disable <name>", ""); H("server user expire <name> <yyyy-MM-dd|never>", "사용 기한 (그날까지 로그인 가능)"); H("server user key <name> list|add <file.pub>|del <n>", "SFTP 공개 키 로그인"); H("server mount add <user> <path> [--name N] [--write]", "사용자에게 폴더 공유"); H("server mount del <user> <name>", ""); H("server set <key> <value>", "sftp ftp dav now web · …-port · lan-only · discovery · recycle · allow-ips · deny-ips"); H("server firewall", "방화벽을 여는 명령 보기 (실행하지는 않음)"); H("server fingerprint | log [-n N]", "서버 키 지문 · 활동 기록"); H("server links | upnp status | on | off", "공유 링크 · 공유기 포트"); H("role client | server | both", "쓸 기능"); H("lab list | on | off <name>", "실험실");
        }
    }
}
