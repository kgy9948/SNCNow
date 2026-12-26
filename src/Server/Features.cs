// 1.3.0 에서 더한 기능: IP 허용 · 차단 목록, 휴지통으로 지우기, 웹 공유 링크, 실험실(Labs)
using System;
using System.Collections.Concurrent;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Net;
using System.Net.Sockets;
using System.Runtime.InteropServices;
using System.Security.Cryptography;
using System.Text;
using System.Threading;
using NowKit;

namespace NowNet
{
    /// <summary>IP 주소 목록: "192.168.0.5, 10.0.0.0/8, fd00::/8" (쉼표 · 세미콜론 · 공백 · 줄바꿈으로 구분)</summary>
    public static class IpList
    {
        sealed class Rule { public byte[] Net; public int Bits; }
        static readonly ConcurrentDictionary<string, List<Rule>> Cache = new ConcurrentDictionary<string, List<Rule>>();

        public static IEnumerable<string> Tokens(string s) => (s ?? "").Split(new[] { ',', ';', ' ', '\t', '\r', '\n' }, StringSplitOptions.RemoveEmptyEntries).Select(x => x.Trim()).Where(x => x.Length > 0 && !x.StartsWith("#"));

        static Rule Parse(string t)
        {
            int bits = -1; string a = t;
            int sl = t.IndexOf('/');
            if (sl > 0) { if (!int.TryParse(t.Substring(sl + 1), out bits)) return null; a = t.Substring(0, sl); }
            if (!IPAddress.TryParse(a, out var ip)) return null;
            if (ip.IsIPv4MappedToIPv6) ip = ip.MapToIPv4();
            var b = ip.GetAddressBytes();
            if (bits < 0) bits = b.Length * 8;
            if (bits > b.Length * 8) return null;
            return new Rule { Net = b, Bits = bits };
        }
        /// <summary>틀린 항목들 (설정 화면에서 알려 줌)</summary>
        public static List<string> Invalid(string s) => Tokens(s).Where(t => Parse(t) == null).ToList();
        /// <summary>같은 형식으로 다듬음 (한 줄, 쉼표로)</summary>
        public static string Normalize(string s) => string.Join(", ", Tokens(s));

        static List<Rule> Rules(string s) => Cache.GetOrAdd(s ?? "", k => { if (Cache.Count > 64) Cache.Clear(); return Tokens(k).Select(Parse).Where(r => r != null).ToList(); });

        public static bool Match(string list, IPAddress ip)
        {
            if (ip == null || string.IsNullOrWhiteSpace(list)) return false;
            if (ip.IsIPv4MappedToIPv6) ip = ip.MapToIPv4();
            var b = ip.GetAddressBytes();
            foreach (var r in Rules(list))
            {
                if (r.Net.Length != b.Length) continue;
                int full = r.Bits / 8, rest = r.Bits % 8; bool ok = true;
                for (int i = 0; i < full && ok; i++) ok = r.Net[i] == b[i];
                if (ok && rest > 0) { int m = 0xFF << (8 - rest) & 0xFF; ok = (r.Net[full] & m) == (b[full] & m); }
                if (ok) return true;
            }
            return false;
        }
        /// <summary>허용 목록이 비었으면 모두, 아니면 목록 안 주소만 (이 PC 자신(127.0.0.1 · ::1)은 늘 허용)</summary>
        public static bool Allowed(string list, IPAddress ip)
        {
            if (string.IsNullOrWhiteSpace(list) || Rules(list).Count == 0) return true;
            if (ip == null) return false;
            if (IPAddress.IsLoopback(ip.IsIPv4MappedToIPv6 ? ip.MapToIPv4() : ip)) return true;
            return Match(list, ip);
        }
    }

    /// <summary>파일 · 폴더를 Windows 휴지통으로 (SHFileOperation, 창 없이)</summary>
    public static class Recycle
    {
#if LINUX
        public static bool Send(string path) { var bad = Bin.Recycle(new[] { path }); if (bad.Count == 0) return true; Hub.Event("", "", "", "휴지통으로 보내지 못해 바로 지움: " + System.IO.Path.GetFileName(path)); return false; }
#else
        [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
        struct SHFILEOPSTRUCT
        {
            public IntPtr hwnd; public uint wFunc;
            [MarshalAs(UnmanagedType.LPWStr)] public string pFrom;
            [MarshalAs(UnmanagedType.LPWStr)] public string pTo;
            public ushort fFlags; public int fAnyOperationsAborted; public IntPtr hNameMappings;
            [MarshalAs(UnmanagedType.LPWStr)] public string lpszProgressTitle;
        }
        [DllImport("shell32.dll", CharSet = CharSet.Unicode)] static extern int SHFileOperation(ref SHFILEOPSTRUCT op);
        const uint FO_DELETE = 3;
        const ushort FOF_SILENT = 0x4, FOF_NOCONFIRMATION = 0x10, FOF_ALLOWUNDO = 0x40, FOF_NOCONFIRMMKDIR = 0x200, FOF_NOERRORUI = 0x400;

        /// <summary>휴지통으로 보냄. 실패하면 false (그때는 호출한 쪽이 평소처럼 지움)</summary>
        public static bool Send(string path)
        {
            try
            {
                var op = new SHFILEOPSTRUCT { wFunc = FO_DELETE, pFrom = path + "\0", fFlags = (ushort)(FOF_ALLOWUNDO | FOF_NOCONFIRMATION | FOF_SILENT | FOF_NOERRORUI | FOF_NOCONFIRMMKDIR) };
                int r = SHFileOperation(ref op);
                return r == 0 && op.fAnyOperationsAborted == 0 && !File.Exists(path) && !Directory.Exists(path);
            }
            catch (Exception ex) { Kit.Log("휴지통으로 보내기 실패: " + ex.Message); return false; }
        }
#endif
    }

    /// <summary>웹 공유 링크: 로그인 없이 파일(폴더는 ZIP)을 받는 주소. 토큰은 SHA-256 만 저장</summary>
    public sealed class ShareLink
    {
        public string Id = "", Hash = "", User = "", Path = "", Created = "", Expires = "";
        public int Count, Max;
        public bool Dead => (Expires.Length > 0 && DateTime.TryParse(Expires, System.Globalization.CultureInfo.InvariantCulture, System.Globalization.DateTimeStyles.None, out var e) && DateTime.Now > e) || (Max > 0 && Count >= Max);
        public object ToJson() => MiniJson.O("id", Id, "hash", Hash, "user", User, "path", Path, "created", Created, "expires", Expires, "count", (double)Count, "max", (double)Max);
        public object Public() => MiniJson.O("id", Id, "user", User, "path", Path, "created", Created, "expires", Expires, "count", (double)Count, "max", (double)Max, "dead", Dead);
        public static ShareLink FromJson(object o)
        {
            var l = new ShareLink
            {
                Id = MiniJson.Str(o, "id") ?? "", Hash = MiniJson.Str(o, "hash") ?? "", User = MiniJson.Str(o, "user") ?? "", Path = MiniJson.Str(o, "path") ?? "",
                Created = MiniJson.Str(o, "created") ?? "", Expires = MiniJson.Str(o, "expires") ?? "", Count = (int)MiniJson.Num(o, 0, "count"), Max = (int)MiniJson.Num(o, 0, "max")
            };
            return l.Id.Length > 0 && l.Hash.Length > 0 ? l : null;
        }

        /// <summary>새 링크. 돌려주는 토큰은 이때 한 번만 보임 (저장은 해시로)</summary>
        public static string Create(string user, string vpath, int days, int max, out ShareLink link)
        {
            var b = new byte[24]; using (var g = RandomNumberGenerator.Create()) g.GetBytes(b);
            string tok = Convert.ToBase64String(b).TrimEnd('=').Replace('+', '-').Replace('/', '_');
            link = new ShareLink
            {
                Hash = NowNet.User.HashToken(tok), User = user, Path = vpath, Created = DateTime.Now.ToString("yyyy-MM-dd HH:mm:ss", System.Globalization.CultureInfo.InvariantCulture),
                Expires = days > 0 ? DateTime.Now.AddDays(days).ToString("yyyy-MM-dd HH:mm:ss", System.Globalization.CultureInfo.InvariantCulture) : "", Max = Math.Max(0, max)
            };
            link.Id = link.Hash.Substring(0, 10).Replace('+', 'x').Replace('/', 'y');
            lock (Hub.Config.Links)
            {
                Hub.Config.Links.RemoveAll(x => x.Dead);
                Hub.Config.Links.Add(link);
            }
            Hub.Config.Save();
            return tok;
        }
        public static ShareLink Find(string tok)
        {
            if (string.IsNullOrEmpty(tok) || tok.Length > 64) return null;
            var h = NowNet.User.HashToken(tok);
            lock (Hub.Config.Links) return Hub.Config.Links.FirstOrDefault(x => x.Hash == h);
        }
        public static bool Remove(string id, string user = null)
        {
            int n;
            lock (Hub.Config.Links) n = Hub.Config.Links.RemoveAll(x => x.Id == id && (user == null || string.Equals(x.User, user, StringComparison.OrdinalIgnoreCase)));
            if (n > 0) Hub.Config.Save();
            return n > 0;
        }
    }

    /// <summary>
    /// 실험실 (Labs): 기본 꺼짐, 설정 키 lab.&lt;이름&gt; (Kit 설정). 꺼져 있으면 아무 영향 없음.
    /// Apply/Revert 가 있는 것은 '시스템 튜닝' — Windows 설정을 바꾸므로 켤 때 경고(Warn)를 보여 주고, 원래 값을 백업해 끄면 그대로 복원.
    /// </summary>
    public static class Labs
    {
        public sealed class Item
        {
            public string Key, Name, Desc, Confirm, Warn;
            public Func<string> Apply, Revert;   // null 이면 성공, 아니면 오류 문구
            public bool Sys => Apply != null;
        }
        public static readonly Item[] All =
        {
            new Item { Key = "decoy", Name = "미끼 사용자 이름", Desc = "root · admin · test 처럼 흔한 이름(실제 사용자가 아닌 것)으로 로그인을 시도한 주소를 바로 1시간 막습니다. 이 PC 자신은 막지 않습니다.",
                Confirm = "켜면 그런 이름을 한 번만 잘못 넣어도 그 기기가 1시간 동안 막힙니다. 켤까요?" },
            new Item { Key = "bigbuf", Name = "큰 네트워크 버퍼", Desc = "SFTP · FTP · WebDAV · 웹 연결의 TCP 버퍼를 4 MB 로 키워 빠르거나 먼 회선에서 속도를 올려 봅니다. 새 연결부터, 메모리를 더 씁니다." },
            new Item { Key = "hash", Name = "올린 파일 SHA-256 기록", Desc = "파일을 다 올리면 뒤에서 SHA-256 을 계산해 활동 기록에 남깁니다 (큰 파일은 디스크를 한동안 씀)." },
            new Item { Key = "hidehidden", Name = "숨김 파일 감추기", Desc = "숨김 속성이거나 . 으로 시작하는 파일 · 폴더를 모든 프로토콜의 목록에서 뺍니다 (이름을 알면 여전히 열 수 있음)." },
            new Item { Key = "awake", Name = "접속 · 전송 중에는 잠자기 막기", Desc = "다른 기기가 접속해 있거나 파일을 주고받는 동안 이 PC 가 절전(잠자기)으로 들어가지 않게 합니다. 모두 끝나면 바로 풀리고, SyncPier 를 끝내도 풀립니다 (Windows 설정은 바꾸지 않음)." },
            new Item { Key = "notify", Name = "접속 알림", Desc = "누가 로그인하면 알림 영역에 풍선 알림을 띄웁니다 (같은 사용자 · 주소는 10분에 한 번)." },
            new Item { Key = "done", Name = "전송이 끝나면 알림", Desc = "SyncPier 창이 뒤에 있을 때 대기열의 전송이 모두 끝나면 작업 표시줄 단추를 깜빡이고 알림 소리를 냅니다." },
#if !LINUX
            new Item { Key = "netpower", Name = "네트워크 절전 끄기 (시스템)", Desc = "연결된 랜 · Wi-Fi 어댑터의 '전원을 절약하기 위해 컴퓨터가 이 장치를 끌 수 있음' 과 전원 계획의 Wi-Fi 절전 모드를 꺼서, 오래 켜 둔 서버의 연결 끊김 · 느린 첫 응답을 줄입니다.",
                Apply = NetPowerApply, Revert = NetPowerRevert,
                Warn = "Windows 시스템 설정을 바꿉니다.\n\n바꾸는 것:\n• 지금 연결된 실제 네트워크 어댑터의 '전원을 절약하기 위해 컴퓨터가 이 장치를 끌 수 있음' (WMI root\\wmi MSPower_DeviceEnable.Enable) → 끔\n• 현재 전원 계획의 '무선 어댑터 설정 › 절전 모드' (powercfg 19cbb8fa… / 12bbebe6…) 전원 연결 · 배터리 → 최대 성능(0)\n\n생길 수 있는 문제:\n• 노트북은 배터리가 조금 더 빨리 닳고 발열이 늘 수 있음\n• 적용하는 순간 네트워크가 몇 초 끊길 수 있음 (드라이버에 따라)\n\n되돌리기: 이 항목을 끄거나 '실험실 › 모두 되돌리기' 를 누르면 바꾸기 전 값(어댑터마다 · 전원 계획 AC/DC)으로 정확히 돌아갑니다. SyncPier 를 제거할 때도 자동으로 되돌립니다." },
            new Item { Key = "throttle", Name = "멀티미디어 네트워크 제한 풀기 (시스템)", Desc = "음악 · 영상을 재생하는 동안 Windows 가 다른 네트워크 처리량을 줄이는 제한(NetworkThrottlingIndex)을 풀어, 재생 중에도 파일 전송 속도가 떨어지지 않게 합니다. 다시 시작한 뒤부터 적용.",
                Apply = ThrottleApply, Revert = ThrottleRevert,
                Warn = "Windows 레지스트리를 바꿉니다.\n\n바꾸는 것:\n• HKLM\\SOFTWARE\\Microsoft\\Windows NT\\CurrentVersion\\Multimedia\\SystemProfile 의 NetworkThrottlingIndex (DWORD) → 0xFFFFFFFF (제한 없음, Windows 기본은 10)\n\n생길 수 있는 문제:\n• 큰 전송을 하는 동안 음악 · 영상 · 통화가 드물게 끊길 수 있음\n• PC 를 다시 시작해야 효과가 남 (되돌릴 때도 다시 시작 후 원래대로)\n\n되돌리기: 이 항목을 끄거나 '실험실 › 모두 되돌리기' 를 누르면 원래 값(없던 값이면 지움)으로 정확히 돌아갑니다. SyncPier 를 제거할 때도 자동으로 되돌립니다." },
            new Item { Key = "smbthrottle", Name = "SMB 대역폭 제한 끄기 (시스템)", Desc = "Windows SMB 클라이언트의 대역폭 제한(EnableBandwidthThrottling)을 꺼서, 지연이 큰 연결(VPN · 먼 NAS)에서 SMB 사이트 · 탐색기 복사 속도를 올려 봅니다.",
                Apply = SmbApply, Revert = SmbRevert,
                Warn = "Windows 시스템 설정을 바꿉니다 (관리자 권한 필요).\n\n바꾸는 것:\n• SMB 클라이언트 설정 EnableBandwidthThrottling → False (Set-SmbClientConfiguration)\n  = HKLM\\SYSTEM\\CurrentControlSet\\Services\\LanmanWorkstation\\Parameters 의 DisableBandwidthThrottling (DWORD) → 1\n\n생길 수 있는 문제:\n• 느린 회선에서 큰 SMB 복사를 하는 동안 같은 PC 의 다른 네트워크 작업(통화 · 게임 등)이 느려질 수 있음\n• 이 PC 의 모든 SMB 연결(탐색기 · 네트워크 드라이브 포함)에 적용됨\n\n되돌리기: 이 항목을 끄거나 '실험실 › 모두 되돌리기' 를 누르면 바꾸기 전 값(없던 값이면 지움)으로 정확히 돌아갑니다. SyncPier 를 제거할 때도 자동으로 되돌립니다." },
#endif
        };
        static readonly string[] ServerOnly = { "decoy", "bigbuf", "hash", "hidehidden", "notify" }, ClientOnly = { "done", "smbthrottle" };
        /// <summary>쓰는 기능의 항목만 (Windows 설정을 바꿔 둔 것은 되돌릴 수 있게 늘 보임)</summary>
        public static IEnumerable<Item> Shown => All.Where(x => Roles.Server && Roles.Client || !(Roles.Server ? ClientOnly : ServerOnly).Contains(x.Key) || x.Sys && On(x.Key));
        public static bool On(string key)
        {
            var it = All.FirstOrDefault(x => x.Key == key);
            if (it != null && it.Sys) return NowLabs.SysBackup.Has(key);
            return Kit.GetBool("lab." + key, false);
        }
        public static void Set(string key, bool on) => Kit.Set("lab." + key, on);

        public static Item Find(string key) => All.FirstOrDefault(x => x.Key.Equals(key ?? "", StringComparison.OrdinalIgnoreCase));

        /// <summary>이 프로세스에서 켜기 · 끄기 (시스템 튜닝은 관리자 권한일 때만). null 이면 성공</summary>
        public static string Turn(Item it, bool on)
        {
            if (it.Sys) return !Kit.IsAdmin ? "관리자 권한이 필요합니다." : on ? it.Apply() : it.Revert();   // 시스템 항목의 켜짐 = 백업이 있음
            Set(it.Key, on);
            if (it.Key == "awake") AwakeKick();
            return null;
        }
        /// <summary>창에서: 시스템 튜닝이면 그때만 관리자 확인(UAC)을 받음. null 이면 성공</summary>
        public static string TurnFromUi(Item it, bool on)
        {
            if (!it.Sys || Kit.IsAdmin) return Turn(it, on);
            return Admin.Run("lab " + (on ? "on " : "off ") + it.Key + " --yes", out var err) ? null : err;
        }

        /// <summary>실험실 › 모두 되돌리기: 모든 실험 기능을 끄고 바꾼 시스템 값을 원래대로. 실패한 항목의 오류 목록</summary>
        public static List<string> RevertAll(bool fromUi = false)
        {
            var errs = new List<string>();
            if (fromUi && !Kit.IsAdmin && NowLabs.SysBackup.Any && !Admin.Run("lab revert-all --yes", out var e0)) errs.Add(I18n.T(e0));
            foreach (var it in All)
            {
                if (!On(it.Key) || (it.Sys && !Kit.IsAdmin)) continue;
                var e = Turn(it, false);
                if (e != null) errs.Add(I18n.T(it.Name) + ": " + I18n.T(e));
            }
            return errs;
        }

#if !LINUX
        // ── 시스템: 네트워크 절전 끄기 ──
        const string WifiSub = "19cbb8fa-5279-450e-9fac-8a3d5fedd0c1", WifiSet = "12bbebe6-58d6-4636-95bb-3217ef867c1a";
        static readonly System.Text.RegularExpressions.Regex Guid_ = new System.Text.RegularExpressions.Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
        internal static string ActiveScheme() => Kit.Run("powercfg.exe", "/getactivescheme", out var o, 15000) == 0 && Guid_.Match(o ?? "") is var m && m.Success ? m.Value.ToLowerInvariant() : null;
        /// <summary>전원 계획의 Wi-Fi 절전 모드 (AC, DC). 없으면 (-1, -1)</summary>
        internal static (int ac, int dc) WifiIdx(string scheme)
        {
            if (scheme == null || Kit.Run("powercfg.exe", "/query " + scheme + " " + WifiSub + " " + WifiSet, out var o, 15000) != 0) return (-1, -1);
            var ms = System.Text.RegularExpressions.Regex.Matches(o ?? "", "0x([0-9a-fA-F]{8})");
            if (ms.Count < 2) return (-1, -1);
            return (Convert.ToInt32(ms[ms.Count - 2].Groups[1].Value, 16), Convert.ToInt32(ms[ms.Count - 1].Groups[1].Value, 16));
        }
        static bool SetWifiIdx(string scheme, int ac, int dc)
        {
            bool ok = Kit.Run("powercfg.exe", "/setacvalueindex " + scheme + " " + WifiSub + " " + WifiSet + " " + ac, out _, 15000) == 0;
            ok &= Kit.Run("powercfg.exe", "/setdcvalueindex " + scheme + " " + WifiSub + " " + WifiSet + " " + dc, out _, 15000) == 0;
            if (ActiveScheme() == scheme) Kit.Run("powercfg.exe", "/setactive " + scheme, out _, 15000);
            return ok;
        }
        /// <summary>지금 연결된 실제 어댑터 중 '컴퓨터가 끌 수 있음' 이 켜진 것의 WMI InstanceName</summary>
        internal static List<string> NicsAllowingOff()
        {
            const string ps = "$w = @(Get-CimInstance -Namespace root/wmi -ClassName MSPower_DeviceEnable -ErrorAction SilentlyContinue); " +
                "Get-NetAdapter -Physical | Where-Object Status -eq 'Up' | ForEach-Object { $id = [string]$_.PnPDeviceID; " +
                "$w | Where-Object { $_.InstanceName -and $_.InstanceName.StartsWith($id + '_', [StringComparison]::OrdinalIgnoreCase) -and $_.Enable } | ForEach-Object { 'NIC' + [char]9 + $_.InstanceName } }";
            var r = new List<string>();
            if (NowLabs.Ps.Run(ps, out var o) == 0)
                foreach (var line in (o ?? "").Split('\n')) { var f = line.Trim().Split('\t'); if (f.Length == 2 && f[0] == "NIC") r.Add(f[1]); }
            return r;
        }
        static bool SetNic(string inst, bool enable) =>
            NowLabs.Ps.Run("Get-CimInstance -Namespace root/wmi -ClassName MSPower_DeviceEnable -ErrorAction Stop | Where-Object InstanceName -eq " + NowLabs.Ps.Q(inst) +
                " | Set-CimInstance -Property @{ Enable = $" + (enable ? "true" : "false") + " } -ErrorAction Stop", out _) == 0;

        static string NetPowerApply()
        {
            if (NowLabs.SysBackup.Has("netpower")) return null;
            var nics = NicsAllowingOff();
            string scheme = ActiveScheme();
            var (ac, dc) = WifiIdx(scheme);
            // 먼저 원래 값을 저장 (바꾼 어댑터는 원래 '켜짐', 전원 계획은 그 계획의 AC/DC 값)
            NowLabs.SysBackup.Put("netpower", MiniJson.O("nics", nics.Cast<object>().ToList(), "scheme", scheme ?? "", "ac", (double)ac, "dc", (double)dc));
            bool ok = true;
            foreach (var n in nics) ok &= SetNic(n, false);
            if (scheme != null && ac >= 0) ok &= SetWifiIdx(scheme, 0, 0);
            if (!ok) { NetPowerRevert(); return "일부 설정을 바꾸지 못해 원래대로 돌려 놓았습니다 (드라이버가 지원하지 않을 수 있음)."; }
            Kit.Log("실험실: 네트워크 절전 끄기 적용 — 어댑터 " + nics.Count + "개, 전원 계획 " + (scheme ?? "-") + " Wi-Fi AC " + ac + " DC " + dc + " → 0");
            return null;
        }
        static string NetPowerRevert()
        {
            if (!(NowLabs.SysBackup.Get("netpower") is Dictionary<string, object> b)) return null;
            bool ok = true;
            foreach (var n in MiniJson.Arr(b.TryGetValue("nics", out var l) ? l : null) ?? new List<object>()) ok &= SetNic(Convert.ToString(n), true);
            string scheme = MiniJson.Str(b, "scheme"); int ac = (int)MiniJson.Num(b, -1, "ac"), dc = (int)MiniJson.Num(b, -1, "dc");
            if (!string.IsNullOrEmpty(scheme) && ac >= 0 && dc >= 0) ok &= SetWifiIdx(scheme, ac, dc);
            if (!ok) return "원래 값으로 되돌리지 못한 설정이 있습니다. 백업은 남겨 두었으니 다시 시도하세요.";
            NowLabs.SysBackup.Put("netpower", null);
            Kit.Log("실험실: 네트워크 절전 끄기 되돌림");
            return null;
        }

        // ── 시스템: 멀티미디어 네트워크 제한 ──
        public const string ThrPath = @"SOFTWARE\Microsoft\Windows NT\CurrentVersion\Multimedia\SystemProfile", ThrName = "NetworkThrottlingIndex";
        static string ThrottleApply()
        {
            using (var r = NowLabs.RegTweak.Hklm64) return NowLabs.RegTweak.Apply("throttle", r, ThrPath, ThrName, unchecked((int)0xFFFFFFFF), Microsoft.Win32.RegistryValueKind.DWord);
        }
        static string ThrottleRevert()
        {
            using (var r = NowLabs.RegTweak.Hklm64) return NowLabs.RegTweak.RevertReg("throttle", r, ThrPath, ThrName);
        }

#endif
        // ── 접속 중 잠자기 막기 (한 스레드가 5초마다 확인 — SetThreadExecutionState 는 부른 스레드에 붙음) ──
        static Thread _awake;
        static readonly AutoResetEvent AwakeEv = new AutoResetEvent(false);
        public static void AwakeKick()
        {
            lock (AwakeEv)
            {
                if (_awake == null && On("awake")) { _awake = new Thread(AwakeLoop) { IsBackground = true, Name = "lab.awake" }; _awake.Start(); }
            }
            AwakeEv.Set();
        }
        static void AwakeLoop()
        {
            while (true)
            {
                bool want = On("awake") && (_transfer || Hub.Sessions.Values.Any(s => !s.Aux));
                if (want != NowLabs.Awake.Held) Hub.Event("", "", "", want ? "잠자기 막음 (실험실: 접속 · 전송 중)" : "잠자기 막기 풀림");
                NowLabs.Awake.Hold(want);
                AwakeEv.WaitOne(5000);
            }
        }

#if !LINUX
        // ── 시스템: SMB 대역폭 제한 ──
        const string LwPath = @"SYSTEM\CurrentControlSet\Services\LanmanWorkstation\Parameters", LwName = "DisableBandwidthThrottling";
        static string SmbApply()
        {
            if (NowLabs.SysBackup.Has("smbthrottle")) return null;
            using (var r = NowLabs.RegTweak.Hklm64)
            {
                try { NowLabs.SysBackup.Put("smbthrottle", NowLabs.RegTweak.Read(r, LwPath, LwName)); }
                catch (Exception ex) { return ex.Message; }
                if (NowLabs.Ps.Run("Set-SmbClientConfiguration -EnableBandwidthThrottling $false -Force -Confirm:$false -ErrorAction Stop", out var o) != 0)
                {
                    SmbRevert();
                    return NowLabs.Ps.Clean(o);
                }
            }
            Kit.Log("실험실: SMB 대역폭 제한 끔");
            return null;
        }
        static string SmbRevert()
        {
            if (!(NowLabs.SysBackup.Get("smbthrottle") is Dictionary<string, object> b)) return null;
            bool was = !(b.TryGetValue("x", out var x) && x is bool ex && ex && b["v"] is double d && d != 0);   // 원래 제한이 켜져 있었는지
            // 1) 서비스에 바로 알리도록 cmdlet 으로, 2) 레지스트리 값은 백업 그대로 (없던 값이면 지움)
            NowLabs.Ps.Run("Set-SmbClientConfiguration -EnableBandwidthThrottling $" + (was ? "true" : "false") + " -Force -Confirm:$false -ErrorAction Stop", out var o);
            using (var r = NowLabs.RegTweak.Hklm64)
            {
                var err = NowLabs.RegTweak.RevertReg("smbthrottle", r, LwPath, LwName);
                if (err != null) return err;
            }
            Kit.Log("실험실: SMB 대역폭 제한 되돌림");
            return null;
        }

#endif
        // ── 전송 중 잠자기 막기 · 끝나면 알림 (창의 1초 타이머가 부름) ──
        static volatile bool _transfer;
#if LINUX
        /// <summary>전송이 막 끝났고 알려야 하면 true</summary>
        public static bool Tick(bool busy) { bool was = _transfer; if (was == busy) return false; _transfer = busy; AwakeKick(); return was && On("done"); }
#else
        public static void Tick(System.Windows.Forms.Form f, bool busy)
        {
            bool was = _transfer; if (was == busy) return;
            _transfer = busy; AwakeKick();
            if (was && On("done") && f != null && !f.IsDisposed && System.Windows.Forms.Form.ActiveForm != f)
            {
                Flash(f);
                try { System.Media.SystemSounds.Asterisk.Play(); } catch { }
            }
        }
        [StructLayout(LayoutKind.Sequential)] struct FLASHWINFO { public uint cbSize; public IntPtr hwnd; public uint dwFlags, uCount, dwTimeout; }
        [DllImport("user32.dll")] static extern bool FlashWindowEx(ref FLASHWINFO fi);
        static void Flash(System.Windows.Forms.Form f)
        {
            try
            {
                var fi = new FLASHWINFO { hwnd = f.Handle, dwFlags = 0x3 | 0xC, uCount = 5, dwTimeout = 0 };   // 창 · 작업 표시줄, 창을 볼 때까지
                fi.cbSize = (uint)Marshal.SizeOf(fi);
                FlashWindowEx(ref fi);
            }
            catch { }
        }

#endif
        // ── 접속 알림: 같은 사용자 · 주소는 10분에 한 번 ──
        static readonly Dictionary<string, DateTime> Seen = new Dictionary<string, DateTime>();
        /// <summary>알릴 로그인이면 true</summary>
        public static bool ShouldNotify(Hub.Ev e)
        {
            if (!On("notify") || e?.Text == null || !e.Text.StartsWith("로그인") || e.Text.Contains("실패") || e.User.Length == 0) return false;
            string k = e.User + "|" + e.Remote;
            lock (Seen)
            {
                if (Seen.TryGetValue(k, out var t) && DateTime.Now - t < TimeSpan.FromMinutes(10)) return false;
                Seen[k] = DateTime.Now; return true;
            }
        }

        // ── 미끼 이름 ──
        static readonly HashSet<string> Decoys = new HashSet<string>(StringComparer.OrdinalIgnoreCase)
        { "root", "admin", "administrator", "test", "guest", "user", "oracle", "postgres", "pi", "ubuntu", "ftp", "ftpuser", "support", "default", "sa", "anonymous" };
        /// <summary>미끼 이름이면 막고 true (실제 있는 사용자 이름이면 해당 없음)</summary>
        public static bool Decoy(string name, IPAddress ip, string proto)
        {
            if (string.IsNullOrEmpty(name) || ip == null || !Decoys.Contains(name.Trim()) || !On("decoy")) return false;
            if (Hub.Config.Find(name.Trim()) != null) return false;
            var a = ip.IsIPv4MappedToIPv6 ? ip.MapToIPv4() : ip;
            if (IPAddress.IsLoopback(a)) return false;
            Hub.Ban(ip, TimeSpan.FromHours(1));
            Hub.Event(proto, name, ip, "1시간 차단 (실험실: 미끼 사용자 이름)");
            return true;
        }

        // ── 큰 버퍼 ──
        public static void Tune(Socket s)
        {
            if (s == null || !On("bigbuf")) return;
            try { s.SendBufferSize = s.ReceiveBufferSize = 4 << 20; } catch { }
        }

        // ── SHA-256 기록 (한 줄로 차례차례) ──
        static readonly BlockingCollection<(string local, string virt, string user)> HashQ = new BlockingCollection<(string, string, string)>(256);
        static Thread _hasher;
        public static void QueueHash(string local, string virt, string user)
        {
            if (!On("hash")) return;
            lock (HashQ)
            {
                if (_hasher == null)
                {
                    _hasher = new Thread(HashLoop) { IsBackground = true, Priority = ThreadPriority.BelowNormal, Name = "lab.hash" };
                    _hasher.Start();
                }
            }
            HashQ.TryAdd((local, virt, user));
        }
        static void HashLoop()
        {
            foreach (var (local, virt, user) in HashQ.GetConsumingEnumerable())
            {
                try
                {
                    Thread.Sleep(300);   // 같은 파일을 곧바로 다시 여는 클라이언트가 많음
                    if (HashQ.Any(x => x.local == local)) continue;  // 뒤에 같은 파일이 또 있으면 그때 한 번만
                    if (!File.Exists(local)) continue;
                    string hex;
                    using (var f = new FileStream(local, FileMode.Open, FileAccess.Read, FileShare.ReadWrite | FileShare.Delete, 1 << 20, FileOptions.SequentialScan))
                    using (var h = SHA256.Create())
                        hex = BitConverter.ToString(h.ComputeHash(f)).Replace("-", "").ToLowerInvariant();
                    Hub.Event("", user, "", "SHA-256 " + virt + " " + hex);
                }
                catch (Exception ex) { Kit.Log("SHA-256 실패: " + ex.Message); }
            }
        }
    }
}
