// 서버 쪽 ↔ 파일 전송 쪽을 짝짓기 없이 잇기: 이 PC 의 SNCNow 만 아는 토큰.
//   · 토큰은 data\local-link.dat 에 Windows 계정으로 암호화(DPAPI)해 둠 → 창 · 명령줄(SNCNow ls "이 PC") 이 함께 씀
//   · 서버는 127.0.0.1 에서 온 연결일 때만 받음
//   · 서버가 켜져 있는지는 이름 있는 뮤텍스로 알림 (창 · serve 어느 쪽이 켰든)
using System;
using System.IO;
using System.Security.Cryptography;
using System.Text;
using System.Threading;
using NowKit;

namespace NowNet
{
    public static class LocalLink
    {
        static readonly object L = new object();
#if LINUX
        const DataProtectionScope Scope = DataProtectionScope.LocalMachine;   // 나만 열 수 있는 폴더의 파일. 열쇠고리를 쓰면 켤 때마다 암호를 물을 수 있음
#else
        const DataProtectionScope Scope = DataProtectionScope.CurrentUser;
#endif
        static string FilePath => Path.Combine(Kit.DataDir, "local-link.dat");
        static string _tok; static DateTime _at;
#if LINUX
        static IDisposable _serving;
#else
        static Mutex _serving;
#endif

        static string Read()
        {
            if (!File.Exists(FilePath)) return null;
            var at = File.GetLastWriteTimeUtc(FilePath);
            if (_tok != null && at == _at) return _tok;
            _tok = Encoding.ASCII.GetString(ProtectedData.Unprotect(File.ReadAllBytes(FilePath), null, Scope)); _at = at;
            return _tok;
        }

        /// <summary>토큰 (없으면 만듦). 읽지 못하면 null</summary>
        public static string Token()
        {
            lock (L)
            {
                if (HashOnly) return null;
                try { var t = Read(); if (t != null) { SaveHash(t); return t; } } catch (Exception ex) { Kit.Log("local-link 읽기 실패 → 새로 만듦: " + ex.Message); }
                try
                {
                    var b = new byte[32]; using (var g = RandomNumberGenerator.Create()) g.GetBytes(b);
                    var t = "loc1." + Convert.ToBase64String(b).TrimEnd('=').Replace('+', '-').Replace('/', '_');
                    File.WriteAllBytes(FilePath, ProtectedData.Protect(Encoding.ASCII.GetBytes(t), null, Scope));
                    _tok = t; _at = File.GetLastWriteTimeUtc(FilePath); SaveHash(t);
                    return t;
                }
                catch (Exception ex) { Kit.Log("local-link 만들기 실패: " + ex.Message); return null; }
            }
        }

        /// <summary>로그인 전에 도는 서버: Windows 암호가 없어 토큰을 풀 수 없음 → 토큰의 SHA-256 만 보고 맞춰 봄 (토큰을 새로 만들지도 않음)</summary>
        internal static bool HashOnly;
        static string HashPath => FilePath + ".sha256";
        static string _saved;
        static void SaveHash(string t) { if (_saved == t) return; try { var h = User.HashToken(t); if (!File.Exists(HashPath) || File.ReadAllText(HashPath) != h) File.WriteAllText(HashPath, h); _saved = t; } catch (Exception ex) { Kit.Log("local-link 확인 값: " + ex.Message); } }

        public static bool Match(string t)
        {
            if (HashOnly)
            {
                string want; try { want = File.ReadAllText(HashPath); } catch { return false; }
                var got = User.HashToken(t); int x = want.Length ^ got.Length; for (int i = 0; i < Math.Min(want.Length, got.Length); i++) x |= want[i] ^ got[i]; return x == 0;
            }
            var own = Token(); if (own == null || t == null || t.Length != own.Length) return false;
            int d = 0; for (int i = 0; i < own.Length; i++) d |= own[i] ^ t[i];
            return d == 0;
        }

        /// <summary>데이터 폴더마다 다른 이름 (포터블 여러 개를 따로 켤 수 있게)</summary>
        public static string Scoped(string name)
        {
            using (var h = SHA256.Create())
                return @"Local\NAMU.LABS.SNCNow." + name + "." + BitConverter.ToString(h.ComputeHash(Encoding.UTF8.GetBytes(Kit.DataDir.TrimEnd('\\').ToLowerInvariant())), 0, 6).Replace("-", "");
        }

        internal static void Serving(bool on)
        {
            lock (L)
            {
                if (on && _serving == null) { 
#if LINUX
                    _serving = RunLock.Hold(Scoped("server"));
#else
                    try { _serving = new Mutex(false, Scoped("server")); } catch { }
#endif
                }
                else if (!on && _serving != null) { _serving.Dispose(); _serving = null; }
            }
        }

        /// <summary>이 PC 의 SNCNow 서버가 켜져 있나 (이 프로세스 또는 다른 프로세스)</summary>
        public static bool Up
        {
            get
            {
                if (_serving != null || Background.Attached || Background.Up) return true;
#if LINUX
                return RunLock.Held(Scoped("server"));
#else
                try { if (Mutex.TryOpenExisting(Scoped("server"), out var m)) { m.Dispose(); return true; } return false; }
                catch (UnauthorizedAccessException) { return true; }   // 관리자 권한으로 켠 서버
                catch { return false; }
#endif
            }
        }

        public static string OwnFp { get { try { return "SHA256 " + Cert.Fingerprint(); } catch { return ""; } } }
        public static bool IsOwn(string host, int port, string fp) => (host == "127.0.0.1" || host == "::1" || host == "localhost") && port == Hub.Config.NowPort && Up && fp == OwnFp;
    }
}
