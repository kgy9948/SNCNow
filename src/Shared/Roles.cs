// 이 PC 에서 쓸 기능: 서버 · 클라이언트(파일 전송) · 둘 다.
//   · data\role.json 한 파일에만 적고, 창 · 명령줄 · serve 가 모두 이것을 봄 (다른 쪽이 바꾸면 바로 따라감)
//   · 서버를 끌 때: 먼저 '꺼짐 + 치울 것이 남음' 을 저장하고 그다음에 멈춤 → 중간에 꺼져도 다음에 켤 때 서버가 되살아나지 않고, 남은 것을 이어서 치움
//   · 로그온 자동 실행 · 방화벽 규칙은 '이 exe 것' 만 치우고, 무엇이 있었는지 적어 두었다가 다시 켜면 되돌림
//   · 사용자 · 폴더 · 포트 · 사이트 같은 설정은 어느 쪽을 꺼도 그대로 둠
using System;
using System.Collections.Generic;
using System.IO;
using System.Text;
using NowKit;

namespace NowNet
{
    public static class Roles
    {
        sealed class State
        {
            public bool Server = true, Client = true;
            /// <summary>처음 켰을 때 무엇으로 쓸지 물어볼 차례 (1.1.0 부터 새로 설치한 PC)</summary>
            public bool Ask;
            /// <summary>서버를 끌 때 치운 자동 실행 방식 (Sys.MyAuto, 1.1.0 은 task · uac) 과 방화벽 규칙 — 다시 켤 때 되돌림</summary>
            public string Auto = ""; public bool Fw;
            /// <summary>서버는 껐지만 아직 치우지 못한 것이 있을 수 있음</summary>
            public bool Cleanup;
        }
        static readonly object L = new object();
        static State _s = new State();
        static string FilePath => Path.Combine(Kit.DataDir, "role.json");

        public static bool Server => _s.Server;
        public static bool Client => _s.Client;
        public static bool Ask => _s.Ask;
        public static string Name => _s.Server ? _s.Client ? "both" : "server" : "client";
        /// <summary>끌 때 다 치우지 못했거나, 다시 켤 때 다 되돌리지 못함</summary>
        public static bool Pending => _s.Server ? _s.Auto.Length > 0 || _s.Fw : _s.Cleanup;
        /// <summary>다른 프로세스가 바꾼 것을 읽었을 때 (감시 스레드에서 부름)</summary>
        public static event Action Changed;

        static State Read(string p)
        {
            try
            {
                if (!File.Exists(p)) return null;
                var o = MiniJson.Parse(File.ReadAllText(p, Encoding.UTF8));
                if (MiniJson.Obj(o) == null || MiniJson.Get(o, "server") == null || MiniJson.Get(o, "client") == null) return null;
                var s = new State { Server = MiniJson.Bool(o, true, "server"), Client = MiniJson.Bool(o, true, "client"), Ask = MiniJson.Bool(o, false, "ask"), Auto = MiniJson.Str(o, "autostart") ?? "", Fw = MiniJson.Bool(o, false, "firewall"), Cleanup = MiniJson.Bool(o, false, "cleanup") };
                if (Sys.ParseAuto(s.Auto) == null) s.Auto = "";
                return s.Server || s.Client ? s : null;
            }
            catch { return null; }
        }
        static void Save()
        {
            var p = FilePath; var tmp = p + ".tmp";
            File.WriteAllText(tmp, MiniJson.Write(MiniJson.O("server", _s.Server, "client", _s.Client, "ask", _s.Ask, "autostart", _s.Auto, "firewall", _s.Fw, "cleanup", _s.Cleanup)), new UTF8Encoding(false));
            for (int i = 0; ; i++)
                try { if (File.Exists(p)) File.Replace(tmp, p, p + ".bak"); else File.Move(tmp, p); return; }
                catch (IOException) when (i < 20) { System.Threading.Thread.Sleep(25); }   // 다른 SNCNow 가 막 읽는 중
        }

        /// <summary>처음 읽기. 파일이 없으면: 1.0.0 에서 쓰던 것이 있으면 둘 다 (묻지 않음), 새로 설치했으면 둘 다 + 처음 켤 때 물어봄</summary>
        public static void Load(bool create = true)
        {
            lock (L)
            {
                var s = Read(FilePath) ?? Read(FilePath + ".bak");
                if (s != null) { _s = s; return; }
                bool used = Kit.GetBool(FirstRun.DoneKey, false) || File.Exists(ServerConfig.FilePath) || File.Exists(Path.Combine(Kit.DataDir, "sites.json"));
                _s = new State { Ask = !used };
                if (create) try { Save(); } catch (Exception ex) { Kit.Log("role.json 저장 실패: " + ex.Message); }
            }
        }
        /// <summary>파일이 바뀌었으면 다시 읽고 알림</summary>
        public static void Reload()
        {
            lock (L) { var s = Read(FilePath); for (int i = 0; s == null && i < 10; i++) { System.Threading.Thread.Sleep(25); s = Read(FilePath); } if (s == null) return; bool same = s.Server == _s.Server && s.Client == _s.Client; _s = s; if (same) return; }
            Changed?.Invoke();
        }
        /// <summary>처음 물어보기를 마침 (고르지 않고 건너뛰면 둘 다)</summary>
        public static void Asked() { lock (L) { if (!_s.Ask) return; _s.Ask = false; Save(); } }

        /// <summary>처음 쓰는 PC 에서 옛 앱의 설정을 가져왔을 때: 쓰던 앱에 맞춤 (묻지 않음)</summary>
        public static void Fit(bool server, bool client) { lock (L) { if (!_s.Ask || !server && !client) return; _s = new State { Server = server, Client = client }; Save(); } }

        /// <summary>쓸 기능 바꾸기. 서버를 끄면 이 프로세스의 서버를 멈추고 자동 실행 · 방화벽 규칙까지 치움 (다른 프로세스의 서버는 role.json 을 보고 스스로 멈춤).
        /// uac = 관리자 확인 창을 띄워도 됨. 바꾼 것 자체는 늘 성공하고, 남은 일이 있으면 err 에 이유 (Pending = true)</summary>
        public static void Switch(bool server, bool client, bool uac, out string err)
        {
            if (!server && !client) throw new ArgumentException();
            err = null; bool off, on;
            lock (L)
            {
                var now = Read(FilePath); if (now != null) _s = now;
                off = _s.Server && !server; on = !_s.Server && server;
                var s = new State { Server = server, Client = client, Auto = _s.Auto, Fw = _s.Fw, Cleanup = _s.Cleanup && !server };
                if (off)
                {
                    var auto = Sys.MyAuto; if (auto != "") s.Auto = auto;   // 읽기만. 아직 되돌리지 못한 것이 있으면 그 기억을 지킴
                    s.Fw |= Sys.MyFirewall; s.Cleanup = true;
                }
                _s = s; Save();
            }
            SimSys.Crash("saved");
            Kit.Log("쓸 기능: " + Name);
            if (off) { Servers.StopAll(); SimSys.Crash("stopped"); }
            if (off || on || Pending) Finish(uac, out err);
        }

        /// <summary>남은 일 마저 하기 (끈 뒤 치우기 · 다시 켠 뒤 되돌리기). 다 했으면 true</summary>
        public static bool Finish(bool uac, out string err)
        {
            err = null;
            if (!Pending) return true;
            bool server = _s.Server, task, fw; string auto = _s.Auto;
            try
            {
                if (!server)
                {
                    Upnp.RemoveAll();   // 갑자기 꺼졌을 때 공유기에 남은 것 (기록이 없으면 아무것도 안 함)
                    AutoStart.RemoveRun();
                    task = Sys.MyTask; fw = Sys.MyFirewall;
                    if (task || fw)
                    {
                        if (Sys.Elevated) RunSystem(false, task, fw);
                        else if (uac) Admin.Run("role-system off" + (task ? " --task" : "") + (fw ? " --firewall" : ""), out err);
                        if (Sys.MyTask || Sys.MyFirewall) { err = err ?? "자동 실행 또는 방화벽 규칙을 아직 치우지 못했습니다."; return false; }
                    }
                    lock (L) { if (_s.Server) return false; _s.Cleanup = false; Save(); }
                    return true;
                }
                bool boot = Sys.ParseAuto(auto)?[0] == "boot";
                if (auto != "" && !boot && !Sys.SetAuto(auto, out err)) return false;
                task = boot && !Sys.MyTask; fw = _s.Fw && !Sys.MyFirewall;
                if (task || fw)
                {
                    if (Sys.Elevated) RunSystem(true, task, fw);
                    else if (uac) Admin.Run("role-system on" + (task ? " --task" : "") + (fw ? " --firewall" : ""), out err);
                    if (task && !Sys.MyTask || fw && !Sys.MyFirewall) { err = err ?? "전에 쓰던 자동 실행 또는 방화벽 허용을 아직 되돌리지 못했습니다."; return false; }
                }
                Forget();
                return true;
            }
            catch (Exception ex) { err = ex.Message; Kit.Log("기능 바꾸기 마무리 실패: " + ex); return false; }
        }
        /// <summary>되돌리지 않기로 함 (서버가 켜져 있을 때만)</summary>
        public static void Forget() { lock (L) { if (!_s.Server) return; _s.Auto = ""; _s.Fw = false; Save(); } }

        /// <summary>(관리자 권한으로) 자동 실행 작업 · 방화벽 규칙 치우기 / 되돌리기</summary>
        public static bool RunSystem(bool on, bool task, bool fw)
        {
            bool ok = true;
            if (task) { string e = null; ok = on ? Sys.SetAuto(_s.Auto, out e) : AutoStart.Set("off", 0, false, false, false, out e) == AutoStart.Ok; if (!ok) Console.Error.WriteLine(e); }
            if (fw) { if (on) Sys.EnsureFirewall(); else Sys.RemoveMyFirewall(); }
            return ok;
        }

        /// <summary>아직 남은 것 (명령줄 · 알림에 보임)</summary>
        public static List<string> Left()
        {
            var r = new List<string>(); if (!Pending) return r;
            if (_s.Server ? _s.Auto != "" && Sys.MyAuto == "" : Sys.MyAuto != "") r.Add("autostart");
            if (_s.Server ? _s.Fw && !Sys.MyFirewall : Sys.MyFirewall) r.Add("firewall");
            return r;
        }

        // ── 쉬운 말 ──
        public static string Label(string r) => r == "server" ? "서버만" : r == "client" ? "클라이언트만" : "둘 다";
        public const string ServerOff = "이 PC 에서는 서버 기능을 꺼 두었습니다. 켜려면: syncpier role both  (또는 설정 맨 위의 '서버 기능')";
        public const string ClientOff = "이 PC 에서는 클라이언트 기능을 꺼 두었습니다. 켜려면: syncpier role both  (또는 설정 맨 위의 '클라이언트 기능')";
    }

    /// <summary>시험용 가짜 Windows: SNCNOW_SIM=파일 이면 작업 스케줄러 · 방화벽 · 로그온 실행 · 관리자 확인을 그 JSON 파일에서만 흉내 냄 (실제 시스템은 읽지도 바꾸지도 않음)</summary>
    static class SimSys
    {
        static readonly string FilePath = Environment.GetEnvironmentVariable("SNCNOW_SIM");
        public static bool On => !string.IsNullOrEmpty(FilePath);
        /// <summary>자동 실행(작업 · Run 값)의 가짜는 옆 파일에. Main 의 첫머리에서 부름</summary>
        public static void Begin() { if (On && string.IsNullOrEmpty(Environment.GetEnvironmentVariable("NOWKIT_AUTOSTART_SIM"))) Environment.SetEnvironmentVariable("NOWKIT_AUTOSTART_SIM", Path.ChangeExtension(Path.GetFullPath(FilePath), ".auto.json")); }
        /// <summary>가짜 관리자 확인을 거쳐 다시 불린 쪽</summary>
        public static bool Elevated;
        static Dictionary<string, object> Load() { try { return MiniJson.Obj(MiniJson.Parse(File.ReadAllText(FilePath, Encoding.UTF8))) ?? new Dictionary<string, object>(); } catch { return new Dictionary<string, object>(); } }
        public static string Get(string k) => Load().TryGetValue(k, out var v) ? Convert.ToString(v) : "";
        public static void Set(string k, string v) { var d = Load(); d[k] = v; File.WriteAllText(FilePath, MiniJson.Write(d), new UTF8Encoding(false)); }
        /// <summary>시험: 이 자리에서 갑자기 꺼진 것처럼</summary>
        public static void Crash(string at) { if (On && Get("crash") == at) System.Diagnostics.Process.GetCurrentProcess().Kill(); }

        /// <summary>schtasks · netsh 흉내 (이 앱이 쓰는 명령만)</summary>
        public static int Run(string file, string args, out string o)
        {
            o = ""; Set("calls", Get("calls") + file + " " + args + "\n");
            string k = "firewall", exe = Sys.GuiExe;
            bool make = args.StartsWith("/Create") || args.Contains(" add rule "), del = args.StartsWith("/Delete") || args.Contains(" delete rule ");
            if ((make || del) && !Elevated) { o = "Access is denied."; return 1; }
            if (make) { if (args.Contains("\"" + exe + "\"") || Get(k).Length == 0) Set(k, exe); return 0; }
            if (Get(k).Length == 0) return 1;
            if (del) { Set(k, ""); return 0; }
            o = "<Command>" + Get(k) + "</Command>"; return 0;
        }
    }
}
