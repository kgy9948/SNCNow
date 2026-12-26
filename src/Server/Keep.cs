// 덮어쓰는 동안 앞의 파일을 지킴: 옆에 숨겨 두었다가 새 것을 다 받으면 지우고, 끊긴 채 3분 안에 이어지지 않으면 눈에 보이게 돌려놓음
//   올리는 중인 파일은 제 이름 그대로 있음 (끊긴 뒤 이어 올리는 프로그램이 크기를 보고 이어 갈 수 있게)
//   앱이 도중에 꺼져도 잃지 않게 <설정 폴더>\aside 에 무엇을 어디에 두었는지 적어 두고, 다음에 서버를 켤 때 마저 처리
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Runtime.InteropServices;
using System.Security.AccessControl;
using System.Text;
using System.Threading;
using NowKit;

namespace NowNet
{
    public static class Keep
    {
        public const string Ext = ".syncpier~";
        /// <summary>끊긴 뒤 이어 올리기를 기다리는 시간</summary>
        public static int GraceMs = int.TryParse(Environment.GetEnvironmentVariable("SNCNOW_GRACE_MS"), out var g) ? g : 180000;

        sealed class Rec
        {
            public string Real, Aside, Journal, User = ""; public int Attr; public bool Copied, Busy = true;
            public long PartSize, PartTime; public Timer Wait;
        }
        static readonly object L = new object();
#if LINUX
        const string Pre = ".";
        static readonly Dictionary<string, Rec> Waiting = new Dictionary<string, Rec>(StringComparer.Ordinal);
#else
        const string Pre = "~";
        static readonly Dictionary<string, Rec> Waiting = new Dictionary<string, Rec>(StringComparer.OrdinalIgnoreCase);
#endif
        static string Dir => Path.Combine(Kit.DataDir, "aside");

        // ───────── 열기 ─────────
        /// <summary>있던 파일(내용 있음)을 처음부터 새로 쓰려고 엶. open = 그 자리의 파일을 여는 방법</summary>
        internal static LimitedFileStream Over(string real, string user, Func<string, FileMode, LimitedFileStream> open)
        {
            Rec r = Resume(real);
            if (r != null)   // 조금 전에 끊긴 올리기의 조각: 지킬 것은 이미 옆에 있음
                try { return Watch(open(real, FileMode.Truncate), r); } catch { Park(r); throw; }
            using (open(real, FileMode.Open)) { }   // 쓸 수 없는 파일(읽기 전용 · 다른 프로그램이 잠금)이면 아무것도 건드리지 않고 여기서 멈춤
            r = new Rec { Real = real, User = user, Aside = Path.Combine(Path.GetDirectoryName(real), Pre + Guid.NewGuid().ToString("N").Substring(0, 8) + Ext) };
            LimitedFileStream f = null;
            if (Movable(real, r))
            {
                Write(r);
                try { Rename(real, r.Aside); } catch (Exception ex) when (ex is IOException || ex is UnauthorizedAccessException) { r.Copied = true; }   // 다른 프로그램이 열어 둠 → 복사로
                if (!r.Copied)
                {
                    try { f = open(real, FileMode.CreateNew); }
                    catch { Rename(r.Aside, real); Forget(r); throw; }
                    try { Dress(r, f); } catch (Exception ex) { Kit.Log("권한 옮기기: " + ex.Message); }
                    Hide(r.Aside, true); return Watch(f, r);
                }
            }
            r.Copied = true; Copy(real, r);
            try { return Watch(open(real, FileMode.Truncate), r); } catch { TryDelete(r.Aside); Forget(r); throw; }
        }
        /// <summary>이어 쓰려고 엶: 끊긴 올리기를 잇는 것이면 다 받았을 때 앞의 파일을 치움</summary>
        internal static LimitedFileStream Again(string real, Func<LimitedFileStream> open)
        {
            var r = Resume(real); if (r == null) return open(); try { return Watch(open(), r); } catch { Park(r); throw; }
        }
        static LimitedFileStream Watch(LimitedFileStream f, Rec r) { f.Closed = done => { if (done) Drop(r); else Park(r); }; return f; }
        /// <summary>이 파일이 다 오기를 기다리며 앞의 것을 지키는 중인가</summary>
        public static bool Guarding(FileStream f) => (f as LimitedFileStream)?.Closed != null;

        static Rec Resume(string real)
        {
            Rec r; lock (L)
            {
                if (!Waiting.TryGetValue(real, out r)) return null;
                Waiting.Remove(real); r.Wait?.Dispose(); r.Wait = null; r.Busy = true;
            }
            try { var i = new FileInfo(real); if (i.Exists && i.Length == r.PartSize && i.LastWriteTimeUtc.Ticks == r.PartTime) return r; } catch (IOException) { }
            Settle(r); return null;   // 그 사이 다른 것이 그 이름을 씀 → 조각이 아니라 지킬 파일
        }

        // ───────── 끝 ─────────
        static void Drop(Rec r)
        {
            if (TryDelete(r.Aside)) { Forget(r); return; }
            r.Real = ""; Write(r);   // 지금은 못 지움(백신 · 색인): 다음에 켤 때
        }
        static void Park(Rec r)
        {
            try { var i = new FileInfo(r.Real); if (i.Exists) { r.PartSize = i.Length; r.PartTime = i.LastWriteTimeUtc.Ticks; } } catch (IOException) { }
            Rec old; lock (L) { Waiting.TryGetValue(r.Real, out old); Waiting[r.Real] = r; r.Busy = false; r.Wait = new Timer(_ => { lock (L) { if (r.Busy || !Waiting.TryGetValue(r.Real, out var x) || x != r) return; Waiting.Remove(r.Real); r.Busy = true; } Settle(r); }, null, GraceMs, Timeout.Infinite); }
            if (old != null && old != r) { old.Wait?.Dispose(); Settle(old); }
        }
        /// <summary>더 기다리지 않음 (서버를 멈출 때)</summary>
        public static void SettleAll() { List<Rec> l; lock (L) { l = Waiting.Values.ToList(); Waiting.Clear(); foreach (var r in l) { r.Busy = true; r.Wait?.Dispose(); } } foreach (var r in l) Settle(r); }

        static void Settle(Rec r)
        {
            try
            {
                if (!File.Exists(r.Aside)) { Forget(r); return; }
                Hide(r.Aside, false, r.Attr);
                bool back = !File.Exists(r.Real); string to = back ? r.Real : Free(r.Real);
                Rename(r.Aside, to); Forget(r);
#if LINUX
                bool bin = !back && Hub.Config.Recycle && Bin.Recycle(new[] { to }).Count == 0;
#else
                bool bin = false;   // 휴지통이 없거나 꽉 찬 드라이브에서는 Windows 가 묻지 않고 아주 지움 → 옆에 남김
#endif
                Hub.Event("", r.User, "", (bin ? "올리기가 끊겨 앞의 파일을 휴지통에 남김: " : back ? "올리기가 끊겨 앞의 파일을 되돌림: " : "올리기가 끊겨 앞의 파일을 옆에 남김: ") + Path.GetFileName(to));
            }
            catch (Exception ex) { Kit.Log("앞의 파일 돌려놓기 실패 (다음에 켤 때 다시): " + r.Aside + " — " + ex.Message); }
        }

        /// <summary>지난번에 도중에 꺼진 것을 마저 처리. 서버를 켤 때 한 번</summary>
        public static void Recover()
        {
            try
            {
                if (!Directory.Exists(Dir)) return;
                foreach (var j in Directory.GetFiles(Dir, "*.json"))
                {
                    var o = MiniJson.Parse(File.ReadAllText(j, Encoding.UTF8)); int pid = (int)MiniJson.Num(o, 0, "pid");
                    if (Alive(pid, (long)MiniJson.Num(o, 0, "start"))) continue;
                    var r = new Rec { Real = MiniJson.Str(o, "real") ?? "", Aside = MiniJson.Str(o, "aside") ?? "", User = MiniJson.Str(o, "user") ?? "", Attr = (int)MiniJson.Num(o, 0, "attr"), Journal = j };
                    if (!r.Aside.EndsWith(Ext)) { TryDelete(j); continue; }
                    if (r.Real.Length == 0) Drop(r); else Settle(r);
                }
            }
            catch (Exception ex) { Kit.Log("지난 올리기 정리 실패: " + ex.Message); }
        }
        static bool Alive(int pid, long start)
        {
            if (pid <= 0) return false;
            try { using (var p = Process.GetProcessById(pid)) return Math.Abs((p.StartTime.ToUniversalTime() - new DateTime(1970, 1, 1, 0, 0, 0, DateTimeKind.Utc)).TotalSeconds - start) < 3; }
            catch (ArgumentException) { return false; } catch (Exception) { return true; }
        }

        // ───────── 적어 두기 ─────────
        static long _start;
        static void Write(Rec r)
        {
            int pid; using (var p = Process.GetCurrentProcess()) { pid = p.Id; if (_start == 0) _start = (long)(p.StartTime.ToUniversalTime() - new DateTime(1970, 1, 1, 0, 0, 0, DateTimeKind.Utc)).TotalSeconds; }
            if (r.Journal == null) r.Journal = Path.Combine(Dir, Guid.NewGuid().ToString("N") + ".json");
            Directory.CreateDirectory(Dir);
            using (var f = new FileStream(r.Journal, FileMode.Create, FileAccess.Write))   // 디스크까지 (전원이 나가도)
            { var b = Encoding.UTF8.GetBytes(MiniJson.Write(MiniJson.O("real", r.Real, "aside", r.Aside, "user", r.User, "attr", (double)r.Attr, "pid", (double)pid, "start", (double)_start))); f.Write(b, 0, b.Length); f.Flush(true); }
        }
        static void Forget(Rec r) { if (r.Journal != null) TryDelete(r.Journal); }
        static bool TryDelete(string p)
        {
            for (int i = 0; i < 4; i++) try { if (!File.Exists(p)) return true;
#if !LINUX
                    File.SetAttributes(p, FileAttributes.Normal);
#endif
                    File.Delete(p); return true; } catch (Exception ex) when (ex is IOException || ex is UnauthorizedAccessException) { Thread.Sleep(30); }
            return false;
        }

        static void Copy(string real, Rec r)
        {
            long size = new FileInfo(real).Length;
            foreach (var at in new[] { r.Aside, Path.Combine(Dir, Path.GetFileName(r.Aside)) })
            {
                r.Aside = at; Directory.CreateDirectory(Dir);
                try { if (new DriveInfo(at.StartsWith(Dir) ? Path.GetPathRoot(Path.GetFullPath(Dir)) : Root(real)).AvailableFreeSpace < size) throw new IOException("space"); } catch (ArgumentException) { }   // 네트워크 경로: 해 보고 알게 됨
                catch (IOException) { continue; }
                Write(r);
                try { File.Copy(real, at); Hide(at, true); return; } catch (Exception ex) when (ex is IOException || ex is UnauthorizedAccessException) { TryDelete(at); }
            }
            Forget(r); throw new VfsException(VErr.Failure, "Not enough space to keep the current file until the upload is complete");
        }
        internal static string Free(string path)
        {
            string dir = Path.GetDirectoryName(path), n = Path.GetFileName(path); int dot = n.LastIndexOf('.'); if (dot <= 0) dot = n.Length;
            string a = n.Substring(0, dot), e = n.Substring(dot); while (Encoding.UTF8.GetByteCount(a) > 200) a = a.Substring(0, a.Length - 1);
            for (int i = 2; ; i++) { var q = Path.Combine(dir, a + " (" + i + ")" + e); if (!File.Exists(q) && !Directory.Exists(q)) return q; }
        }

#if LINUX
        static string Root(string p) => p;
        static bool Movable(string real, Rec r) { var s = Nix.Stat(real); if (s == null) return false; r.Attr = (int)(s.Value.Mode & 0x1FF); return s.Value.Links == 1 && Nix.CanWrite(Path.GetDirectoryName(real)); }
        static void Rename(string a, string b) { try { if (Nix.RenameNew(a, b)) return; throw new IOException("exists"); } catch (IOException ex) when ((ex.HResult & 0xFFFF) == 18) { File.Copy(a, b); File.Delete(a); } }
        static void Hide(string p, bool on, int attr = 0) { }
        static void Dress(Rec r, FileStream f)
        {
            try { File.SetUnixFileMode(f.SafeFileHandle, (UnixFileMode)r.Attr); } catch (Exception ex) when (ex is IOException || ex is UnauthorizedAccessException) { }
            if (Nix.Stat(r.Aside) is { } o && Nix.Stat(r.Real) is { } n && (o.Uid != n.Uid || o.Gid != n.Gid)) Nix.Chown(r.Real, o.Uid, o.Gid);
        }
#else
        static string Root(string p) => Path.GetPathRoot(p);
        static void Rename(string a, string b) => File.Move(a, b);
        static void Hide(string p, bool on, int attr = 0)
        {
            try { File.SetAttributes(p, on ? File.GetAttributes(p) | FileAttributes.Hidden : attr != 0 ? (FileAttributes)attr : File.GetAttributes(p) & ~FileAttributes.Hidden); } catch (Exception ex) when (ex is IOException || ex is UnauthorizedAccessException || ex is ArgumentException) { }
        }
        const FileAttributes Cloud = (FileAttributes)0x441000;   // 내려받지 않은 OneDrive 파일: 링크가 아님
        /// <summary>이름만 바꿔 옆에 둘 수 있나. 링크 · 하드 링크 · 암호화한 파일은 새 파일로 바꾸면 성질이 사라지므로 그 자리에 쓰고 앞의 것은 복사</summary>
        static bool Movable(string real, Rec r)
        {
            var a = File.GetAttributes(real); r.Attr = (int)(a & (FileAttributes.Hidden | FileAttributes.System | FileAttributes.Archive | FileAttributes.NotContentIndexed)); if (r.Attr == 0) r.Attr = (int)FileAttributes.Normal;
            if ((a & FileAttributes.Encrypted) != 0 || (a & FileAttributes.ReparsePoint) != 0 && (a & Cloud) == 0) return false;
            using (var f = new FileStream(real, FileMode.Open, FileAccess.Read, FileShare.ReadWrite | FileShare.Delete)) return !GetFileInformationByHandle(f.SafeFileHandle, out var i) || i.Links <= 1;
        }
        /// <summary>앞의 파일에 따로 준 권한 · 숨김 · 만든 때를 새 파일에도</summary>
        static void Dress(Rec r, FileStream f)
        {
            var i = new FileInfo(r.Aside); File.SetCreationTimeUtc(r.Real, i.CreationTimeUtc); if ((r.Attr & 6) != 0) File.SetAttributes(r.Real, (FileAttributes)r.Attr);
            var s = File.GetAccessControl(r.Aside, AccessControlSections.Access);
            if (!s.AreAccessRulesProtected && s.GetAccessRules(true, false, typeof(System.Security.Principal.SecurityIdentifier)).Count == 0) return;
            var n = new FileSecurity(); n.SetSecurityDescriptorBinaryForm(s.GetSecurityDescriptorBinaryForm(), AccessControlSections.Access); File.SetAccessControl(r.Real, n);
        }
        [StructLayout(LayoutKind.Sequential)] struct BHFI { public uint Attr; public long C, A, W; public uint Vol, SizeH, SizeL, Links, IdH, IdL; }
        [DllImport("kernel32.dll", SetLastError = true)] static extern bool GetFileInformationByHandle(Microsoft.Win32.SafeHandles.SafeFileHandle h, out BHFI i);
#endif

        // ───────── 옮기기 · 복사로 바꿔 끼울 때 ─────────
        /// <summary>덮일 파일 · 폴더를 잠깐 옆으로. 일이 되면 Commit(휴지통 또는 지우기), 안 되면 Dispose 가 되돌려 놓음</summary>
        internal sealed class Hold : IDisposable
        {
            readonly string _real, _aside; readonly bool _dir; Rec _r; bool _ok;
            public Hold(string real)
            {
                _real = real; _dir = Directory.Exists(real); _aside = Path.Combine(Path.GetDirectoryName(real), Pre + Guid.NewGuid().ToString("N").Substring(0, 8) + Ext);
                if (!_dir) { _r = new Rec { Real = real, Aside = _aside }; try { _r.Attr = (int)File.GetAttributes(real); } catch (IOException) { } Write(_r); }
                try { Move(_real, _aside); } catch { if (_r != null) Forget(_r); throw; }
            }
            void Move(string a, string b) { if (_dir) Directory.Move(a, b); else File.Move(a, b); }
            public void Commit()
            {
                _ok = true; bool sent = false;
                if (Hub.Config.Recycle) try { var n = Free(_real); Move(_aside, n); if (_r != null) Forget(_r); sent = Recycle.Send(n); if (!sent) { if (_dir) Directory.Delete(n, true); else TryDelete(n); } return; } catch (Exception ex) when (ex is IOException || ex is UnauthorizedAccessException) { if (sent) return; }
                try { if (_dir) Directory.Delete(_aside, true); else if (!TryDelete(_aside)) { _r.Real = ""; Write(_r); return; } } catch (Exception ex) when (ex is IOException || ex is UnauthorizedAccessException) { Kit.Log("덮인 것 지우기 실패: " + ex.Message); }
                if (_r != null) Forget(_r);
            }
            public void Dispose()
            {
                if (_ok) return; _ok = true;
                try { if (Directory.Exists(_real)) Directory.Delete(_real, true); else if (File.Exists(_real)) File.Delete(_real); Move(_aside, _real); if (_r != null) Forget(_r); } catch (Exception ex) when (ex is IOException || ex is UnauthorizedAccessException) { Kit.Log("되돌리기 실패: " + _aside + " — " + ex.Message); }
            }
        }
    }
}
