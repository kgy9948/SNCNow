// 창: 파일 · 사이트 · 서버 · 사용자 · 활동 · 설정. 하는 일은 ../src 의 서버 · 전송 엔진에
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Threading;
using System.Threading.Tasks;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Input;
using Avalonia.Layout;
using Avalonia.Threading;
using NowKit;
using NowKit.UI;
using NowNet;
using SncClient;
using Back = NowNet.Background;

namespace SNCNow
{
    sealed partial class MainWindow : KitWindow
    {
        static string W(string f, params object[] a) => a.Length == 0 ? I18n.T(f) : I18n.F(f, a);
        static ServerConfig C => Hub.Config; bool _tray, _queued; string _sig; FileSystemWatcher _watch; readonly DispatcherTimer _tick = new() { Interval = TimeSpan.FromSeconds(1) }; (string name, string cmd)? _fw;

        public MainWindow() : base(1120, 740)
        {
            if (Shot.On) Demo.Fill(this); _tray = Shot.On || Tray.Available; Menu_(); ExtraSettings = More; Labs = LabCard;
            Trust.Ask = (h, fp, ch) => OnUi(() => AskTrust(h, fp, ch)); Hub.Changed += Soon; Servers.Changed += Soon; Back.Changed += Soon; Hub.Logged += e => { Soon(); if (NowNet.Labs.ShouldNotify(e)) Notify.Send(W("접속 알림"), e.User + " · " + e.Remote); };
            _tick.Tick += (s, e) => Pulse(); Closing += (s, e) => { if (!Shot.On && !e.Cancel && !(HideOnClose && e.CloseReason is WindowCloseReason.WindowClosing)) Down(); }; PropertyChanged += (s, e) => { if (e.Property == IsVisibleProperty) { Back.Idle = !IsVisible; if (IsVisible) Soon(); } };
            Activated += (s, e) => { if (!Shot.On && Roles.Client && Sites.ReloadIfChanged()) Soon(); };
            DragDrop.SetAllowDrop(this, true); AddHandler(DragDrop.DragOverEvent, (s, e) => { e.DragEffects = _s != null && Page == "files" && Body.IsEnabled && e.DataTransfer.Contains(DataFormat.File) ? DragDropEffects.Copy : DragDropEffects.None; e.Handled = true; });
            AddHandler(DragDrop.DropEvent, (s, e) => { if (_s == null || Page != "files") return; foreach (var f in e.DataTransfer.TryGetFiles()?.Select(x => x.Path is { IsAbsoluteUri: true, IsFile: true } u ? u.LocalPath : null).Where(x => x != null).ToList() ?? new()) _t.Upload(f, _rdir); });
            Shot.Scenes["trust"] = w => { _ = AskTrust("nas.example.org:22", "SHA256:6Vq0xD8f3tYb1nQeJ2mLw7cRk9sHu4aZpTgXo5iBvNE", false); return Task.CompletedTask; }; Shot.Scenes["site"] = w => { _ = EditSite(Sites.All[0]); return Task.CompletedTask; }; Shot.Scenes["user"] = w => { _ = AddUser(); return Task.CompletedTask; };
        }
        void Menu_()
        {
            Pages.Clear(); if (Roles.Client) { AddFillPage("files", "파일", "folder", FilesPage); AddPage("sites", "사이트", "star", SitesPage); } if (Roles.Client && Roles.Server) AddSep(); if (Roles.Server) { AddPage("server", "서버", "server", ServerPage); AddPage("users", "사용자", "users", UsersPage); AddFillPage("activity", "활동", "history", ActivityPage); } AddSettingsPage();
        }
        /// <summary>다른 스레드에서 창에 묻고 답을 기다림</summary>
        static T OnUi<T>(Func<Task<T>> f) { if (Dispatcher.UIThread.CheckAccess()) throw new InvalidOperationException("UI thread"); return Dispatcher.UIThread.InvokeAsync(f).GetAwaiter().GetResult(); }
        Task<bool> AskTrust(string host, string fp, bool changed) { NowApp.ShowMain(); return Dialogs.Confirm(this, changed ? W("{0} 의 서버 키가 전과 다릅니다.\n\n서버를 다시 설치했다면 정상이지만, 누군가 중간에서 가로채고 있을 수도 있습니다. 서버 주인에게 지문을 확인하세요.\n\n{1}", host, fp) : W("처음 연결하는 서버입니다: {0}\n\n서버 쪽에 보이는 지문과 같은지 확인하세요.\n\n{1}", host, fp), changed ? "바뀐 키를 믿기" : "믿고 연결", "취소", changed, changed ? "서버 키가 바뀌었습니다" : "서버 확인"); }

        bool _down; void Down() { if (_down) return; _down = true; _tick.Stop(); _watch?.Dispose(); _t?.Shutdown(); if (_s is { } s) Task.Run(s.Dispose); Back.Unfollow(); if (!Back.Attached) Servers.StopAll(); }
        bool Moving => _t?.Busy == true; public override bool HideOnClose => _tray && Kit.GetBool("tray.stay", true) && (Servers.On && !Back.Attached || Moving);
        /// <summary>알림 영역이 없으면 창을 닫는 것이 곧 서버를 끄는 것</summary>
        bool Losing => !_tray && Servers.On && !Back.Attached && Hub.Config.Users.Count > 0;
        protected override bool MustAsk => Moving || Losing; protected override Task<bool> AskLeave() { NowApp.ShowMain(); return Moving ? Dialogs.Confirm(this, "파일을 주고받는 중입니다. 지금 끝내면 멈춥니다.", "끝내기", "계속 전송", true) : Dialogs.Confirm(this, "창을 닫으면 서버도 꺼집니다. 계속 켜 두려면 '서버' 의 '창 없이 켜 두기' 를 쓰세요.", "끝내기", "취소"); }
        public override string UpdateBlock => Moving ? W("파일을 주고받는 중입니다. 전송이 끝난 뒤 업데이트하세요.") : null; protected override void OnRebuild() => MakeTray();
        protected override async Task OnReady() { await Task.Run(() => { Service.Heal(""); Back.Follow(); Service.Heal(Back.Attached ? Back.Version : ""); Servers.Apply(); _watch = Program.Watch(); }); _tick.Start(); ConfigNews(); MakeTray(); Open_(NowApp.Args); Soon(); _fw = await Task.Run(() => Sys.Firewall(C)); Soon(); }
        void ConfigNews()
        {
            if (!Roles.Server) return; if (ServerConfig.Damaged) { Banner(W("서버 설정 파일이 깨져 읽을 수 없습니다. 예비도 없어 서버를 켜지 않았습니다. 깨진 파일은 지우지 않고 server.json.broken 으로도 남겨 두었습니다."), ("새로 시작…", async () => { if (!await Dialogs.Confirm(this, "새로 시작하면 사용자와 공유 폴더를 다시 만들어야 합니다. 저장한 사이트는 그대로입니다. 깨진 파일은 남겨 둡니다.", "새로 시작")) return; Banner(null); ServerConfig.StartOver(); Servers.Apply(); RefreshPage(); }, true), ("설정 폴더 열기", () => Kit.Open(Kit.DataDir), false)); return; }
            if (ServerConfig.Notice == "restored") { void Seen() { ServerConfig.Notice = null; Banner(null); } Banner(W("서버 설정 파일이 깨지거나 비어 있어 예비로 되살렸습니다. 사용자와 공유 폴더를 한 번 확인해 주세요."), ("사용자 보기", () => { Seen(); ShowPage("users"); }, true), ("닫기", Seen, false)); return; }
            var l = ServerConfig.LostUsers(); void Done() { Kit.Set("lost.checked", true); Banner(null); } if (l.Count == 0) { Kit.Set("lost.checked", true); return; } Banner(ServerConfig.LostText(l), ("사용자 만들기", () => { Done(); _ = AddUser(); }, true), ("닫기", Done, false));
        }
        void MakeTray() { if (_tray && HideOnClose && !Shot.On) Tray.Show("SyncPier", NowApp.ShowMain, ("열기", NowApp.ShowMain), (null, null), ("끝내기", Quit)); else Tray.Hide(); }
        public override void OnSecondInstance(string cwd, string[] args) => Open_(args); void Open_(string[] a) { var u = a.FirstOrDefault(x => x.Contains("://")); if (u != null && Roles.Client) try { _ = Connect(Site.Parse(u)); } catch (RemoteException e) { _ = Dialogs.Error(this, e.Message); } }
        void Apply_() { C.Save(); _ = Task.Run(() => { Servers.Apply(); var f = Sys.Firewall(C); Dispatcher.UIThread.Post(() => { _fw = f; MakeTray(); Soon(); }); }); }

        // ── 화면 갱신: 보일 것이 달라졌을 때만 새로 그림 ──
        void Soon() => Dispatcher.UIThread.Post(async () => { if (_queued) return; _queued = true; await Task.Delay(250); _queued = false; if (!IsVisible || Page is not ("server" or "users" or "sites" or "activity")) return; if (Page == "activity") { FillActivity(); return; } if (Sig() is var s && s != _sig && !Avalonia.VisualTree.VisualExtensions.GetVisualDescendants(Body).OfType<TextBox>().Any(b => b.IsFocused)) RefreshPage(); });
        string Sig() => Page switch { "server" => string.Join("|", Servers.All.Select(l => l.Name + Up(l) + Servers.ErrorOf(l))) + C.On + C.Users.Count + _fw + Service.Mode + Back.Attached, "users" => string.Join("|", C.Users.Select(u => u.Name + u.Enabled + u.LastLogin + u.Mounts.Count + u.Keys.Count + u.Expires)), "sites" => string.Join("|", Sites.Shown.Select(x => x.Name + x.Url)), _ => "" };
        void Pulse() { if (Roles.Server) Badge("activity", Hub.Sessions.Values.Count(x => x.User.Length > 0 && !x.Aux) is > 0 and var n ? n.ToString() : null); if (_t != null) { if (NowNet.Labs.Tick(_t.Busy) && !IsActive) Notify.Send("SyncPier", W("전송이 모두 끝났습니다.")); if (IsVisible) FillJobs(); } if (IsVisible && Page == "activity") FillActivity(); }
        static TCheck Sw(string text, bool on, Action<bool> set) { var c = new TCheck(text) { Checked = on }; c.CheckedChanged += (s, e) => set(c.Checked); return c; }
        static bool Up(IListener l) => Shot.On ? l != Servers.Dav : Servers.IsUp(l); static string Who => I18n.Tx("사용자", "User");
        static string Size(long b) => b < 1024 ? b + " B" : b < 1 << 20 ? (b / 1024.0).ToString("0.#") + " KB" : b < 1L << 30 ? (b / 1048576.0).ToString("0.#") + " MB" : (b / 1073741824.0).ToString("0.##") + " GB";
        async Task Try(Func<Task> f) { try { await f(); } catch (Exception e) when (e is not OperationCanceledException) { await Dialogs.Error(this, I18n.Keep(e is RemoteException ? e.Message : Remotes.Friendly(e))); } }

        // ───────────── 서버 ─────────────
        void ServerPage(StackPanel f)
        {
            _sig = Sig(); bool bg = Back.Attached; var up = Servers.All.Where(Up).ToList(); Header(f, "서버", C.On ? bg ? "창과 따로 뒤에서 돌고 있습니다" : up.Count > 0 ? "다른 기기의 접속을 기다리고 있습니다" : "켜는 중이거나 켜지 못한 것이 있습니다" : "꺼져 있습니다. 켜면 다른 기기가 이 컴퓨터의 폴더에 접속할 수 있습니다", new TButton(C.On ? "서버 끄기" : "서버 켜기", C.On ? BtnKind.Normal : BtnKind.Primary, C.On ? "stop" : "play", () => { C.On = !C.On; Apply_(); RefreshPage(); }));
            if (C.Users.Count == 0) f.Children.Add(new TCard("시작하기", "사용자를 만들고 공유할 폴더를 고르세요. 다른 기기에서 그 이름과 비밀번호로 접속합니다.").Full(new TButton("사용자 만들기", BtnKind.Primary, "plus", () => _ = AddUser())));
            if (C.On && _fw is { } w) f.Children.Add(new TCard("방화벽이 막고 있을 수 있습니다", W("{0} 방화벽이 켜져 있습니다. 다른 기기가 접속하지 못하면 이 명령을 터미널에서 직접 실행하세요. SyncPier 는 이 명령을 실행하지 않습니다.", w.name)).Full(L.Mono(w.cmd), new TButton("복사", BtnKind.Normal, "copy", () => { _ = NowApp.Copy(w.cmd); Toast("복사했습니다"); })));
            var p = new TCard("프로토콜", "켜 둔 것만 연결을 기다립니다. 포트를 바꾸면 그 서버만 다시 시작합니다."); void P(IListener l, string name, bool on, Action<bool> set, int port, Action<int> sp)
            {
                var n = new TNumber(1, 65535, port, 136); n.LostFocus += (s, e) => { if ((int)n.Value == port) return; port = (int)n.Value; sp(port); Apply_(); if (Sys.LowPort(port)) _ = Dialogs.Command(this, W("{0} 번 포트는 관리자만 열 수 있습니다. 1024 이상을 쓰거나, 이 명령을 터미널에서 직접 실행해 낮은 포트를 허용하세요. SyncPier 는 이 명령을 실행하지 않습니다.", port), Sys.LowCommand(port)); };
                string err = C.On && on ? Servers.ErrorOf(l) : null; p.Row(name, L.Row(Sw("켬", on, v => { set(v); Apply_(); }), n, C.On && on ? Up(l) ? L.Chip("실행 중", T.Good) : L.Chip("켜지 못함", T.Danger) : null)); if (err != null && !Up(l)) p.Full(L.Text(I18n.T(err), true));
            }
            P(Servers.Now, "NOW (SyncPier 끼리)", C.Now, v => C.Now = v, C.NowPort, v => C.NowPort = v); P(Servers.Ssh, "SFTP / SCP", C.Sftp, v => C.Sftp = v, C.SftpPort, v => C.SftpPort = v); P(Servers.Ftp, "FTP / FTPS", C.Ftp, v => C.Ftp = v, C.FtpPort, v => C.FtpPort = v); P(Servers.Dav, "WebDAV", C.Dav, v => C.Dav = v, C.DavPort, v => C.DavPort = v); P(Servers.Web, "웹 (브라우저)", C.Web, v => C.Web = v, C.WebPort, v => C.WebPort = v); f.Children.Add(p);
            if (up.Count > 0)
            {
                var h = new TCard("접속 방법", "같은 네트워크의 다른 기기에서 이 주소로 접속합니다."); foreach (var ip in Shot.On ? new List<string> { "192.168.0.20" } : Net.LocalIPs().Take(3)) foreach (var (l, u) in new[] { ((IListener)Servers.Now, $"now://{ip}:{C.NowPort}"), (Servers.Ssh, $"sftp://{ip}:{C.SftpPort}"), (Servers.Ftp, $"ftp://{ip}:{C.FtpPort}"), (Servers.Dav, $"{(C.DavTls ? "https" : "http")}://{ip}:{C.DavPort}"), (Servers.Web, $"{(C.WebTls ? "https" : "http")}://{ip}:{C.WebPort}") }) if (Up(l) && (l != Servers.Now || C.Now)) h.Full(L.Split(L.Mono(u), new TButton("복사", BtnKind.Ghost, "copy", () => { _ = NowApp.Copy(u); Toast("복사했습니다"); })));
                h.Full(new TButton("서버 키 지문 보기", BtnKind.Ghost, "key", async () => { var (a, b) = await Task.Run(() => (SshServer.LoadKey().Fingerprint(), Cert.Fingerprint())); await Dialogs.Info(this, "SSH (RSA)\n" + a + "\n\nTLS\n" + b, "서버 키 지문"); })); f.Children.Add(h);
            }
            var a = new TCard("창 없이 켜 두기", Service.Has ? "내 계정의 systemd 서비스(syncpier.service)로 돕니다. 창을 닫아도 서버가 켜져 있습니다. 관리자 권한은 쓰지 않습니다." : "이 시스템에는 내 계정의 systemd 가 없어, 로그인하면 창을 숨긴 채 켭니다."); string mode = Shot.On ? "service" : Service.Mode; a.Full(Sw(Service.Has || Shot.On ? "로그인하면 서버를 뒤에서 켜기" : "로그인하면 켜기", mode != "off", v => _ = SetAuto(v)));
            if (mode == "service" && !Service.Lingers) a.Full(L.Text("로그인하기 전에도 돌게 하려면 이 명령을 터미널에서 직접 실행하세요:", true), L.Mono(Shot.On ? "loginctl enable-linger $USER" : Service.Linger)); f.Children.Add(a);
            var s = new TCard("보안"); s.Full(Sw("집 · 회사 네트워크에서만 접속 받기 (인터넷 주소는 거절)", C.LanOnly, v => { C.LanOnly = v; Apply_(); }), Sw("같은 네트워크의 SyncPier 에 이 서버를 보이기", C.Discovery, v => { C.Discovery = v; Apply_(); }), Sw("FTP 는 암호화(TLS)만 받기", C.FtpTlsRequired, v => { C.FtpTlsRequired = v; Apply_(); }), Sw("WebDAV 를 HTTPS 로", C.DavTls, v => { C.DavTls = v; Apply_(); }), Sw("웹을 HTTPS 로", C.WebTls, v => { C.WebTls = v; Apply_(); }), Sw("접속한 사람이 지운 파일은 휴지통으로", C.Recycle, v => { C.Recycle = v; Apply_(); }), Sw("공유 폴더 밖을 가리키는 링크도 열기 (켜면 그 링크가 가리키는 곳까지 보입니다)", Vfs.LinksOut, v => { Vfs.LinksOut = v; Apply_(); })); f.Children.Add(s);
            var m = new TCard("이름 · 속도"); var nm = new TInput(260, null, C.ServerName); nm.LostFocus += (x, e) => { if (nm.Text?.Trim() is { Length: > 0 } t && t != C.ServerName) { C.ServerName = t; Apply_(); } }; m.Row("다른 기기에 보이는 이름", nm); void K(string label, int now, Action<int> set) { var n = new TNumber(0, 10_000_000, now, 140); n.LostFocus += (x, e) => { if ((int)n.Value != now) { now = (int)n.Value; C.Limits.Preset = Limits.Custom; set(now); Apply_(); } }; m.Row(label, n); }
            K("받는 속도 제한 (KB/s, 0 = 없음)", C.Limits.Effective().UpKBs, v => C.Limits.UpKBs = v); K("보내는 속도 제한 (KB/s, 0 = 없음)", C.Limits.Effective().DownKBs, v => C.Limits.DownKBs = v); f.Children.Add(m);
        }
        async Task SetAuto(bool on) { bool ok = false; string err = null; await Task.Run(() => { if (on && !C.On) { C.On = true; C.Save(); } if (on && Service.Has && !Back.Attached) Servers.StopAll(); ok = Service.Set(on ? Service.Has ? "service" : "login" : "off", out err); if (!ok) Servers.Apply(); }); if (!ok) await Dialogs.Error(this, I18n.Keep(I18n.T(err ?? "바꾸지 못했습니다."))); await Task.Delay(1500); MakeTray(); RefreshPage(); }

        // ───────────── 사용자 ─────────────
        void UsersPage(StackPanel f)
        {
            _sig = Sig(); Header(f, "사용자", "사용자마다 볼 수 있는 폴더와 권한을 정합니다", new TButton("사용자 만들기", BtnKind.Primary, "plus", () => _ = AddUser())); if (C.Users.Count == 0) f.Children.Add(new TCard("아직 사용자가 없습니다", "사용자가 있어야 다른 기기에서 접속할 수 있습니다."));
            foreach (var u in C.Users.ToList())
            {
                var c = new TCard(I18n.Keep(u.Name), I18n.Keep((u.LastLogin.Length > 0 ? W("마지막 로그인 {0}", u.LastLogin) : W("아직 로그인한 적이 없습니다")) + (u.Expires.Length > 0 ? " · " + W(u.Expired ? "기한이 지남 ({0})" : "{0} 까지", u.Expires) : "") + (u.Keys.Count > 0 ? " · " + W("SSH 키 {0}개", u.Keys.Count) : "")));
                User U() => C.Find(u.Name); Mount M(string n) => U()?.Mounts.FirstOrDefault(x => x.Name == n);
                foreach (var m in u.Mounts.ToList()) c.Full(L.Split(L.Stack(L.Bold(I18n.Keep(m.Name)), L.Text(I18n.Keep(Tilde(m.Path)), true)), Sw("쓰기 허용", m.Write, v => { if (M(m.Name) is { } x) x.Write = v; Apply_(); }), new TButton("", BtnKind.Ghost, "trash", () => { if (U() is { } x) x.Mounts.RemoveAll(y => y.Name == m.Name); Apply_(); RefreshPage(); }, "공유 그만두기 (폴더는 그대로)")));
                c.Full(L.Row(new TButton("폴더 추가", BtnKind.Normal, "folder", () => _ = Try(async () => { if (await Files.Folder(this, "공유할 폴더") is not { } d) return; if (U() is { } x) AddMount(x, d); Apply_(); RefreshPage(); })), new TButton("비밀번호 바꾸기", BtnKind.Normal, "key", async () => { var p = await Dialogs.Input(this, "새 비밀번호 (8자 이상)", "", null, true); if (p == null) return; if (p.Length < 8) { await Dialogs.Error(this, "비밀번호는 8자 이상이어야 합니다."); return; } U()?.SetPassword(p); Apply_(); Toast("비밀번호를 바꿨습니다"); }),
                    new TButton("SSH 공개 키", BtnKind.Normal, "lock", async () => { var k = await Dialogs.Input(this, "공개 키 한 줄을 붙여 넣으세요 (ssh-ed25519 AAAA… 또는 ssh-rsa …). 비우면 등록한 키를 모두 지웁니다.", string.Join("", u.Keys.Take(1)), "SSH 공개 키"); if (k == null || U() is not { } n) return; if (k.Trim().Length == 0) n.Keys.Clear(); else if (User.KeyBlob(k.Trim()) == null) { await Dialogs.Error(this, "공개 키 형식이 아닙니다."); return; } else if (!n.Keys.Contains(k.Trim())) n.Keys.Add(k.Trim()); Apply_(); RefreshPage(); }),
                    new TButton(u.Enabled ? "잠시 막기" : "다시 허용", BtnKind.Normal, u.Enabled ? "pause" : "play", () => { if (U() is { } x) x.Enabled = !u.Enabled; Apply_(); RefreshPage(); }), new TButton("지우기", BtnKind.Ghost, "trash", async () => { if (await Dialogs.Confirm(this, W("사용자 {0} 을(를) 지울까요? 공유한 폴더와 파일은 그대로 있습니다.", u.Name), "지우기", "취소", true)) { C.Users.RemoveAll(x => x.Name == u.Name); Apply_(); RefreshPage(); } }))); f.Children.Add(c);
            }
        }
        static void AddMount(User u, string dir, bool write = false) { string n = Program.MountName(dir), b = n; for (int i = 2; u.Mounts.Any(m => m.Name.Equals(n, StringComparison.OrdinalIgnoreCase)); i++) n = b + " " + i; u.Mounts.Add(new Mount { Name = n, Path = dir, Write = write }); }
        async Task AddUser()
        {
            TInput n = new(300, "영어 · 숫자 (예: family)"), p = new(300, "8자 이상", "", 1, true); string dir = null; var dl = L.Text("아직 고르지 않음", true); var wr = new TCheck("올리기 · 지우기도 허용"); while (await Dialogs.Custom(this, "사용자 만들기", "다른 기기에서 이 이름과 비밀번호로 접속합니다.", new[] { "만들기", "취소" }, b => b.Body.Children.Add(new StackPanel { Spacing = 8, Children = { L.Text("이름"), n, L.Text("비밀번호"), p, L.Text("공유할 폴더"), L.Row(new TButton("고르기…", BtnKind.Normal, "folder", async () => { if (await Files.Folder(this, "공유할 폴더") is { } d) { dir = d; dl.Text = Tilde(d); } }), dl), wr } })) == 0)
            {
                string t = n.Text?.Trim() ?? "", e = !Program.ValidName(t) ? "이름은 영어 · 숫자 · . _ - 로 32자까지입니다." : C.Find(t) != null ? "이미 있는 이름입니다." : (p.Text ?? "").Length < 8 ? "비밀번호는 8자 이상이어야 합니다." : dir == null ? "공유할 폴더를 고르세요." : null; if (e != null) { await Dialogs.Error(this, e); foreach (var x in new Control[] { n, p, dl, wr }) (x.Parent as Panel)?.Children.Remove(x); continue; }
                var u = new User { Name = t }; u.SetPassword(p.Text); AddMount(u, dir, wr.Checked); C.Users.Add(u); Apply_(); RefreshPage(); return;
            }
        }

        // ───────────── 활동 ─────────────
        TList _ses, _log;
        Control ActivityPage()
        {
            _ses = new TList { EmptyText = "접속한 기기가 없습니다" }.Col(Who, 120).Col("프로토콜", 90).Col("주소", 150).Col("받은 양", 100, 1).Col("보낸 양", 100, 1).Col("하는 일", 340); _log = new TList { EmptyText = "아직 활동이 없습니다", Sortable = false }.Col("시각", 130).Col("프로토콜", 90).Col(Who, 120).Col("주소", 150).Col("내용", 460); FillActivity();
            var g = new Grid { RowDefinitions = new RowDefinitions("*,10,2*") }; g.Children.Add(_ses); Grid.SetRow(_log, 2); g.Children.Add(_log); return FillPage("활동", "지금 접속한 기기와 최근에 한 일", g, null, new TButton("고른 접속 끊기", BtnKind.Normal, "stop", () => { foreach (var r in _ses.SelectedRows) (r.Tag as Hub.Session)?.Kick?.Invoke(); }));
        }
        void FillActivity()
        {
            if (_ses == null || Page != "activity") return; var sel = _ses.SelectedRows.Select(r => (r.Tag as Hub.Session)?.Id).ToHashSet(); if (sel.Count == 0) _ses.SetRows(Hub.Sessions.Values.Where(x => !x.Aux).OrderBy(x => x.Since).Select(x => new TRow(x, x.User, x.Proto, x.Remote, Size(x.Up), Size(x.Down), I18n.T(x.Doing)))); List<Hub.Ev> l; lock (Hub.Events) l = Hub.Events.ToList(); if (l.Count > 0 && _log.Tag == (object)l[^1] && _log.Rows.Count > 0) return; _log.Tag = l.LastOrDefault(); _log.SetRows(Enumerable.Reverse(l).Take(500).Select(e => new TRow(e, e.At.ToString("MM-dd HH:mm:ss"), e.Proto, e.User, e.Remote, I18n.T(e.Text))));
        }

        // ───────────── 설정 ─────────────
        void More(StackPanel f)
        {
            var r = new TCard("사용할 기능", "이 컴퓨터에서 쓰지 않는 쪽은 꺼 두면 화면에서도 사라집니다. 꺼도 설정은 지워지지 않습니다."); var g = new TSegment("둘 다", "파일 전송만", "서버만") { SelectedIndex = Roles.Name == "both" ? 0 : Roles.Name == "client" ? 1 : 2 }; g.SelectedIndexChanged += async (s, e) => { int i = g.SelectedIndex; if (i == 2 && Moving) { await Dialogs.Info(this, "파일을 주고받는 중에는 끌 수 없습니다."); RefreshPage(); return; } string err = null; await Task.Run(() => { Roles.Asked(); Roles.Switch(i != 1, i != 2, false, out err); Servers.Apply(); }); if (err != null) await Dialogs.Error(this, err); Menu_(); MakeTray(); ShowPage("settings"); }; r.Full(g); f.Children.Insert(Math.Min(1, f.Children.Count), r);
            var c = new TCard("파일 전송"); c.Full(Sw("서버가 켜져 있거나 전송 중이면 창을 닫아도 알림 영역에 남기기", Kit.GetBool("tray.stay", true), v => { Kit.Set("tray.stay", v); MakeTray(); })); if (!_tray) c.Full(L.Text("이 데스크톱에는 알림 영역이 없어 창을 닫으면 앱이 끝납니다. 서버를 계속 켜 두려면 '창 없이 켜 두기' 를 쓰세요.", true));
            c.Full(L.Text(!Shot.On && System.Security.Cryptography.ProtectedData.InFile ? "저장한 비밀번호: 이 데스크톱에는 쓸 수 있는 열쇠고리가 없어, 푸는 열쇠를 나만 읽을 수 있는 파일에 둡니다. 내 계정으로 도는 다른 프로그램은 읽을 수 있습니다." : "저장한 비밀번호: 푸는 열쇠는 데스크톱의 열쇠고리에 있습니다.", true)); foreach (var kv in Trust.All().Take(40)) c.Full(L.Split(L.Stack(L.Text(I18n.Keep(kv.Key)), L.Text(kv.Value, true)), new TButton("잊기", BtnKind.Ghost, "trash", () => { Trust.Remove(kv.Key); RefreshPage(); }))); f.Children.Insert(Math.Min(2, f.Children.Count), c);
        }
        void LabCard(TCard c) { foreach (var x in NowNet.Labs.All) c.Full(Sw(x.Name, NowNet.Labs.On(x.Key), async v => { if (v && x.Confirm != null && !await Dialogs.Confirm(this, x.Confirm)) { RefreshPage(); return; } NowNet.Labs.Turn(x, v); }), L.Text(x.Key == "done" ? "SyncPier 창이 뒤에 있을 때 대기열의 전송이 모두 끝나면 데스크톱 알림을 보냅니다." : x.Desc, true)); }
        public override IEnumerable<WizardStep> WizardSteps()
        {
            int role = Roles.Name == "both" ? 0 : Roles.Name == "client" ? 1 : 2; return new[]
            {
                Wizard.Look(), new WizardStep("무엇에 쓸까요?", "나중에 설정에서 언제든지 바꿀 수 있습니다.", p => { var l = new[] { ("둘 다", "이 컴퓨터의 폴더를 나누고, 다른 서버의 파일도 주고받습니다."), ("파일 전송만", "다른 서버에 접속해 파일을 주고받습니다."), ("서버만", "다른 기기가 이 컴퓨터의 폴더에 접속합니다.") }; var c = new TCard(); for (int i = 0; i < 3; i++) { int k = i; var t = new TCheck(l[i].Item1, true, "role") { Checked = role == i }; t.CheckedChanged += (s, e) => { if (t.Checked) role = k; }; c.Full(t, L.Text(l[i].Item2, true)); } p.Children.Add(c); }, async () => { string err = null; int i = role; await Task.Run(() => { Roles.Asked(); Roles.Switch(i != 1, i != 2, false, out err); }); Menu_(); return err; }),
                new WizardStep("처음 사용자", "다른 기기에서 접속할 때 쓸 이름과 폴더입니다. 서버는 '서버 켜기' 를 눌러야 켜집니다.", p => p.Children.Add(new TCard().Full(L.Text(C.Users.Count == 0 ? "아직 사용자가 없습니다." : I18n.Keep(string.Join(", ", C.Users.Select(u => u.Name)))), new TButton("사용자 만들기", BtnKind.Normal, "plus", () => _ = AddUser())))) { When = () => role != 1 },
            };
        }
    }
}
