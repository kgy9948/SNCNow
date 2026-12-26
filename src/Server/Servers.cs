// 프로토콜별 서버를 설정대로 켜고 끔
using System;
using System.Collections.Generic;
using System.Linq;
using NowKit;

namespace NowNet
{
    public static class Servers
    {
        public static readonly SshServer Ssh = new SshServer();
        public static readonly FtpServer Ftp = new FtpServer();
        public static readonly DavServer Dav = new DavServer();
        public static readonly NowServer Now = new NowServer();
        public static readonly WebServer Web = new WebServer();
        public static IEnumerable<IListener> All => new IListener[] { Ssh, Ftp, Dav, Now, Web };
        public static event Action Changed;

        /// <summary>'SyncPier server serve': 스위치가 꺼져 있어도 이 프로세스에서는 켬</summary>
        public static bool Force;
        public static bool On => Roles.Server && !ServerConfig.Damaged && (Force || Hub.Config.On);

        static bool Want(IListener l, out int port)
        {
            var c = Hub.Config;
            if (!On) { port = l == Ssh ? c.SftpPort : l == Ftp ? c.FtpPort : l == Dav ? c.DavPort : l == Web ? c.WebPort : c.NowPort; return false; }
            if (l == Ssh) { port = c.SftpPort; return c.Sftp; }
            if (l == Ftp) { port = c.FtpPort; return c.Ftp; }
            if (l == Dav) { port = c.DavPort; return c.Dav; }
            if (l == Web) { port = c.WebPort; return c.Web; }
            port = c.NowPort; return true;   // 꺼 두었으면 이 PC 안에서만 (LocalOnly)
        }

        static readonly Dictionary<string, string> _lastErr = new Dictionary<string, string>();
        /// <summary>켜야 하는데 아직 못 켠 것이 있음</summary>
        internal static bool Missing => All.Any(l => Want(l, out _) && !l.Running);
        internal static void Notify() => Changed?.Invoke();
        /// <summary>화면에 보일 상태: 뒤에서 도는 서버에 붙어 있으면 그쪽 것</summary>
        public static bool IsUp(IListener l) => Background.Attached ? Background.IsUp(l.Name) : l == Now ? Now.Shared : l.Running;
        public static string ErrorOf(IListener l) => Background.Attached ? Background.Error(l.Name) : l.Running ? null : l.Error;

        /// <summary>설정과 다른 것만 켜거나 끄거나 다시 켬</summary>
        public static void Apply()
        {
            if (Background.Attached) { Changed?.Invoke(); return; }   // 뒤에서 도는 서버가 server.json 을 보고 스스로 바꿈
            lock (typeof(Servers))
            {
                if (On && !_recovered) { _recovered = true; Keep.Recover(); }
                Throttle.ApplyProcess();
                foreach (var l in All)
                {
                    bool want = Want(l, out int port);
                    if (l.Running && (!want || l.Port != port || NeedsRestart(l))) l.Stop();
                    if (want && !l.Running)
                    {
                        bool quiet = l == Now && !Hub.Config.Now;
                        if (l == Now ? Now.Start(port, quiet) : l.Start(port)) { _lastErr.Remove(l.Name); if (!quiet) Hub.Event(l.Name, "", "", "시작 (포트 " + port + ")"); }
                        else if (!quiet && (!_lastErr.TryGetValue(l.Name, out var le) || le != l.Error)) { _lastErr[l.Name] = l.Error; Hub.Event(l.Name, "", "", "시작 실패: " + l.Error); }   // 다시 해 보는 동안 같은 글을 되풀이하지 않음
                    }
                }
                LocalLink.Serving(Now.Running);
                Discovery.Apply();
                Labs.AwakeKick();
                TellPorts();
            }
            Upnp.SyncAsync();
            Changed?.Invoke();
        }
        static bool NeedsRestart(IListener l) => (l == Dav && Dav.Tls != Hub.Config.DavTls) || (l == Web && Web.Tls != Hub.Config.WebTls) || (l == Now && Now.LocalOnly == Hub.Config.Now);

        static bool _recovered;
        public static void StopAll()
        {
            if (Background.Attached) { Changed?.Invoke(); return; }   // 켜 둔 것은 뒤쪽 서버의 것
            lock (typeof(Servers)) { foreach (var l in All) if (l.Running) l.Stop(); Discovery.Stop(); LocalLink.Serving(false); Keep.SettleAll(); PortFile.Remove("syncpier"); }
            try { Upnp.RemoveAll(); } catch (Exception ex) { Kit.Log("UPnP 닫기 실패: " + ex.Message); }   // 끝낼 때 공유기에 연 포트도 닫음
            Changed?.Invoke();
        }

        /// <summary>이 프로세스가 연 포트를 다른 앱에게 알림 (NowKit/PORTS.md). 열지 못한 것은 원하는 번호 그대로 적어 충돌로 보이게</summary>
        static void TellPorts()
        {
            if (Net.LoopbackOnly) PortFile.UseFolder(System.IO.Path.Combine(Kit.DataDir, "ports"));   // 시험용
            var a = new PortApp { Id = "syncpier", Name = "SyncPier", Version = Kit.Version, Stop = "server off" };
            void Add(IListener l, string ko, string en, string key, bool web = false, bool tls = false)
            {
                if (!Want(l, out int port)) return;
                a.Ports.Add(new PortInfo { Port = port, Purpose = ko, PurposeEn = en, SetPort = "server set " + key + " {port}", Scope = Net.LoopbackOnly || l == Now && !Hub.Config.Now ? "pc" : "lan", WebPath = web ? "/" : null, WebTitle = "SyncPier", Https = tls });
            }
            Add(Web, "웹에서 파일 보기", "Files in the browser", "web-port", true, Hub.Config.WebTls);
            Add(Ssh, "SFTP · SCP 파일 서버", "SFTP / SCP file server", "sftp-port"); Add(Ftp, "FTP 파일 서버", "FTP file server", "ftp-port");
            Add(Dav, "WebDAV 파일 서버", "WebDAV file server", "dav-port"); Add(Now, "SyncPier 기기 연결", "SyncPier devices", "now-port");
            if (a.Ports.Count == 0) PortFile.Remove("syncpier"); else PortFile.Write(a);
        }

        public static int Sessions => Hub.Sessions.Count;
    }
}
