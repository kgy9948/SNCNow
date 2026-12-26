// 창의 파일 전송 쪽: 이 컴퓨터 | 서버 두 목록 · 대기열 · 사이트
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Threading.Tasks;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Layout;
using Avalonia.Threading;
using NowKit;
using NowKit.UI;
using NowNet;
using SncClient;

namespace SNCNow
{
    sealed partial class MainWindow
    {
        internal Session _s; internal Transfers _t; internal string _rdir = "/", _ldir = Kit.Home; internal List<RItem> _ritems = new(); TList _l, _r, _jobs; TInput _lp, _rp; bool _busy; string _jsig;

        Control FilesPage()
        {
            TList Make() { var t = new TList().Col("이름", 176).Col("크기", 78, 1).Col("바뀐 때", 88); return t; }
            _l = Make(); _r = Make(); _l.EmptyText = "빈 폴더입니다"; _r.EmptyText = _s == null ? "위에서 '연결' 을 누르거나 사이트를 고르세요" : "빈 폴더입니다"; _lp = new TInput(320, null, _ldir); _rp = new TInput(320, "연결하지 않음", _s == null ? "" : _rdir) { IsEnabled = _s != null };
            _lp.Enter += () => GoLocal(Path.GetFullPath(_lp.Text.StartsWith("~") ? Kit.Home + _lp.Text.Substring(1) : _lp.Text, _ldir)); _rp.Enter += () => _ = GoRemote(RPath.Norm(_rp.Text)); _l.RowActivated += r => { if (r.Tag is FileSystemInfo d && Directory.Exists(d.FullName)) GoLocal(d.FullName); else Send(); }; _r.RowActivated += r => { if (r.Tag is RItem { IsDir: true } d) _ = GoRemote(RPath.Join(_rdir, d.Name)); else Fetch(); };
            Menus.Context(_l, () => new (string, string, Action)[] { ("올리기", "upload", Send), ("새 폴더", "plus", () => _ = Try(async () => { if (await Dialogs.Input(this, "새 폴더 이름") is { Length: > 0 } n && !n.Contains('/')) { Directory.CreateDirectory(Path.Combine(_ldir, n)); FillLocal(); } })), ("폴더 열기", "external", () => Kit.Open(_ldir)), ("휴지통으로", "trash", () => _ = TrashLocal()) });
            Menus.Context(_r, () => _s == null ? null : new (string, string, Action)[] { ("받기", "download", Fetch), ("새 폴더", "plus", () => _ = Try(async () => { if (await Dialogs.Input(this, "새 폴더 이름") is { Length: > 0 } n) await Remote_(r => r.Mkdir(RPath.Join(_rdir, n))); })), ("이름 바꾸기", "edit", () => _ = Try(async () => { if (_r.SelectedRows.FirstOrDefault()?.Tag is RItem i && await Dialogs.Input(this, "새 이름", i.Name) is { Length: > 0 } n && n != i.Name) await Remote_(r => r.Rename(RPath.Join(_rdir, i.Name), RPath.Join(_rdir, n))); })), ("지우기", "trash", () => _ = DeleteRemote()) });
            Control Side(string name, TInput path, Action up, Action again, TList list, TButton act) { var d = new DockPanel(); var h = L.Split(L.Bold(I18n.Keep(name)), act); var b = new DockPanel { Margin = new Thickness(0, 6) }; var btn = L.Row(new TButton("", BtnKind.Ghost, "up", up, "위 폴더"), new TButton("", BtnKind.Ghost, "refresh", again, "새로 고침")); DockPanel.SetDock(btn, Dock.Right); b.Children.Add(btn); path.MaxWidth = 2000; path.HorizontalAlignment = HorizontalAlignment.Stretch; b.Children.Add(path); DockPanel.SetDock(h, Dock.Top); DockPanel.SetDock(b, Dock.Top); d.Children.Add(h); d.Children.Add(b); d.Children.Add(list); return d; }
            _jobs = new TList { EmptyText = "주고받는 파일이 여기에 보입니다", Sortable = false }.Col("", 34).Col("이름", 260).Col("상태", 220).Col("크기", 100, 1).Col("어디로", 330); Menus.Context(_jobs, () => new (string, string, Action)[] { ("다시 하기", "refresh", () => { foreach (var j in Picked()) _t.Retry(j); }), ("취소", "close", () => { foreach (var j in Picked()) _t.Cancel(j); }), ("끝난 것 지우기", "check", () => { _t?.ClearFinished(); FillJobs(); }) });
            var g = new Grid { ColumnDefinitions = new ColumnDefinitions("*,14,*"), RowDefinitions = new RowDefinitions("*,12,190") }; var a = Side(W("이 컴퓨터"), _lp, () => GoLocal(Path.GetDirectoryName(_ldir) ?? "/"), FillLocal, _l, new TButton("올리기", BtnKind.Normal, "upload", Send)); var z = Side(_s?.Title ?? W("서버"), _rp, () => _ = GoRemote(RPath.Parent(_rdir)), () => _ = GoRemote(_rdir), _r, new TButton("받기", BtnKind.Normal, "download", Fetch)); Grid.SetColumn(z, 2); Grid.SetRow(_jobs, 2); Grid.SetColumnSpan(_jobs, 3); g.Children.Add(a); g.Children.Add(z); g.Children.Add(_jobs);
            FillLocal(); FillRemote(); _jsig = null; FillJobs(); return FillPage("파일", null, g, null, _s == null ? null : new TButton("연결 끊기", BtnKind.Normal, "close", () => _ = Disconnect()), new TButton("연결", BtnKind.Primary, "link", () => _ = EditSite(null)), new TButton("사이트", BtnKind.Normal, "star", () => ShowPage("sites")));
        }
        IEnumerable<TJob> Picked() => _t == null ? Enumerable.Empty<TJob>() : _jobs.SelectedRows.Select(r => r.Tag as TJob).Where(j => j != null).ToList();
        static TRow Row(object tag, string n, bool dir, long size, DateTime t) => new TRow(tag, n, dir ? "" : Size(size), t.Year < 1971 ? "" : t.ToString("yyyy-MM-dd")) { Icon = dir ? "folder" : "file", IconBrush = dir ? T.Accent : T.SubText, Top = false }.K((dir ? "0" : "1") + n, dir ? -1L : size, t);
        void GoLocal(string d) { if (!Directory.Exists(d)) { Toast("그런 폴더가 없습니다"); return; } _ldir = d; _lp.Text = d; FillLocal(); }
        void FillLocal() { if (_l == null) return; if (Shot.On) { _l.SetRows(Demo.Local.Select(x => Row(null, x.n, x.d, x.s, x.t))); _lp.Text = "/home/user/Documents"; return; } try { _l.SetRows(new DirectoryInfo(_ldir).EnumerateFileSystemInfos().Where(i => i.Name[0] != '.').Select(i => (i, d: Directory.Exists(i.FullName))).OrderBy(x => !x.d).ThenBy(x => x.i.Name, Comparer<string>.Create(TList.Natural)).Select(x => Row(x.i, x.i.Name, x.d, x.i is FileInfo f && f.Exists ? f.Length : 0, x.i.LastWriteTime))); } catch (Exception e) when (e is IOException or UnauthorizedAccessException) { _l.SetRows(Array.Empty<TRow>()); Toast(Kit.Why(e)); } }
        void FillRemote() => _r?.SetRows(_ritems.OrderBy(i => !i.IsDir).ThenBy(i => i.Name, Comparer<string>.Create(TList.Natural)).Select(i => Row(i, i.Name, i.IsDir, i.Size, i.MTime == DateTime.MinValue ? default : i.MTime.ToLocalTime())));
        Task GoRemote(string dir) => _s == null || _busy ? Task.CompletedTask : Try(async () => { _busy = true; var s = _s; try { var l = await Task.Run(() => s.Use(r => r.List(dir))); if (s != _s) return; _rdir = dir; _ritems = l; _rp.Text = dir; FillRemote(); } finally { _busy = false; if (_rp != null) _rp.Text = _rdir; } });
        async Task Remote_(Action<IRemote> a) { var s = _s; await Task.Run(() => s.Use(a)); await GoRemote(_rdir); }
        void Send() { if (_t == null) { Toast("먼저 서버에 연결하세요"); return; } foreach (var r in _l.SelectedRows) if (r.Tag is FileSystemInfo f) _t.Upload(f.FullName, _rdir); FillJobs(); }
        void Fetch() { if (_t == null) { Toast("먼저 서버에 연결하세요"); return; } foreach (var r in _r.SelectedRows) if (r.Tag is RItem i) _t.Download(i, _rdir, _ldir); FillJobs(); }
        Task TrashLocal() => Try(async () => { var l = _l.SelectedRows.Select(r => (r.Tag as FileSystemInfo)?.FullName).Where(x => x != null).ToList(); if (l.Count == 0) return; var bad = await Task.Run(() => Bin.Recycle(l)); FillLocal(); if (bad.Count > 0) await Dialogs.Error(this, W("휴지통으로 보내지 못한 것이 {0}개 있습니다. 지우지 않고 그대로 두었습니다.", bad.Count)); });
        Task DeleteRemote() => Try(async () => { var l = _r.SelectedRows.Select(r => r.Tag as RItem).Where(x => x != null).ToList(); if (l.Count == 0 || !await Dialogs.Confirm(this, W("서버에서 {0} 을(를) 지울까요? 서버에 휴지통이 없으면 되돌릴 수 없습니다.", l.Count == 1 ? l[0].Name : W("{0}개", l.Count)), "지우기", "취소", true)) return; await Remote_(r => { foreach (var i in l) Transfers.DeleteTree(r, RPath.Join(_rdir, i.Name), i.IsDir); }); });
        void FillJobs()
        {
            if (_jobs == null || Page != "files") return; var l = Shot.On ? Demo.Jobs : _t?.Snapshot() ?? new(); string St(TJob j) => j.State switch { TState.Queued => W("기다리는 중"), TState.Running => j.IsDir ? W("폴더를 읽는 중") : (j.Size > 0 ? j.Done * 100 / j.Size : 0) + "% · " + Size((long)j.Speed) + "/s", TState.Done => W("끝남"), TState.Failed => W("실패") + ": " + I18n.T(j.Error), TState.Canceled => W("취소함"), _ => W("건너뜀") };
            var rows = l.OrderBy(j => j.State == TState.Running ? 0 : j.State == TState.Failed ? 1 : j.State == TState.Queued ? 2 : 3).Take(400).Select(j => new TRow(j, j.Up ? "↑" : "↓", j.Name, St(j), j.IsDir ? "" : Size(j.Size), j.Up ? j.Remote : Tilde(j.Local)) { Fore = j.State == TState.Failed ? T.Danger : null }).ToList(); string sig = string.Join("|", rows.Select(r => string.Join(",", r.Cells))); if (sig == _jsig || _jobs.SelectedRows.Count > 0 && rows.Count == _jobs.Rows.Count && !Moving && _jsig != null && sig.Length == _jsig.Length) return; _jsig = sig; var sel = _jobs.SelectedRows.Select(r => r.Tag).ToHashSet(); if (sel.Count > 0 && rows.Count == _jobs.Rows.Count) { for (int i = 0; i < rows.Count; i++) { _jobs.Rows[i].Tag = rows[i].Tag; _jobs.Rows[i].Cells = rows[i].Cells; _jobs.Rows[i].Fore = rows[i].Fore; } _jobs.RefreshRows(); } else _jobs.SetRows(rows);
        }

        async Task Disconnect() { if (Moving && !await Dialogs.Confirm(this, "파일을 주고받는 중입니다. 지금 끊으면 멈춥니다.", "끊기", "계속 전송", true)) return; _t?.Shutdown(); var s = _s; _s = null; _t = null; _ritems = new(); _rdir = "/"; if (s != null) _ = Task.Run(s.Dispose); if (Page == "files") RefreshPage(); }
        internal async Task Connect(Site site)
        {
            if (Moving && !await Dialogs.Confirm(this, "파일을 주고받는 중입니다. 다른 서버에 연결하면 멈춥니다.", "연결", "취소", true)) return; string pw = null; for (int i = 0; ; i++)
            {
                if (i > 0 || site.User.Length > 0 && !site.Auto && site.PassEnc.Length == 0 && site.KeyFile.Length == 0 && site.Proto != "sftp") { pw = await Dialogs.Input(this, W("{0} 의 비밀번호", site.User.Length > 0 ? site.User + "@" + site.Host : site.Host), "", null, true); if (pw == null) return; }
                Session s = null; Exception bad = null; string dir = "/"; List<RItem> l = null; Working++; Toast(W("{0} 에 연결하는 중…", site.Host)); try { await Task.Run(() => { s = Session.Open(site, pw); dir = site.Path.Length > 0 && !site.Proto.StartsWith("dav") ? RPath.Norm(site.Path) : s.Main.Home ?? "/"; l = s.Main.List(dir); }); } catch (Exception e) { bad = e.GetBaseException(); if (e is RemoteException) bad = e; s?.Dispose(); } finally { Working--; }
                if (bad != null) { bool login = bad.Message.Contains(I18n.T("로그인 실패")) || bad.Message.Contains("로그인 실패"); await Dialogs.Error(this, I18n.Keep(bad is RemoteException ? I18n.T(bad.Message) : Remotes.Friendly(bad))); if (login && i < 3) continue; return; }
                _t?.Shutdown(); var old = _s; if (old != null) _ = Task.Run(old.Dispose); _s = s; _rdir = dir; _ritems = l; var t = _t = new Transfers(s) { AskConflict = (j, r) => OnUi(() => AskConflict(j, r)) }; t.DirChanged += d => Dispatcher.UIThread.Post(() => { if (_t == t && d == _rdir && Page == "files") _ = GoRemote(_rdir); }); t.LocalChanged += d => Dispatcher.UIThread.Post(() => { if (Page == "files" && Nix.NoSlash(d ?? "") == Nix.NoSlash(_ldir)) FillLocal(); });
                if (site.LocalPath.Length > 0 && Directory.Exists(site.LocalPath)) _ldir = site.LocalPath; if (Page == "files") RefreshPage(); else ShowPage("files"); return;
            }
        }
        async Task<Tuple<Conflict, bool>> AskConflict(TJob j, RItem t)
        {
            NowApp.ShowMain(); var all = new TCheck("남은 것도 모두 이렇게"); int r = await Dialogs.Custom(this, "이미 있습니다", W("{0}\n\n있는 것: {1} · {2}\n새 것: {3} · {4}", j.Name, Size(t.Size), When(t.MTime), Size(j.Size), When(j.MTime)), new[] { "덮어쓰기", "이어서", "새 이름으로", "건너뛰기" }, b => b.Body.Children.Add(all)); return Tuple.Create(r switch { 0 => Conflict.Overwrite, 1 => Conflict.Resume, 2 => Conflict.Rename, _ => Conflict.Skip }, all.Checked);   // 닫으면 건너뜀
        }
        static string When(DateTime t) => t.Year < 1971 ? "?" : t.ToLocalTime().ToString("yyyy-MM-dd HH:mm");

        // ───────────── 사이트 ─────────────
        List<Discover.Found> _found;
        void SitesPage(StackPanel f)
        {
            _sig = Sig(); Header(f, "사이트", "저장한 서버에 바로 연결합니다", new TButton("네트워크에서 찾기", BtnKind.Normal, "search", async () => { Toast("찾는 중…"); _found = await Task.Run(() => Discover.Run(1500)); RefreshPage(); }), new TButton("사이트 추가", BtnKind.Primary, "plus", () => _ = EditSite(new Site { Proto = "sftp" })));
            if (_found != null) { var c = new TCard("같은 네트워크의 서버", _found.Count == 0 ? "찾은 서버가 없습니다. 상대 컴퓨터에서 서버와 '이 서버를 보이기' 가 켜져 있고 방화벽이 UDP 7981 을 막지 않는지 확인하세요." : null); foreach (var x in _found) c.Full(L.Split(L.Stack(L.Bold(I18n.Keep(x.Name)), L.Text(I18n.Keep(x.Address + " · " + x.App + " " + x.Version), true)), new TButton("연결", BtnKind.Normal, "link", () => _ = EditSite(new Site { Name = x.Name, Proto = x.Now > 0 ? "now" : x.Sftp > 0 ? "sftp" : x.Dav > 0 ? x.DavTls ? "davs" : "dav" : "ftp", Host = x.Address, Port = x.Now > 0 ? x.Now : x.Sftp > 0 ? x.Sftp : x.Dav > 0 ? x.Dav : x.Ftp })))); f.Children.Add(c); }
            var l = Sites.Shown; if (l.Count == 0) { f.Children.Add(new TCard("저장한 사이트가 없습니다", "'사이트 추가' 를 누르거나 네트워크에서 찾아보세요.")); return; } var t = new TCard(); foreach (var s in l) t.Full(L.Split(L.Stack(L.Bold(s.Auto ? "이 컴퓨터의 서버" : I18n.Keep(s.Name)), L.Text(I18n.Keep(s.Url), true)), new TButton("연결", BtnKind.Normal, "link", () => _ = Connect(s)), s.Auto ? null : new TButton("", BtnKind.Ghost, "edit", () => _ = EditSite(s), "고치기"), s.Auto ? null : new TButton("", BtnKind.Ghost, "trash", async () => { if (await Dialogs.Confirm(this, W("사이트 {0} 을(를) 목록에서 지울까요?", s.Name), "지우기", "취소", true)) { Sites.All.Remove(s); Sites.Save(); RefreshPage(); } }, "지우기"))); f.Children.Add(t);
        }
        /// <summary>null = 저장하지 않고 연결만</summary>
        async Task EditSite(Site old)
        {
            var s = old?.Clone() ?? new Site { Proto = "now", SavePass = false }; bool known = Sites.All.Contains(old); var protos = Site.Protos; var pr = new TCombo(320, protos.Select(p => (object)I18n.T(Site.ProtoLabel(p))).ToArray()) { SelectedIndex = Math.Max(0, Array.IndexOf(protos, s.Proto)) }; TInput host = new(320, "주소 (예: 192.168.0.10)", s.Host), port = new(110, Site.DefaultPort(s.Proto).ToString(), s.Port > 0 ? s.Port.ToString() : ""), user = new(320, null, s.User), pw = new(320, s.PassEnc.Length > 0 ? "(저장한 비밀번호 그대로)" : null, "", 1, true), key = new(320, "비우면 ssh-agent 와 ~/.ssh 의 키", s.KeyFile), name = new(320, "비우면 저장하지 않고 연결만", s.Name), dir = new(320, "/", s.Path);
            var keep = new TCheck("비밀번호도 저장") { Checked = s.PassEnc.Length > 0 || old == null }; pr.SelectedIndexChanged += (x, e) => port.PlaceholderText = Site.DefaultPort(protos[pr.SelectedIndex]).ToString(); var body = new TCard().Row("방식", pr).Row("주소", host).Row(I18n.Tx("포트", "Port"), port).Row(Who, user).Row("비밀번호", pw).Row("SSH 키 파일", key).Row("시작 폴더", dir).Row(I18n.Tx("사이트 이름", "Site name"), name).Full(keep);
            while (true)
            {
                int r = await Dialogs.Custom(this, known ? "사이트 고치기" : "서버에 연결", null, new[] { "연결", "저장만", "취소" }, b => { (body.Parent as Panel)?.Children.Remove(body); b.Body.Children.Add(body); }, 640); if (r is not (0 or 1)) return; string h = host.Text?.Trim() ?? "", err = null;
                if (h.Contains("://")) try { var x = Site.Parse(h); s.Proto = x.Proto; h = x.Host; if (x.User.Length > 0) user.Text = x.User; if (x.Port > 0) port.Text = x.Port.ToString(); if (x.Path.Length > 0) dir.Text = x.Path; pr.SelectedIndex = Array.IndexOf(protos, x.Proto); } catch (RemoteException e) { err = e.Message; }
                int po = 0; if (h.Length == 0) err ??= "주소를 적으세요."; else if (port.Text?.Trim() is { Length: > 0 } t && (!int.TryParse(t, out po) || po is < 1 or > 65535)) err ??= "포트는 1~65535"; if (r == 1 && string.IsNullOrWhiteSpace(name.Text)) err ??= "저장하려면 사이트 이름을 적으세요."; if (err != null) { await Dialogs.Error(this, err); continue; }
                s.Proto = protos[pr.SelectedIndex]; s.Host = h; s.Port = po; s.User = user.Text?.Trim() ?? ""; s.KeyFile = key.Text?.Trim() ?? ""; s.Path = dir.Text?.Trim() ?? ""; s.Name = name.Text?.Trim() ?? ""; var one = s.Clone(); string typed = pw.Text; if (!string.IsNullOrEmpty(typed)) await Task.Run(() => s.Password = typed); one.PassEnc = s.PassEnc; if (!keep.Checked) s.PassEnc = "";
                if (s.Name.Length > 0) { int at = Sites.All.IndexOf(old); if (Sites.All.Any(x => x != old && x.Name.Equals(s.Name, StringComparison.OrdinalIgnoreCase))) { await Dialogs.Error(this, "같은 이름의 사이트가 이미 있습니다."); continue; } if (at >= 0) Sites.All[at] = s; else Sites.All.Add(s); Sites.Save(); }
                if (Page == "sites") RefreshPage(); if (r == 0) await Connect(one); return;
            }
        }
    }
}
