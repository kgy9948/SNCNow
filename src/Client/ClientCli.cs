// 명령줄: 파일 전송 쪽 (SNCNow ls · get · put …)
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Text;
using System.Threading;
using NowKit;
using NowNet;
using SncClient;

namespace SNCNow
{
    internal static partial class Program
    {
        static bool CliTrust(string host, string fp, bool changed)
        {
            if (changed)
            {
                Cli.Err(I18n.F("경고: {0} 의 서버 키가 바뀌었습니다! 중간에서 누군가 가로채고 있을 수도 있습니다.", host));
                Cli.Err("  " + fp);
                if (Console.IsInputRedirected) { Cli.Err(I18n.T("확인할 수 없어 연결을 멈춥니다. 맞다면 'SyncPier trust del' 로 지운 뒤 다시 하세요.")); return false; }
                Console.Error.Write(I18n.T("그래도 계속하려면 'yes' 를 입력하세요") + ": ");
                return (Console.ReadLine() ?? "").Trim().Equals("yes", StringComparison.OrdinalIgnoreCase);
            }
            Cli.Err(I18n.F("처음 연결하는 서버입니다: {0}", host));
            Cli.Err("  " + fp);
            if (Cli.Yes) return true;
            if (Console.IsInputRedirected) { Cli.Err(I18n.T("확인하려면 -y 를 붙여 다시 실행하세요.")); return false; }
            return Cli.Confirm(I18n.T("이 서버를 믿고 기억할까요?"));
        }

        /// <summary>사이트 이름이나 주소 → 연결 (비밀번호: 주소 · 저장 · --password · 환경 변수 · 물어봄)</summary>
        static Session Open(List<string> a, out string startPath)
        {
            if (a.Count == 0) throw new RemoteException(I18n.T("주소나 사이트 이름을 주세요."));
            var pwOpt = Cli.Opt(a, "--password");
            var par = Cli.Opt(a, "--parallel");
            var keyOpt = Cli.Opt(a, "--key");
            var t = a[0]; a.RemoveAt(0);
            var s = Sites.Find(t)?.Clone() ?? Site.Parse(t);
            if (par != null && int.TryParse(par, out var pn)) s.Parallel = Math.Max(1, Math.Min(16, pn));
            var pw = pwOpt ?? s.Password ?? Environment.GetEnvironmentVariable("SYNCPIER_PASSWORD") ?? Environment.GetEnvironmentVariable("SNCNOW_PASSWORD") ?? Environment.GetEnvironmentVariable("CLIENTNOW_PASSWORD");
            if (keyOpt != null) s.KeyFile = keyOpt;
            startPath = s.Path;
            if (pw == null && s.Proto == "sftp" && s.User.Length > 0 && SshKeys.Likely(s.KeyFile))
            {
                try { return Session.Open(s, ""); }   // 공개 키로 먼저
                catch (RemoteException ex) when (ex.Message.StartsWith(I18n.T("로그인 실패")) && keyOpt == null) { }
            }
            if (pw == null && s.User.Length > 0) pw = ReadSecret(I18n.F("{0} 의 비밀번호", s.User + "@" + s.Host));
            return Session.Open(s, pw ?? "");
        }

        static string Abs(Session s, string start, string p)
        {
            var home = string.IsNullOrEmpty(start) ? s.Main.Home : start;
            if (string.IsNullOrEmpty(p)) return RPath.Norm(home);
            return p.StartsWith("/") ? RPath.Norm(p) : RPath.Norm(RPath.Join(home, p));
        }

        static string Size(long b) => b < 1024 ? b + " B" : b < 1 << 20 ? (b / 1024.0).ToString("0.#") + " KB" : b < 1L << 30 ? (b / 1048576.0).ToString("0.#") + " MB" : (b / 1073741824.0).ToString("0.##") + " GB";

        static int Ls(List<string> a)
        {
            using (var s = Open(a, out var start))
            {
                var path = Abs(s, start, a.FirstOrDefault());
                var items = s.Main.List(path).OrderByDescending(i => i.IsDir).ThenBy(i => i.Name, StringComparer.OrdinalIgnoreCase).ToList();
                if (Cli.Json)
                {
                    Cli.JsonOut(MiniJson.O("path", path, "items", items.Select(i => (object)MiniJson.O("name", i.Name, "dir", i.IsDir, "size", (double)i.Size,
                        "mtime", i.MTime > DateTime.MinValue ? i.MTime.ToString("o") : null)).ToList()));
                    return 0;
                }
                Cli.Out(path);
                Cli.Table(new[] { I18n.T("이름"), I18n.T("크기"), I18n.T("수정한 날짜") }, items.Select(i => (IList<string>)new[]
                    { i.Name + (i.IsDir ? "/" : ""), i.IsDir ? "" : Size(i.Size), i.MTime > DateTime.MinValue ? i.MTime.ToLocalTime().ToString("yyyy-MM-dd HH:mm") : "" }));
                return 0;
            }
        }

        static Conflict PolicyFrom(List<string> a)
        {
            if (Cli.Flag(a, "--overwrite")) return Conflict.Overwrite;
            if (Cli.Flag(a, "--resume")) return Conflict.Resume;
            if (Cli.Flag(a, "--skip")) return Conflict.Skip;
            if (Cli.Flag(a, "--newer")) return Conflict.NewerOnly;
            return Conflict.Ask;
        }

        static Tuple<Conflict, bool> CliConflict(TJob j, RItem t)
        {
            lock (typeof(Program))
            {
                Cli.ProgressEnd();
                if (Console.IsInputRedirected || Cli.Yes) return Tuple.Create(Conflict.Overwrite, false);
                Console.Error.Write(I18n.F("이미 있음: {0} — [o]덮어쓰기 [r]이어서 [s]건너뛰기 [n]새 이름 (대문자 = 모두): ", j.Up ? j.Remote : j.Local));
                var k = (Console.ReadLine() ?? "o").Trim();
                bool all = k.Length > 0 && char.IsUpper(k[0]);
                switch (k.ToLowerInvariant()) { case "r": return Tuple.Create(Conflict.Resume, all); case "s": return Tuple.Create(Conflict.Skip, all); case "n": return Tuple.Create(Conflict.Rename, all); default: return Tuple.Create(Conflict.Overwrite, all); }
            }
        }

        /// <summary>대기열이 빌 때까지 진행 상황 표시. 실패한 것이 있으면 1</summary>
        static int Wait(Transfers t)
        {
            var t0 = DateTime.Now;
            Console.CancelKeyPress += (o, e) => { e.Cancel = true; t.CancelAll(); };
            while (t.Busy)
            {
                Thread.Sleep(250);
                var all = t.Snapshot();
                var run = all.Where(j => j.State == TState.Running && !j.IsDir).ToList();
                long done = all.Where(j => !j.IsDir).Sum(j => j.Done), total = all.Where(j => !j.IsDir).Sum(j => j.Size);
                var sp = run.Sum(j => j.Speed);
                Cli.Progress(string.Format("{0}/{1}  {2} / {3}  {4}/s  {5}", all.Count(j => j.State == TState.Done && !j.IsDir), all.Count(j => !j.IsDir), Size(done), Size(total), Size((long)sp),
                    run.Count > 0 ? run[0].Name : ""));
            }
            Cli.ProgressEnd();
            var fin = t.Snapshot();
            var files = fin.Where(j => !j.IsDir).ToList();
            var secs = Math.Max(0.001, (DateTime.Now - t0).TotalSeconds);
            long bytes = files.Where(j => j.State == TState.Done).Sum(j => j.Size);
            if (Cli.Json)
            {
                Cli.JsonOut(MiniJson.O("done", (double)files.Count(j => j.State == TState.Done), "skipped", (double)files.Count(j => j.State == TState.Skipped),
                    "failed", fin.Where(j => j.State == TState.Failed).Select(j => (object)MiniJson.O("path", j.Up ? j.Local : j.Remote, "error", j.Error)).ToList(),
                    "bytes", (double)bytes, "seconds", secs));
            }
            else
            {
                foreach (var j in fin.Where(j => j.State == TState.Failed)) Cli.Err("✗ " + (j.Up ? j.Local : j.Remote) + ": " + j.Error);
                Cli.Out(I18n.F("완료 {0}개 · 건너뜀 {1}개 · 실패 {2}개 — {3} ({4}/s)", files.Count(j => j.State == TState.Done), files.Count(j => j.State == TState.Skipped),
                    fin.Count(j => j.State == TState.Failed), Size(bytes), Size((long)(bytes / secs))));
            }
            return fin.Any(j => j.State == TState.Failed || j.State == TState.Canceled) ? 1 : 0;
        }

        static int Get(List<string> a)
        {
            var policy = PolicyFrom(a);
            var to = Cli.Opt(a, "--to") ?? Environment.CurrentDirectory;
            using (var s = Open(a, out var start))
            {
                if (a.Count == 0) throw new RemoteException(I18n.T("받을 원격 경로를 주세요."));
                Directory.CreateDirectory(to);
                var t = new Transfers(s) { Policy = policy, AskConflict = CliConflict };
                foreach (var p in a)
                {
                    var rp = Abs(s, start, p);
                    var st = s.Main.Stat(rp) ?? throw new RemoteException(I18n.F("없음: {0}", rp));
                    st.Name = RPath.Name(rp);
                    t.Download(st, RPath.Parent(rp), Path.GetFullPath(to));
                }
                return Wait(t);
            }
        }

        static int Put(List<string> a)
        {
            var policy = PolicyFrom(a);
            var to = Cli.Opt(a, "--to");
            using (var s = Open(a, out var start))
            {
                if (a.Count == 0) throw new RemoteException(I18n.T("올릴 파일이나 폴더를 주세요."));
                var dir = Abs(s, start, to);
                var st = s.Main.Stat(dir);
                if (st == null || !st.IsDir) throw new RemoteException(I18n.F("원격 폴더가 없습니다: {0}", dir));
                var t = new Transfers(s) { Policy = policy, AskConflict = CliConflict };
                foreach (var p in a)
                {
                    var full = Path.GetFullPath(p);
                    if (!File.Exists(full) && !Directory.Exists(full)) throw new RemoteException(I18n.F("없음: {0}", p));
                    t.Upload(full, dir);
                }
                return Wait(t);
            }
        }

        static int Rm(List<string> a)
        {
            using (var s = Open(a, out var start))
            {
                foreach (var p in a)
                {
                    var rp = Abs(s, start, p);
                    var st = s.Main.Stat(rp) ?? throw new RemoteException(I18n.F("없음: {0}", rp));
                    if (st.IsDir && !Cli.Confirm(I18n.F("폴더 {0} 와 안의 모든 것을 지울까요?", rp))) continue;
                    Transfers.DeleteTree(s.Main, rp, st.IsDir);
                    Cli.Out(I18n.F("지움: {0}", rp));
                }
                return 0;
            }
        }

        static int Mk(List<string> a)
        {
            using (var s = Open(a, out var start))
            {
                foreach (var p in a) { var rp = Abs(s, start, p); s.Main.Mkdir(rp); Cli.Out(I18n.F("만듦: {0}", rp)); }
                return 0;
            }
        }

        static int Mv(List<string> a)
        {
            using (var s = Open(a, out var start))
            {
                if (a.Count < 2) throw new RemoteException(I18n.T("원래 경로와 새 경로를 주세요."));
                s.Main.Rename(Abs(s, start, a[0]), Abs(s, start, a[1]));
                return 0;
            }
        }

        static int SiteCmd(List<string> a)
        {
            string sub = a.Count > 0 ? a[0].ToLowerInvariant() : "list"; if (a.Count > 0) a.RemoveAt(0);
            switch (sub)
            {
                case "list": case "ls":
                    if (Cli.Json) { Cli.JsonOut(Sites.Shown.Select(s => (object)MiniJson.O("name", s.Name, "auto", s.Auto, "url", s.Url, "proto", s.Proto, "savedPassword", s.PassEnc.Length > 0)).ToList()); return 0; }
                    if (Sites.Shown.Count == 0) { Cli.Out(I18n.T("저장한 사이트가 없습니다.")); return 0; }
                    Cli.Table(new[] { I18n.T("이름"), I18n.T("프로토콜"), I18n.T("주소") }, Sites.Shown.Select(s => (IList<string>)new[] { s.Name, Site.ProtoLabel(s.Proto), s.Url }));
                    return 0;
                case "add":
                    {
                        bool save = Cli.Flag(a, "--save-password"); var pw = Cli.Opt(a, "--password");
                        if (a.Count < 2) { Cli.Err(I18n.T("이름과 주소를 주세요.")); return 2; }
                        var s = Site.Parse(a[1]); s.Name = a[0];
                        if (pw != null) s.Password = pw;
                        else if (save && s.PassEnc.Length == 0 && s.User.Length > 0) s.Password = ReadSecret("비밀번호");
                        s.SavePass = save || s.PassEnc.Length > 0;
                        Sites.All.RemoveAll(x => string.Equals(x.Name, s.Name, StringComparison.OrdinalIgnoreCase));
                        Sites.All.Add(s); Sites.Save();
                        Cli.Out(I18n.F("저장함: {0} → {1}", s.Name, s.Url)); return 0;
                    }
                case "import":
                    {
                        // ServerNow nowlink pair --json 의 결과 (LauncherNow '앱 연결' 이 넘겨 줌)
                        if (a.Count < 1 || !File.Exists(a[0])) { Cli.Err(I18n.T("가져올 파일을 주세요.")); return 2; }
                        Site s;
                        try { s = Sites.ImportLink(File.ReadAllText(a[0], Encoding.UTF8)); } catch (Exception ex) { Cli.Err(I18n.T(ex.Message)); return 1; }
                        Cli.Out(I18n.F("저장함: {0} → {1}", s.Name, s.Url)); return 0;
                    }
                case "has-local":
                    // 종료 코드 0 = 이 PC 의 서버가 사이트로 있음 (서버를 켜 두었으면 저절로), 1 = 없음
                    return Hub.Config.On || LocalLink.Up || Sites.HasLocalLink ? 0 : 1;
                case "del": case "rm": case "remove":
                    if (a.Count < 1 || Sites.All.RemoveAll(x => string.Equals(x.Name, a[0], StringComparison.OrdinalIgnoreCase)) == 0) { Cli.Err(I18n.T("그런 사이트가 없습니다.")); return 1; }
                    Sites.Save(); Cli.Out(I18n.F("지움: {0}", a[0])); return 0;
                default: Cli.Err(I18n.F("알 수 없는 명령: {0}", sub)); return 2;
            }
        }

        static int DiscoverCmd()
        {
            var f = Discover.Run();
            if (Cli.Json)
            {
                Cli.JsonOut(f.Select(x => (object)MiniJson.O("name", x.Name, "app", x.App, "host", x.Host, "address", x.Address, "version", x.Version, "now", (double)x.Now, "sftp", (double)x.Sftp, "ftp", (double)x.Ftp, "dav", (double)x.Dav)).ToList());
                return 0;
            }
            if (f.Count == 0) { Cli.Out(I18n.T("찾은 서버가 없습니다 (서버의 \"네트워크에서 찾기\" 설정 · 방화벽을 확인하세요).")); return 0; }
            Cli.Table(new[] { I18n.T("이름"), I18n.T("주소"), I18n.T("연결") }, f.Select(x => (IList<string>)new[]
            {
                x.Name, x.Address, string.Join("  ", new[] { x.Now > 0 ? "now://" + x.Address + (x.Now != 7980 ? ":" + x.Now : "") : null, x.Sftp > 0 ? "sftp :" + x.Sftp : null, x.Ftp > 0 ? "ftp :" + x.Ftp : null, x.Dav > 0 ? (x.DavTls ? "davs :" : "dav :") + x.Dav : null }.Where(z => z != null))
            }));
            return 0;
        }

        static int TrustCmd(List<string> a)
        {
            string sub = a.Count > 0 ? a[0].ToLowerInvariant() : "list"; if (a.Count > 0) a.RemoveAt(0);
            var all = Trust.All();
            if (sub == "list" || sub == "ls")
            {
                if (Cli.Json) { Cli.JsonOut(all.Select(kv => (object)MiniJson.O("key", kv.Key, "fingerprint", kv.Value)).ToList()); return 0; }
                if (all.Count == 0) { Cli.Out(I18n.T("기억한 서버가 없습니다.")); return 0; }
                Cli.Table(new[] { I18n.T("서버"), I18n.T("지문") }, all.Select(kv => (IList<string>)new[] { kv.Key, kv.Value }));
                return 0;
            }
            if ((sub == "del" || sub == "rm") && a.Count > 0) { if (!Trust.Remove(a[0])) { Cli.Err(I18n.T("그런 항목이 없습니다.")); return 1; } Cli.Out(I18n.F("지움: {0}", a[0])); return 0; }
            Cli.Err(I18n.F("알 수 없는 명령: {0}", sub)); return 2;
        }
    }
}
