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
    /// </summary>
    public static class Labs
    {
        public sealed class Item { public string Key, Name, Desc, Confirm; }
        public static readonly Item[] All =
        {
            new Item { Key = "decoy", Name = "미끼 사용자 이름", Desc = "root · admin · test 처럼 흔한 이름(실제 사용자가 아닌 것)으로 로그인을 시도한 주소를 바로 1시간 막습니다. 이 PC 자신은 막지 않습니다.",
                Confirm = "켜면 그런 이름을 한 번만 잘못 넣어도 그 기기가 1시간 동안 막힙니다. 켤까요?" },
            new Item { Key = "bigbuf", Name = "큰 네트워크 버퍼", Desc = "SFTP · FTP · WebDAV · 웹 연결의 TCP 버퍼를 4 MB 로 키워 빠르거나 먼 회선에서 속도를 올려 봅니다. 새 연결부터, 메모리를 더 씁니다." },
            new Item { Key = "hash", Name = "올린 파일 SHA-256 기록", Desc = "파일을 다 올리면 뒤에서 SHA-256 을 계산해 활동 기록에 남깁니다 (큰 파일은 디스크를 한동안 씀)." },
            new Item { Key = "hidehidden", Name = "숨김 파일 감추기", Desc = "숨김 속성이거나 . 으로 시작하는 파일 · 폴더를 모든 프로토콜의 목록에서 뺍니다 (이름을 알면 여전히 열 수 있음)." },
        };
        public static bool On(string key) => Kit.GetBool("lab." + key, false);
        public static void Set(string key, bool on) => Kit.Set("lab." + key, on);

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
