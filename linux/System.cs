// 함께 쓰는 소스가 부르는 Windows 이름들의 리눅스판, 그리고 뒤에서 도는 서버(systemd 사용자 서비스 · 자동 시작) · 방화벽 안내
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Security.Cryptography;
using System.Text;
using System.Threading;
using NowKit;

namespace System.Security.Cryptography
{
    public enum DataProtectionScope { CurrentUser, LocalMachine }
    /// <summary>
    /// CurrentUser: 저장한 비밀번호. AES-256-GCM 으로 잠그고 열쇠는 데스크톱의 열쇠고리에, 없으면 나만 읽을 수 있는 파일(0600)에.
    /// LocalMachine: 서버의 키 · 인증서. 아무도 로그인하지 않아도 서버가 읽어야 하므로 잠그지 않고 나만 열 수 있는 폴더(0700)에 둠 (sshd 와 같음)
    /// </summary>
    public static class ProtectedData
    {
        static readonly object K = new(); static byte[] _ring, _file; static string Made => Path.Combine(Kit.DataDir, "vault.ring"); static string KeyFile => Path.Combine(Kit.DataDir, "vault.key");
        /// <summary>저장한 비밀번호의 열쇠가 파일에 있음 → 화면 · 명령줄이 알림</summary>
        public static bool InFile { get { lock (K) return !Secret.Keyring || Ring(true) == null; } }
        static byte[] Ring(bool make)
        {
            if (_ring != null) return _ring; if (!Secret.Keyring) return null; var s = Secret.Load("vault"); if (s != null) return _ring = Convert.FromBase64String(s); if (!make || File.Exists(Made)) return null;   // 만든 적이 있는데 못 읽음 = 잠겨 있음: 새로 만들어 덮지 않음
            var k = RandomNumberGenerator.GetBytes(32); if (!Secret.Store("vault", Convert.ToBase64String(k))) { Secret.Delete("vault"); return null; } Kit.WritePrivate(Made, "1"); return _ring = k;
        }
        static byte[] FromFile() { if (_file != null) return _file; if (File.Exists(KeyFile)) return _file = Convert.FromBase64String(File.ReadAllText(KeyFile).Trim()); var k = RandomNumberGenerator.GetBytes(32); Kit.WritePrivate(KeyFile, Convert.ToBase64String(k)); return _file = k; }
        public static byte[] Protect(byte[] d, byte[] salt, DataProtectionScope s)
        {
            if (s == DataProtectionScope.LocalMachine) return d; lock (K) { var k = Ring(true); byte kind = (byte)(k != null ? 1 : 2); k ??= FromFile(); var r = new byte[1 + 12 + 16 + d.Length]; r[0] = kind; RandomNumberGenerator.Fill(r.AsSpan(1, 12)); using var g = new AesGcm(k, 16); g.Encrypt(r.AsSpan(1, 12), d, r.AsSpan(29), r.AsSpan(13, 16), salt); return r; }
        }
        public static byte[] Unprotect(byte[] d, byte[] salt, DataProtectionScope s)
        {
            if (s == DataProtectionScope.LocalMachine) return d; if (d.Length < 29) throw new CryptographicException(); lock (K) { var k = d[0] == 1 ? Ring(false) : FromFile(); if (k == null) throw new CryptographicException("keyring"); var r = new byte[d.Length - 29]; using var g = new AesGcm(k, 16); g.Decrypt(d.AsSpan(1, 12), d.AsSpan(29), d.AsSpan(13, 16), r, salt); return r; }
        }
    }
}

namespace NowKit
{
    /// <summary>다른 앱(FireGuard)에 포트를 알리는 파일: 리눅스에는 아직 읽는 앱이 없어 쓰지 않음</summary>
    public sealed class PortInfo { public int Port; public string Proto, Scope, Purpose, PurposeEn, WebPath, WebTitle, SetPort; public bool Https; } public sealed class PortApp { public string Id, Name, Version, Stop; public readonly List<PortInfo> Ports = new(); } public static class PortFile { public static void UseFolder(string d) { } public static void Write(PortApp a) { } public static void Remove(string id) { } }
    static class FirstRun { public const string DoneKey = "wizard.done"; }
    /// <summary>프로세스 사이의 잠금: 실행 폴더의 파일을 쥐고 있음 (이름 붙은 Mutex 는 리눅스에서 세션마다 따로)</summary>
    static class RunLock
    {
        static string At(string n) => Path.Combine(Kit.RuntimeDir, n.Substring(n.IndexOf('\\') + 1) + ".lock"); static readonly HashSet<string> Mine = new();
        sealed class H : IDisposable { FileStream _f; readonly string _n; public H(FileStream f, string n) { _f = f; _n = n; } public void Dispose() { lock (Mine) Mine.Remove(_n); _f?.Dispose(); _f = null; } }
        public static IDisposable Hold(string n) { for (int i = 0; ; i++) try { var f = new FileStream(At(n), FileMode.OpenOrCreate, FileAccess.ReadWrite, FileShare.None); lock (Mine) Mine.Add(n); return new H(f, n); } catch (IOException) when (i < 6) { Thread.Sleep(25); } catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { return null; } }
        /// <summary>누가 (이 프로세스 포함) 쥐고 있나</summary>
        public static bool Held(string n) { lock (Mine) if (Mine.Contains(n)) return true; try { if (!File.Exists(At(n))) return false; using var f = new FileStream(At(n), FileMode.Open, FileAccess.ReadWrite, FileShare.None); return false; } catch (FileNotFoundException) { return false; } catch (IOException) { return true; } catch (UnauthorizedAccessException) { return false; } }
    }
}

namespace NowLabs
{
    public static class SysBackup { public static bool Any => false; public static bool Has(string k) => false; public static object Get(string k) => null; }
    /// <summary>접속 · 전송 중 잠자기 막기 (systemd-inhibit). 앱이 끝나면 파이프가 닫혀 저절로 풀림</summary>
    public static class Awake
    {
        static System.Diagnostics.Process _p; public static bool Held => _p != null;
        public static void Hold(bool on)
        {
            if (on == Held) return; if (!on) { try { _p.StandardInput.Close(); } catch (Exception) { } _p.Dispose(); _p = null; return; } if (!Directory.Exists("/run/systemd/system") || Kit.Which("systemd-inhibit") is not { } x) return;
            try { var i = Kit.Psi(x, new[] { "--what=sleep:idle", "--who=SyncPier", "--why=Transferring files", "--mode=block", "cat" }); i.RedirectStandardInput = i.RedirectStandardOutput = i.RedirectStandardError = true; i.UseShellExecute = false; _p = System.Diagnostics.Process.Start(i); } catch (Exception ex) { Kit.Log("잠들지 않게 하지 못함: " + ex.Message); }
        }
    }
}

namespace SncClient
{
    static class SmbRemote { public static IRemote Connect(string h, string p, string u, string pw) => throw new RemoteException(I18n.T("리눅스판은 Windows 공유(SMB)에 바로 연결하지 않습니다. 파일 관리자에서 smb:// 주소로 연결한 뒤 그 폴더를 쓰세요.")); }
}

namespace NowNet
{
    static class Admin { public static bool Run(string a, out string err) { err = null; return false; } }
    static class AutoStart { public const int Ok = 0; public static void RemoveRun() => Service.Set("off", out _); public static int Set(string m, int d, bool w, bool t, bool u, out string err) => Service.Set("off", out err) ? 0 : 1; }
    /// <summary>../src/Shared/Roles.cs 가 부르는 것: 서버 기능을 끄면 자동 실행도 치우고, 다시 켜면 되돌림</summary>
    public static class Sys
    {
        public static string GuiExe => Kit.LaunchPath; public static bool Elevated => false; public static bool MyTask => false; public static bool AutoStart => Service.Mode != "off"; public static bool MyFirewall => false; public static void EnsureFirewall() { } public static void RemoveMyFirewall() { }
        public static string MyAuto { get { var m = Service.Mode; return m == "off" ? "" : m + ";0;0;1"; } } public static string[] ParseAuto(string a) { var p = (a ?? "").Split(';'); return p.Length == 4 && p[0] is "service" or "login" && p.Length == 4 ? p : null; }
        public static bool SetAuto(string a, out string err) { err = null; var p = ParseAuto(a); return p == null || Service.Set(p[0], out err); }

        /// <summary>서버가 여는 포트들 (udp 는 찾기)</summary>
        static List<string> Ports(ServerConfig c) { var l = new List<string>(); if (c.Now) l.Add(c.NowPort + "/tcp"); if (c.Sftp) l.Add(c.SftpPort + "/tcp"); if (c.Ftp) { l.Add(c.FtpPort + "/tcp"); l.Add(c.PasvMin + "-" + c.PasvMax + "/tcp"); } if (c.Dav) l.Add(c.DavPort + "/tcp"); if (c.Web) l.Add(c.WebPort + "/tcp"); if (c.Discovery) l.Add(NowProto.DiscoveryPort + "/udp"); return l; }
        /// <summary>켜져 있는 방화벽(ufw · firewalld)에서 이 포트들을 여는 명령. 앱은 돌리지 않고 보여 주기만 함. 방화벽이 없거나 이미 열려 있으면 null</summary>
        public static (string name, string cmd)? Firewall(ServerConfig c)
        {
            var l = Ports(c); if (l.Count == 0) return null;
            try { if (File.Exists("/etc/ufw/ufw.conf") && File.ReadAllLines("/etc/ufw/ufw.conf").Any(x => x.Trim().Equals("ENABLED=yes", StringComparison.OrdinalIgnoreCase))) return ("ufw", string.Join(" && ", l.Select(p => "sudo ufw allow " + p.Replace('-', ':') + " comment SyncPier"))); } catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { }
            if (Kit.Which("firewall-cmd") is { } f && Kit.Run(f, new[] { "--state" }, out _, 4000) == 0) { var need = l.Where(p => Kit.Run(f, new[] { "--query-port=" + p }, out _, 4000) != 0).ToList(); if (need.Count > 0) return ("firewalld", "sudo firewall-cmd --permanent " + string.Join(" ", need.Select(p => "--add-port=" + p)) + " && sudo firewall-cmd --reload"); } return null;
        }
        /// <summary>관리자만 열 수 있는 포트인가</summary>
        public static bool LowPort(int p) { if (Nix.Stat("/proc/self", true)?.Uid == 0) return false; int min = 1024; try { min = int.Parse(File.ReadAllText("/proc/sys/net/ipv4/ip_unprivileged_port_start").Trim()); } catch (Exception) { } return p < min; }
        public static string LowCommand(int p) => "sudo sysctl -w net.ipv4.ip_unprivileged_port_start=" + p;
    }

    /// <summary>창 없이 서버 켜 두기. service = systemd 사용자 서비스 · login = 로그인하면 창을 숨긴 채 (systemd 가 없는 곳)</summary>
    public static class Service
    {
        const string Mark = "# NowApps SyncPier", Name = "syncpier.service"; static string Unit => Path.Combine(Kit.ConfigHome, "systemd", "user", Name);
        static int Ctl(out string o, params string[] a) => Kit.Run("systemctl", a.Prepend("--user"), out o, 20000);
        static bool? _has; /// <summary>내 계정의 systemd 가 도는가</summary>
        public static bool Has => _has ??= Directory.Exists("/run/systemd/system") && Kit.Which("systemctl") != null && Ctl(out _, "show-environment") == 0;
        static bool Ours { get { try { return File.Exists(Unit) && File.ReadAllText(Unit).StartsWith(Mark); } catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { return false; } } }
        public static string Mode => Ours ? "service" : Autostart.On ? "login" : "off";
        static string Quote(string p) => "\"" + p.Replace("\\", "\\\\").Replace("\"", "\\\"").Replace("%", "%%") + "\"";   // 실행 파일 자리의 $ 는 systemd 가 풀지 않음
        static string Text() => Mark + "\n[Unit]\nDescription=SyncPier file server\nConditionPathExists=" + Kit.LaunchPath.Replace("%", "%%") + "\n\n[Service]\nType=exec\nExecStart=" + Quote(Kit.LaunchPath) + " server background\n" + (Kit.AppImage != null && !DesktopEntry.FuseOk ? "Environment=APPIMAGE_EXTRACT_AND_RUN=1\n" : "") + "Restart=on-failure\nRestartSec=5\n\n[Install]\nWantedBy=default.target\n";
        public static bool Set(string mode, out string err)
        {
            err = null; try
            {
                if (mode != "login") Autostart.Set(false); if (mode != "service" && Ours) { if (Has) Ctl(out _, "disable", "--now", Name); File.Delete(Unit); if (Has) Ctl(out _, "daemon-reload"); }
                if (mode == "login") Autostart.Set(true); if (mode != "service") return true; if (!Has) { err = "이 시스템에는 내 계정의 systemd 가 돌고 있지 않습니다."; return false; } if (File.Exists(Unit) && !Ours) { err = I18n.F("같은 이름의 서비스 파일이 이미 있어 바꾸지 않았습니다: {0}", Unit); return false; }
                Directory.CreateDirectory(Path.GetDirectoryName(Unit)); File.WriteAllText(Unit, Text()); Ctl(out _, "daemon-reload"); if (Ctl(out var o, "enable", Name) != 0 || Ctl(out o, "restart", Name) != 0) { err = o.Trim(); return Undo(); } Thread.Sleep(900); if (Ctl(out o, "is-active", Name) != 0) { err = I18n.F("서비스가 켜지지 않아 되돌렸습니다 ({0}). 앱 파일이 있는 자리를 확인하세요.", o.Trim()); return Undo(); } return true;
            }
            catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { err = Kit.Why(ex); return false; }
        }
        static bool Undo() { Ctl(out _, "disable", "--now", Name); File.Delete(Unit); Ctl(out _, "daemon-reload"); return false; }
        static int _gone; static string _mine;   // 처음 본 자리: 지워진 뒤의 Kit.LaunchPath 는 풀어 놓은 안쪽을 가리킴
        /// <summary>앱이 지워졌으면 (두 번 이어서 없으면: 업데이트로 바꿔 끼우는 순간이 아님) 서비스 등록도 치우고 끝냄</summary>
        public static bool Gone() { _mine ??= Kit.LaunchPath; if (File.Exists(_mine)) { _gone = 0; return false; } if (++_gone < 2) return false; Kit.Log("앱 파일이 없어져 서버를 끝냄: " + _mine); try { if (Ours) { File.Delete(Unit); File.Delete(Path.Combine(Path.GetDirectoryName(Unit), "default.target.wants", Name)); Ctl(out _, "daemon-reload"); } } catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { } return true; }
        /// <summary>앱 파일을 옮겼거나 새 판이면 서비스도 지금 것으로</summary>
        public static void Heal(string running) { try { if (!Ours || !Has) return; if (File.ReadAllText(Unit) != Text()) { var m = System.Text.RegularExpressions.Regex.Match(File.ReadAllText(Unit), "(?m)^ExecStart=\"(.+?)\" server"); if (m.Success && File.Exists(m.Groups[1].Value.Replace("%%", "%"))) return; File.WriteAllText(Unit, Text()); Ctl(out _, "daemon-reload"); Ctl(out _, "restart", Name); } else if (running.Length > 0 && running != Kit.Version) Ctl(out _, "restart", Name); } catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { } }
        /// <summary>로그인하지 않아도 돌게 하는 명령 (사용자가 직접)</summary>
        public static string Linger => "loginctl enable-linger " + Environment.UserName; public static bool Lingers => File.Exists("/var/lib/systemd/linger/" + Environment.UserName);
    }
}
