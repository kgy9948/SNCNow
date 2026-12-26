// 로그인하기 전에 켜진 서버 (화면 없이, 작업 스케줄러가 켬) 와 그 서버에 붙는 창
//   · 뒤에서 도는 쪽: 설정(server.json)대로 서버를 켜고, 이름 있는 파이프로 상태만 알려 줌. 받는 명령은 셋뿐 — status · kick · (그 밖은 거절)
//   · 창 쪽: 그 서버가 있으면 스스로 켜지 않고 붙어서 상태 · 접속 · 활동을 그대로 보여 줌. 설정은 전처럼 server.json 에 적으면 서버가 다시 읽음
//   · 창이 켜 둔 서버가 있을 때 뒤쪽 서버가 켜지면 창이 포트를 넘겨주고, 뒤쪽 서버가 없어지면 창이 이어받음
using System;
using System.Collections.Generic;
using System.IO;
using System.IO.Pipes;
using System.Linq;
using System.Net.NetworkInformation;
using System.Runtime.InteropServices;
#if !LINUX
using System.Security.AccessControl;
#endif
using System.Security.Principal;
using System.Text;
using System.Threading;
using NowKit;

namespace NowNet
{
    public static class Background
    {
#if LINUX
        static string Lock => LocalLink.Scoped("background"); static string Pipe => Path.Combine(Kit.RuntimeDir, Lock + ".sock");
        public static bool Up => !_serving && RunLock.Held(Lock);
#else
        static string Pipe => LocalLink.Scoped("background").Substring(6);   // "Local\" 를 뺀 이름 (로그인 전 세션과 창의 세션이 달라도 같음)
        [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)] static extern bool WaitNamedPipe(string name, int ms);
        /// <summary>뒤에서 도는 서버가 있나 (다른 프로세스)</summary>
        public static bool Up => !_serving && (WaitNamedPipe(@"\\.\pipe\" + Pipe, 1) || Marshal.GetLastWin32Error() != 2);
#endif

        // ═══════════ 뒤에서 도는 쪽 ═══════════
        static bool _serving; static long _seq; static readonly List<(long n, Hub.Ev e)> _log = new List<(long, Hub.Ev)>();
        static readonly ManualResetEvent _done = new ManualResetEvent(false);

        public static int Run()
        {
            if (!Roles.Server) return 0;
            if (Up) return 0;
#if LINUX
            using var mine = RunLock.Hold(Lock); if (mine == null) return 0; try { File.Delete(Pipe); } catch (IOException) { }
#endif
            _serving = true; LocalLink.HashOnly = true; Cert.MachineKeys = true;
            Kit.Log("뒤에서 도는 서버 시작 (세션 " + System.Diagnostics.Process.GetCurrentProcess().SessionId + ")");
            Hub.Config = ServerConfig.Load();
            Hub.Logged += e => { lock (_log) { _log.Add((++_seq, e)); if (_log.Count > 500) _log.RemoveAt(0); } };
            for (int i = 0; i < 2; i++) new Thread(Listen) { IsBackground = true, Name = "background-pipe" }.Start();
#if LINUX
            using var term = PosixSignalRegistration.Create(PosixSignal.SIGTERM, c => { c.Cancel = true; _done.Set(); }); using var intr = PosixSignalRegistration.Create(PosixSignal.SIGINT, c => { c.Cancel = true; _done.Set(); });
#endif
            Servers.Apply();
            // 부팅 직후에는 네트워크가 아직일 수 있고, 창이 포트를 넘겨주는 데도 잠깐 걸림 → 못 켠 것만 다시
            NetworkAddressChangedEventHandler net = (s, e) => { try { Servers.Apply(); } catch (Exception ex) { Kit.Log("네트워크 바뀜: " + ex.Message); } };
            NetworkChange.NetworkAddressChanged += net;
            using (SNCNow.Program.Watch())
                for (int i = 0; !_done.WaitOne(i < 30 ? 2000 : 15000); i++)
#if LINUX
                    if (Service.Gone()) break; else
#endif
                    try { if (Servers.Missing) Servers.Apply(); } catch (Exception ex) { Kit.Log("다시 켜기 실패: " + ex.Message); }
            NetworkChange.NetworkAddressChanged -= net; Servers.StopAll(); _serving = false;
            return 0;
        }

#if !LINUX
        static PipeSecurity Security()
        {
            var s = new PipeSecurity(); void A(WellKnownSidType t, PipeAccessRights r, AccessControlType c) => s.AddAccessRule(new PipeAccessRule(new SecurityIdentifier(t, null), r, c));
            A(WellKnownSidType.NetworkSid, PipeAccessRights.FullControl, AccessControlType.Deny);   // 다른 PC 에서는 못 붙음
            A(WellKnownSidType.LocalSystemSid, PipeAccessRights.FullControl, AccessControlType.Allow); A(WellKnownSidType.BuiltinAdministratorsSid, PipeAccessRights.FullControl, AccessControlType.Allow);
            using (var id = WindowsIdentity.GetCurrent()) s.AddAccessRule(new PipeAccessRule(id.User, PipeAccessRights.FullControl, AccessControlType.Allow));
            return s;
        }
#endif
        static void Listen()
        {
            while (!_done.WaitOne(0))
                try
                {
#if LINUX
                    using (var p = new NamedPipeServerStream(Pipe, PipeDirection.InOut, 2, PipeTransmissionMode.Byte, PipeOptions.Asynchronous | PipeOptions.CurrentUserOnly))
#else
                    using (var p = new NamedPipeServerStream(Pipe, PipeDirection.InOut, 2, PipeTransmissionMode.Byte, PipeOptions.Asynchronous, 4096, 65536, Security()))
#endif
                    {
                        p.WaitForConnection();
                        var b = new byte[200]; int n = 0;
                        while (n < b.Length && Array.IndexOf(b, (byte)'\n', 0, n) < 0) { var t = p.ReadAsync(b, n, b.Length - n); if (!t.Wait(2000) || t.Result == 0) { n = 0; break; } n += t.Result; }
                        if (n == 0) continue;
                        var o = new UTF8Encoding(false).GetBytes(Answer(Encoding.ASCII.GetString(b, 0, n).Trim()) + "\n");
                        if (p.WriteAsync(o, 0, o.Length).Wait(5000)) 
#if LINUX
                            Thread.Sleep(20);
#else
                            p.WaitForPipeDrain();
#endif

                    }
                }
                catch (Exception ex) { if (!(ex.GetBaseException() is IOException)) Kit.Log("상태 알리기: " + ex.GetBaseException().Message); Thread.Sleep(200); }
        }
        static string Answer(string q)
        {
            var w = q.Split(' ');
            if (w[0] == "kick" && w.Length == 2 && int.TryParse(w[1], out int id)) { if (Hub.Sessions.TryGetValue(id, out var s)) try { s.Kick?.Invoke(); } catch { } return "{}"; }
            if (w[0] != "status" || w.Length != 2 || !long.TryParse(w[1], out long since)) return "{\"error\":\"unknown\"}";
            List<object> ev; long last; lock (_log) { ev = _log.Where(x => x.n > since).Select(x => (object)MiniJson.O("t", (double)x.e.At.Ticks / 1e4, "p", x.e.Proto, "u", x.e.User, "r", x.e.Remote, "x", x.e.Text)).ToList(); last = _seq; }
            return MiniJson.Write(MiniJson.O("v", 1.0, "version", Kit.Version, "seq", (double)last, "events", ev,
                "servers", Servers.All.Select(l => (object)MiniJson.O("name", l.Name, "up", l == Servers.Now ? Servers.Now.Shared : l.Running, "error", l.Running ? null : l.Error)).ToList(),
                "sessions", Hub.Sessions.Values.Select(x => (object)MiniJson.O("id", (double)x.Id, "p", x.Proto, "u", x.User, "r", x.Remote, "t", (double)x.Since.Ticks / 1e4, "up", (double)x.Up, "down", (double)x.Down, "do", x.Doing, "aux", x.Aux)).ToList()));
        }

        // ═══════════ 창 쪽 ═══════════
        /// <summary>창이 뒤쪽 서버에 붙어 있음 → 이 프로세스는 서버를 켜지 않음</summary>
        public static bool Attached { get; private set; } /// <summary>붙은 서버의 버전</summary>
        public static string Version { get; private set; } = "";
        static Dictionary<string, (bool up, string err)> _st = new Dictionary<string, (bool, string)>();
        static Timer _tick; static int _miss; static long _last; static readonly object L = new object();
        public static event Action Changed;
        public static bool IsUp(string name) { lock (L) return _st.TryGetValue(name, out var x) && x.up; }
        public static string Error(string name) { lock (L) return _st.TryGetValue(name, out var x) ? x.err : null; }

        /// <summary>창을 만들기 전에 한 번 + 1초마다: 뒤쪽 서버를 찾고, 있으면 붙음</summary>
        /// <summary>창이 보이지 않음 → 10초에 한 번만 봄</summary>
        public static bool Idle; static int _n;
        public static void Follow() { Tick(); _tick = new Timer(_ => { if (Idle && ++_n % 10 != 0) return; if (!Monitor.TryEnter(_follow)) return; try { Tick(); } catch (Exception ex) { Kit.Log("뒤쪽 서버 보기: " + ex.Message); } finally { Monitor.Exit(_follow); } }, null, 1000, 1000); }
        static readonly object _follow = new object();
        public static void Unfollow() { _tick?.Dispose(); _tick = null; }

        static object Ask(string q)
        {
#if LINUX
            using (var p = new NamedPipeClientStream(".", Pipe, PipeDirection.InOut, PipeOptions.Asynchronous | PipeOptions.CurrentUserOnly))
#else
            using (var p = new NamedPipeClientStream(".", Pipe, PipeDirection.InOut, PipeOptions.Asynchronous, TokenImpersonationLevel.Identification))
#endif
            {
                p.Connect(300); var b = Encoding.ASCII.GetBytes(q + "\n"); p.Write(b, 0, b.Length);
                using (var m = new MemoryStream())
                {
                    var r = new byte[16384]; while (m.Length < 4 << 20) { var t = p.ReadAsync(r, 0, r.Length); if (!t.Wait(3000)) throw new TimeoutException(); if (t.Result == 0) break; m.Write(r, 0, t.Result); if (r[t.Result - 1] == '\n') break; }
                    return MiniJson.Parse(Encoding.UTF8.GetString(m.ToArray()));
                }
            }
        }
        static void Tick()
        {
            object o = null; if (Up) try { o = Ask("status " + (Attached ? _last : 0)); } catch (Exception ex) when (ex is IOException || ex is TimeoutException || ex is AggregateException || ex is UnauthorizedAccessException) { }
            if (o == null || MiniJson.Num(o, 0, "v") != 1)
            {
                if (!Attached || ++_miss < 3) return;
                // 뒤쪽 서버가 없어짐 (로그인 전 시작을 껐거나 멈춤) → 창이 이어받음
                Attached = false; _miss = 0; lock (L) _st.Clear(); Hub.Sessions.Clear();
                Kit.Log("뒤에서 도는 서버가 없어짐 → 창이 이어받음"); Servers.Apply(); Changed?.Invoke(); return;
            }
            _miss = 0;
            if (!Attached)
            {
                Servers.StopAll();   // 창이 켜 둔 것이 있으면 포트를 넘겨줌
                Attached = true; lock (Hub.Events) Hub.Events.Clear(); Kit.Log("뒤에서 도는 서버에 붙음"); LocalLink.Token();
            }
            Version = MiniJson.Str(o, "version") ?? ""; bool first = _last == 0; _last = (long)MiniJson.Num(o, 0, "seq");
            DateTime At(object x) => new DateTime((long)(MiniJson.Num(x, 0, "t") * 1e4));
            bool ch = false;
            lock (L)
                foreach (var s in MiniJson.Arr(MiniJson.Get(o, "servers")) ?? new List<object>())
                { var k = MiniJson.Str(s, "name") ?? ""; var v = (MiniJson.Bool(s, false, "up"), MiniJson.Str(s, "error")); if (!_st.TryGetValue(k, out var old) || !old.Equals(v)) { _st[k] = v; ch = true; } }
            var live = new HashSet<int>();
            foreach (var s in MiniJson.Arr(MiniJson.Get(o, "sessions")) ?? new List<object>())
            {
                int id = (int)MiniJson.Num(s, 0, "id"); live.Add(id);
                var x = Hub.Sessions.GetOrAdd(id, _ => new Hub.Session { Id = id, Kick = () => ThreadPool.QueueUserWorkItem(__ => { try { Ask("kick " + id); } catch { } }) });
                x.Proto = MiniJson.Str(s, "p") ?? ""; x.User = MiniJson.Str(s, "u") ?? ""; x.Remote = MiniJson.Str(s, "r") ?? ""; x.Since = At(s); x.Up = (long)MiniJson.Num(s, 0, "up"); x.Down = (long)MiniJson.Num(s, 0, "down"); x.Doing = MiniJson.Str(s, "do") ?? ""; x.Aux = MiniJson.Bool(s, false, "aux");
            }
            foreach (var id in Hub.Sessions.Keys.Where(k => !live.Contains(k)).ToList()) Hub.Sessions.TryRemove(id, out _);
            foreach (var e in MiniJson.Arr(MiniJson.Get(o, "events")) ?? new List<object>())
                Hub.Mirror(new Hub.Ev { At = At(e), Proto = MiniJson.Str(e, "p") ?? "", User = MiniJson.Str(e, "u") ?? "", Remote = MiniJson.Str(e, "r") ?? "", Text = MiniJson.Str(e, "x") ?? "" }, !first);
            if (ch) { Servers.Notify(); Changed?.Invoke(); }
        }
    }
}
