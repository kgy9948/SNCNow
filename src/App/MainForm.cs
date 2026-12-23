// 창 하나에 두 부분: '서버' (이 PC 의 폴더를 내줌) 와 '파일 전송' (다른 서버에 접속). 첫 화면은 둘을 한눈에.
// 서버 쪽 화면은 Server\MainForm.Server.cs, 파일 전송 쪽은 Client\MainForm.Files.cs
using System;
using System.Collections.Generic;
using System.Drawing;
using System.IO;
using System.Linq;
using System.Threading.Tasks;
using System.Windows.Forms;
using NowKit;
using NowKit.UI;
using NowNet;
using SncClient;

namespace SNCNow
{
    public sealed partial class MainForm : KitForm
    {
        public static bool StartInTray;
        public static string StartUrl, StartPage;
        static NotifyIcon _tray;
        static bool _exit, _demo;
        static FileSystemWatcher _watch;
        readonly Timer _tick = new Timer { Interval = 400 };
        int _ticks;
        Action _onTick;      // 파일 화면 · 한눈에: 0.4초마다
        Action _onSecond;    // 서버 화면: 1.2초마다

        public MainForm() : base(1220, 800)
        {
            var wa = Screen.FromPoint(Cursor.Position).WorkingArea;   // 두 창 파일 화면의 단추가 잘리지 않는 크기
            MinimumSize = new Size(Math.Min(T.Dpi(980), wa.Width - 40), Math.Min(T.Dpi(600), wa.Height - 40));
            Content.ControlAdded += (s, e) => DarkScroll.Apply(e.Control);
            AddPage("home", "한눈에", "\uE80F", BuildHome);
            AddHead("서버");
            AddPage("server", "서버", "\uE968", BuildServer);
            AddFillPage("users", "사용자", "\uE716", BuildUsers);
            AddFillPage("sessions", "접속", "\uE703", BuildSessions);
            AddFillPage("activity", "활동", "\uE81C", BuildActivity);
            AddPage("smb", "Windows 공유", "\uE838", BuildSmb);
            AddHead("파일 전송");
            AddFillPage("files", "파일", "\uE8AB", BuildFiles);
            AddFillPage("sites", "사이트", "\uE734", BuildSites);
            AddPage("find", "네트워크에서 찾기", "\uE721", BuildFind);
            ExtraSettings = BuildMore;
            AddSettingsPage();

            if (_local == null) _local = Kit.Get("local.dir", Environment.GetFolderPath(Environment.SpecialFolder.UserProfile));
            if (_local.Length > 0 && !Directory.Exists(_local)) _local = Environment.GetFolderPath(Environment.SpecialFolder.UserProfile);
            Trust.Ask = AskTrust;
            Activated += (s, e) => { if (!_demo && Sites.ReloadIfChanged() && (Page == "sites" || Page == "home")) RefreshPage(); };

            _tick.Tick += (s, e) =>
            {
                _ticks++;
                if (!_demo && _ticks % 3 == 0) Labs.Tick(this, _conns.Any(c => c.Tx.Busy));   // 숨어 있어도 (전송 중 잠자기 막기 · 끝나면 알림)
                if (!Visible) return;
                _onTick?.Invoke();
                if (_ticks % 3 == 0) _onSecond?.Invoke();
            };
            _tick.Start();
            Action ch = () => { if (!IsDisposed && IsHandleCreated) BeginInvoke(new Action(() => { if (Page == "home" || Page == "server") _onSecond?.Invoke(); SyncTray(Visible); })); };
            Action<Hub.Ev> lg = e => { if (!IsDisposed && IsHandleCreated) BeginInvoke(new Action(() => { if (Page == "activity") RefreshSoon(); if (!_demo && Labs.ShouldNotify(e)) NotifyLogin(e); })); };
            Servers.Changed += ch; Hub.Logged += lg;
            FormClosed += (s, e) => { Servers.Changed -= ch; Hub.Logged -= lg; _tick.Dispose(); };
            SetupTray();
            if (!_demo && _watch == null) _watch = Program.Watch();
            Instance.Listen(r => Ui(() => Cur?.OpenRequest(r)));
            Shown += (s, e) =>
            {
                if (StartInTray) { StartInTray = false; BeginInvoke(new Action(ToTray)); return; }
                Warn();
                var url = StartUrl; var page = StartPage; StartUrl = StartPage = null;
                if (page != null) ShowPage(page);
                if (url != null && !_demo) OpenRequest("url:" + url);
                // 처음 켰을 때 (설정에 완료 표시가 없으면) 처음 설정 마법사 — 로그온 자동 실행 · 주소를 주고 연 때는 띄우지 않음
                else if (!_demo && !FirstRun.Done) BeginInvoke(new Action(OpenSetup));
                else if (!_demo) BeginInvoke(new Action(() => CheckPorts()));
            };
        }
        /// <summary>왼쪽 메뉴의 구역 이름</summary>
        void AddHead(string text) => Nav.Items.Add(new TNav.Item { Separator = true, Text = text });

        protected override void OnLeavePage(string key) { _onTick = _onSecond = null; _refreshLocal = _refreshRemote = _refreshBar = null; }

        /// <summary>다시 실행했을 때 넘어온 일: "" = 창 열기, "page:이름", "url:주소", "tray" = 아무것도 안 함</summary>
        void OpenRequest(string r)
        {
            if (r == "tray") return;
            if (r == "exit" && _demo) { _exit = true; Close(); return; }
            ShowMain();
            if (r.StartsWith("page:")) ShowPage(r.Substring(5));
            else if (r.StartsWith("url:")) try { var u = r.Substring(4); Connect(Sites.Find(u)?.Clone() ?? SncClient.Site.Parse(u)); } catch (Exception ex) { Dialogs.Error(this, ex.Message); }
        }

        void OpenSetup()
        {
            Setup.EditSite = (o, st) => EditSite(st, true);
            FirstRun.Run(this, Setup.Steps);
            var d = Kit.Get("local.dir", _local);
            if (Directory.Exists(d)) _local = d;
            if (IsDisposed) return;
            RefreshPage(); SyncTray(); CheckFirewall();
        }

        // ═══════════ 서버 켜기 · 끄기 ═══════════
        static bool ServerOn => _demo ? Hub.Config.On : Hub.Config.On && Servers.All.Any(l => l.Running);
        static bool Up(IListener l) => l == Servers.Now ? Servers.Now.Shared : l.Running;

        void SetServer(bool on)
        {
            if (_demo) return;
            Hub.Config.On = on; Hub.Config.Save(); Servers.Apply();
            SyncTray();
            RefreshPage();
            if (on) { if (!CheckPorts(true)) CheckFirewall(); }
        }

        /// <summary>켜려는 포트를 다른 프로그램이 쓰고 있으면 쉬운 말로 알리고 고르게 함. 알렸으면 true</summary>
        bool CheckPorts(bool always = false)
        {
            if (_demo || !Hub.Config.On) return false;
            var busy = OldApps.Busy(Hub.Config); if (busy.Count == 0) { CheckFirewall(); return false; }
            string list = string.Join(", ", busy.Select(b => b.name + " " + b.port));
            if (!OldApps.Running)
            {
                Banner(I18n.F("다른 프로그램이 쓰고 있어 켜지 못한 포트: {0}", list), ("다른 포트로", () => { Banner(null); MovePorts(); }, true), ("설정", () => { Banner(null); ShowPage("settings"); }, false), ("닫기", () => Banner(null), false));
                return true;
            }
            AskOld(this, list);
            if (!IsDisposed) RefreshPage();
            return true;
        }
        static void MovePorts()
        {
            var r = OldApps.MovePorts(Hub.Config); Servers.Apply();
            var f = Cur; if (f == null) return;
            f.RefreshPage(); if (r.Length > 0) f.Banner(I18n.F("포트를 바꿨습니다: {0}", r), ("닫기", () => f.Banner(null), false));
        }

        /// <summary>옛 ServerNow 가 같은 포트로 켜져 있을 때 (끄는 것은 단추를 눌렀을 때만)</summary>
        internal static void AskOld(IWin32Window owner, string list)
        {
            TCheck auto = null;
            int r = Dialogs.Custom(owner, "ServerNow 가 켜져 있습니다",
                I18n.F("따로 설치한 ServerNow 가 같은 포트({0})를 쓰고 있습니다. 포트 하나는 한 프로그램만 쓸 수 있어서, 그대로 두면 SNCNow 의 서버가 켜지지 않습니다.\n\n• 다른 포트로: ServerNow 는 그대로 두고 SNCNow 만 비어 있는 번호를 씁니다. 접속하는 기기에서 새 번호를 넣어야 합니다.\n• ServerNow 끄고 이어받기: 지금 주소 그대로 SNCNow 가 맡습니다. ServerNow 에 접속 중인 기기는 한 번 끊깁니다.", list),
                new[] { "다른 포트로", "ServerNow 끄고 이어받기", "나중에" }, b =>
                {
                    auto = new TCheck("ServerNow 가 로그온할 때 저절로 켜지지 않게도 하기 (이어받을 때)") { Checked = true, Margin = new Padding(0, T.Dpi(10), 0, 0) };
                    b.Body.Controls.Add(auto);
                    b.Body.Controls.Add(new Label { Text = I18n.T("ServerNow 의 설정과 파일은 지우지 않습니다."), AutoSize = true, ForeColor = T.Cur.SubText, BackColor = Color.Transparent, Margin = new Padding(0, T.Dpi(6), 0, 0) });
                }, 640);
            if (r == 0) { var s = OldApps.MovePorts(Hub.Config); Servers.Apply(); if (s.Length > 0) Dialogs.Info(owner, I18n.F("포트를 바꿨습니다: {0}", s)); }
            else if (r == 1)
            {
                if (!OldApps.Stop(auto.Checked, out var err)) { Dialogs.Error(owner, err); return; }
                Servers.Apply();
            }
        }

        bool _fwAsked;
        /// <summary>서버가 켜졌는데 방화벽 규칙이 없으면 한 번 알림 (허용은 단추를 눌렀을 때 UAC 한 번)</summary>
        void CheckFirewall()
        {
            if (_demo || _fwAsked || !Hub.Config.On || NowNet.Net.LoopbackOnly || Kit.GetBool("fw.skip", false)) return;
            _fwAsked = true;
            Task.Run(() => Sys.FirewallOk).ContinueWith(t => Ui(() =>
            {
                if (IsDisposed || t.IsFaulted || t.Result) return;
                Banner("다른 기기가 접속하려면 Windows 방화벽에서 SNCNow 를 한 번 허용해야 합니다.",
                    ("허용", () => { Banner(null); AllowFirewall(); }, true), ("다시 묻지 않기", () => { Kit.Set("fw.skip", true); Banner(null); }, false));
            }));
        }
        void AllowFirewall()
        {
            Task.Run(() => { bool ok = Sys.AllowFirewall(out var err); return (ok, err); }).ContinueWith(t => Ui(() =>
            {
                if (IsDisposed || t.IsFaulted) return;
                if (!t.Result.ok) Dialogs.Error(this, I18n.T(t.Result.err)); else Banner(I18n.T("방화벽에서 허용했습니다."), ("닫기", () => Banner(null), false));
                if (Page == "settings") RefreshPage();
            }));
        }

        // ═══════════ 알림 영역 · 닫기 ═══════════
        /// <summary>서버가 켜져 있으면 창을 닫아도 계속 (기본 켜짐)</summary>
        static bool TrayOn => Kit.GetBool("tray", true);
        /// <summary>서버가 꺼져 있어도 닫으면 알림 영역으로 (사용자가 고른 경우만)</summary>
        static bool TrayAlways => Kit.GetBool("tray.always", false);
        static bool Stay => TrayAlways || TrayOn && ServerOn;
        /// <summary>닫아도 계속 도는 상태면 아이콘은 늘 보임 (창을 열고 닫을 때마다 사라졌다 생기지 않게)</summary>
        internal static void SyncTray(bool windowOpen = true) { if (_tray != null && !DevShot.On) _tray.Visible = Stay && !_demo || !windowOpen; }
        void SetupTray()
        {
            if (_tray != null) return;
            _tray = new NotifyIcon { Icon = Icon, Text = "SNCNow", Visible = false }; NoFlicker.KeepTrayIcon(_tray); SyncTray();
            var m = new ContextMenuStrip { Renderer = new TMenuRenderer() };
            m.Items.Add("", null, (s, e) => ShowMain());
            m.Items.Add("", null, (s, e) => { ShowMain(); Cur?.ShowPage("files"); });
            m.Items.Add(new ToolStripSeparator());
            m.Items.Add("", null, (s, e) => Cur?.SetServer(!Hub.Config.On));
            m.Items.Add(new ToolStripSeparator());
            m.Items.Add("", null, (s, e) => Cur?.Quit());
            _tray.ContextMenuStrip = m;
            _tray.DoubleClick += (s, e) => ShowMain();
            void Texts()
            {
                m.Items[0].Text = I18n.T("열기"); m.Items[1].Text = I18n.T("파일 전송 열기");
                m.Items[3].Text = I18n.T(Hub.Config.On ? "서버 끄기" : "서버 켜기"); m.Items[5].Text = I18n.T("끝내기");
                _tray.Text = TrayText();
            }
            m.Opening += (s, e) => Texts(); Texts();
        }
        static string TrayText()
        {
            var on = Servers.All.Where(Up).Select(l => l.Name).ToList();
            var t = "SNCNow — " + (on.Count == 0 ? I18n.T("서버 꺼짐") : string.Join(", ", on) + " · " + I18n.F("접속 {0}개", Hub.Sessions.Count));
            return t.Length > 63 ? t.Substring(0, 63) : t;
        }
        static void ShowMain()
        {
            var f = Cur; if (f == null) return;
            f.ShowInTaskbar = true; f.Show(); if (f.WindowState == FormWindowState.Minimized) f.WindowState = FormWindowState.Normal; f.Activate(); SyncTray();
        }
        void ToTray()
        {
            Hide();
            _tray.Icon = Icon; _tray.Text = TrayText(); _tray.Visible = true;
            if (!Kit.GetBool("tray.told", false))
            {
                Kit.Set("tray.told", true);
                _tray.ShowBalloonTip(4000, "SNCNow", I18n.T("알림 영역에서 계속 실행합니다. 끝내려면 아이콘을 오른쪽 클릭하세요."), ToolTipIcon.Info);
            }
        }
        /// <summary>실험실 '접속 알림': 아이콘이 숨어 있어도 잠깐 띄워 풍선 알림</summary>
        static void NotifyLogin(Hub.Ev e)
        {
            if (_tray == null) return;
            bool was = _tray.Visible;
            if (!was) _tray.Visible = true;
            _tray.ShowBalloonTip(5000, "SNCNow", I18n.F("{0} 님이 접속했습니다 — {1} ({2})", e.User, e.Remote, e.Proto), ToolTipIcon.Info);
            if (was) return;
            var t = new Timer { Interval = 8000 };
            t.Tick += (s, a) => { t.Dispose(); if (Cur?.Visible == true) SyncTray(); };
            t.Start();
        }
        void Quit() { if (!ConfirmTransfers()) return; _exit = true; if (_tray != null) _tray.Visible = false; Close(); }
        bool ConfirmTransfers() => _demo || !_conns.Any(c => c.Tx.Busy) || Dialogs.Confirm(this, "아직 전송 중입니다. 멈추고 끝낼까요?", "끝내기", "취소", true);

        public override string UpdateBlock => !_demo && _conns.Any(c => c.Tx.Busy) ? "아직 파일을 전송하는 중입니다. 끝나면 업데이트할 수 있습니다." : null;
        protected override void OnFormClosing(FormClosingEventArgs e)
        {
            if (!_exit && !_demo && !Rebuilding && e.CloseReason == CloseReason.UserClosing)
            {
                if (Stay) { e.Cancel = true; ToTray(); }   // 서버 · 전송은 그대로 계속
                else if (!ConfirmTransfers()) { e.Cancel = true; return; }
            }
            if (!Rebuilding && !e.Cancel) { foreach (var c in _conns) { c.Tx.Shutdown(); c.Sess.Dispose(); } if (_tray != null) _tray.Visible = false; }
            base.OnFormClosing(e);
        }

        /// <summary>관리자만 볼 수 있는 폴더를 공유할 때: 지금 창을 닫고 관리자 권한으로 다시 엶</summary>
        void RestartAsAdmin()
        {
            if (_demo || !ConfirmTransfers()) return;
            Instance.Release(); Servers.StopAll();
            if (Kit.RelaunchElevated("--page server")) { _exit = true; Close(); return; }
            Instance.First(""); Servers.Apply(); RefreshPage();
        }

        // ═══════════ 알릴 것 (공용 네트워크 · sshd) ═══════════
        void Warn()
        {
            if (_demo || !Hub.Config.On) return;
            Task.Run(() => (pub: Sys.PublicNetworks(), sshd: Servers.Ssh.Error != null && Sys.SshdRunning())).ContinueWith(t =>
            {
                if (IsDisposed || t.IsFaulted) return;
                var (pub, sshd) = t.Result;
                Ui(() =>
                {
                    if (IsDisposed) return;
                    if (sshd) Banner(I18n.F("Windows OpenSSH 서버(sshd)가 {0}번 포트를 쓰고 있어 SFTP 를 켜지 못했습니다. 설정에서 SFTP 포트를 바꾸세요 (예: 2222).", Hub.Config.SftpPort), ("설정", () => ShowPage("settings"), true), ("닫기", () => Banner(null), false));
                    else if (pub.Count > 0) Banner(I18n.F("연결된 네트워크({0})가 '공용'이라 다른 기기에서 이 PC 가 막혀 있습니다.", string.Join(", ", pub)),
                        ("개인 네트워크로 바꾸기", () => { if (Sys.SetPrivate(out var err)) Banner(null); else Dialogs.Error(this, I18n.T(err)); }, true), ("닫기", () => Banner(null), false));
                });
            });
        }

        // ═══════════ 한눈에: 서버 + 파일 전송 ═══════════
        void BuildHome(FlowLayoutPanel f)
        {
            var t = T.Cur; var cfg = Hub.Config;
            Header(f, "한눈에", "이 PC 의 폴더를 내주고(서버), 다른 서버와 파일을 주고받습니다(파일 전송).");

            // ── 서버 ──
            var sc = new TCard("서버", "켜면 다른 기기가 이 PC 의 폴더에 접속할 수 있습니다");
            var sw = new TButton(cfg.On ? "서버 끄기" : "서버 켜기", cfg.On ? BtnKind.Normal : BtnKind.Primary, "\uE7E8");
            sw.Click += (s, e) => SetServer(!Hub.Config.On);
            var more = new TButton("서버 자세히", BtnKind.Ghost); more.Click += (s, e) => ShowPage("server");
            var st = L.Text("", false, 620);
            Full(sc, L.Row(sw, more, st));
            if (cfg.On)
            {
                var a = Addresses(cfg).Where(x => x.what != "SMB").ToList();
                if (a.Count > 0) Full(sc, AddressRows(a));
                if (cfg.Users.Count == 0)
                {
                    var add = new TButton("사용자 만들기…", BtnKind.Primary, "\uE8FA"); add.Click += (s, e) => { if (EditUser(null)) RefreshPage(); };
                    Full(sc, L.Row(add, L.Text("아직 사용자가 없어 아무도 들어올 수 없습니다. 이름 · 비밀번호와 보여 줄 폴더를 정하세요.", true, 620)));
                }
            }
            var who = L.Text("", true, 860); Full(sc, who);
            f.Controls.Add(sc);

            // ── 파일 전송 ──
            var fc = new TCard("파일 전송", "저장한 사이트나 최근에 쓴 주소로 바로 연결합니다");
            var add2 = new TButton("새 연결", BtnKind.Primary, "\uE710"); add2.Click += (s, e) => { if (_conns.Count > 0) _adding = true; ShowPage("files"); };
            var find = new TButton("네트워크에서 찾기", BtnKind.Normal, "\uE721"); find.Click += (s, e) => ShowPage("find");
            var man = new TButton("사이트 관리", BtnKind.Ghost); man.Click += (s, e) => ShowPage("sites");
            Full(fc, L.Row(add2, find, man));
            var tx = L.Text("", true, 860); Full(fc, tx);
            var recent = Recent();
            var rows = new List<(Site s, bool rec)>();
            foreach (var r in recent) { var x = Sites.Shown.FirstOrDefault(y => y.Name == r) ?? (r.Contains("://") || r.StartsWith("\\\\") ? TryParse(r) : null); if (x != null && !rows.Any(z => z.s.Url == x.Url && z.s.Name == x.Name)) rows.Add((x, true)); }
            foreach (var x in Sites.Shown) if (!rows.Any(z => z.s.Name == x.Name)) rows.Add((x, false));
            rows = rows.OrderBy(x => x.s.Auto ? 0 : 1).Take(8).ToList();
            if (rows.Count == 0) Full(fc, Sub("아직 저장한 사이트가 없습니다. '새 연결' 에서 주소를 넣거나 '네트워크에서 찾기' 로 찾아보세요."));
            int bw = Math.Max(new TButton("열기", BtnKind.Normal, "\uE8AB").Width, new TButton("연결", BtnKind.Normal, "\uE8AB").Width);
            int nw = rows.Count == 0 ? 0 : Math.Min(T.Dpi(260), rows.Max(x => TextRenderer.MeasureText(Title(x.s), t.Bold).Width) + T.Dpi(6));
            foreach (var (x, rec) in rows)
            {
                var site = x;
                bool open = _conns.Any(c => c.Sess.Site.Url == site.Url);
                var go = new TButton(open ? "열기" : "연결", BtnKind.Normal, "\uE8AB"); go.AutoWidth = false; go.Width = bw; go.Click += (s, e) => { if (_demo) { ShowPage("files"); return; } Connect(site.Clone()); };
                var nm = new Label { Text = Title(site), AutoSize = false, AutoEllipsis = true, Width = nw, Height = go.Height, TextAlign = ContentAlignment.MiddleLeft, ForeColor = t.Text, BackColor = Color.Transparent, Font = t.Bold };
                var ad = new Label { Text = site.Auto ? I18n.T(cfg.Users.Count == 0 ? "먼저 사용자를 만드세요" : "짝짓기 없이 바로 연결") : site.Url + (rec ? "   · " + I18n.T("최근") : ""), AutoSize = true, MaximumSize = new Size(T.Dpi(560), 0), ForeColor = t.SubText, BackColor = Color.Transparent };
                var row = L.Row(go, nm, ad); nm.Margin = new Padding(T.Dpi(4), 0, T.Dpi(8), 0);
                Full(fc, row);
            }
            f.Controls.Add(fc);

            void Sec()
            {
                var c = Hub.Config;
                var up = Servers.All.Where(l => _demo ? DemoUp(l) : Up(l)).Select(l => I18n.T(l.Name == "Web" ? "웹" : l.Name)).ToList();
                var bad = _demo ? new List<string>() : Servers.All.Where(l => c.On && !l.Running && l.Error != null && (l != Servers.Now || c.Now)).Select(l => l.Name).ToList();
                st.Text = !c.On ? I18n.T("꺼짐") : up.Count > 0 ? "● " + I18n.T("켜짐") + " — " + string.Join(" · ", up) + (bad.Count > 0 ? "   " + I18n.F("({0} 은(는) 시작 못 함)", string.Join(", ", bad)) : "") : bad.Count > 0 ? I18n.F("시작 못 함 — {0}. '서버 자세히' 에서 이유를 볼 수 있습니다.", string.Join(", ", bad)) : I18n.T("켠 프로토콜이 없습니다");
                st.ForeColor = c.On && up.Count > 0 ? T.Cur.Accent : bad.Count > 0 ? T.Cur.Danger : T.Cur.SubText;
                var ss = Hub.Sessions.Values.Where(x => !x.Aux).OrderBy(x => x.Id).ToList();
                who.Text = !c.On ? "" : ss.Count == 0 ? I18n.T("지금 접속한 기기가 없습니다.") : I18n.T("접속 중") + ": " + string.Join(", ", ss.Take(6).Select(x => (x.User.Length > 0 ? x.User : "?") + " (" + x.Proto + " · " + x.Remote.Split(':')[0] + ")")) + (ss.Count > 6 ? " …" : "");
                who.Visible = c.On;
                var jobs = _conns.SelectMany(x => x.Tx.Snapshot()).Where(j => !j.IsDir).ToList();
                int run = jobs.Count(j => j.State == TState.Running), wait = jobs.Count(j => j.State == TState.Queued);
                tx.Text = _conns.Count == 0 ? "" : I18n.F("연결 {0}개", _conns.Count) + " · " + (run + wait == 0 ? I18n.T("전송 없음") : I18n.F("전송 중 {0} · 대기 {1}", run, wait) + " · " + Fmt((long)jobs.Where(j => j.State == TState.Running).Sum(j => j.Speed)) + "/s");
                tx.Visible = _conns.Count > 0;
            }
            Sec(); _onSecond = Sec;
        }
        static bool DemoUp(IListener l) => Hub.Config.On && (l == Servers.Ssh ? Hub.Config.Sftp : l == Servers.Ftp ? Hub.Config.Ftp : l == Servers.Dav ? Hub.Config.Dav : l == Servers.Web ? Hub.Config.Web : Hub.Config.Now);
        static string Title(Site s) => s.Name.Length > 0 ? s.Name : s.Host;
        static Site TryParse(string u) { try { var s = SncClient.Site.Parse(u); s.Name = ""; return s; } catch { return null; } }

        // 최근에 연결한 사이트 이름 · 주소 (비밀번호는 저장하지 않음)
        static List<string> Recent() => Kit.Get("recent", "").Split('\n').Where(x => x.Length > 0).ToList();
        static void Remember(Site s)
        {
            if (_demo) return;
            var k = s.Name.Length > 0 && Sites.Find(s.Name) != null ? s.Name : s.Url;
            var l = Recent(); l.Remove(k); l.Insert(0, k); Kit.Set("recent", string.Join("\n", l.Take(6)));
        }

        // ═══════════ 설정 (한 페이지) ═══════════
        void BuildMore(FlowLayoutPanel f)
        {
            // 바로 가기: 긴 페이지에서 원하는 구역으로
            Control hs = null, hf = null, hl = null;
            var jump = new List<Control>();
            void J(string text, Func<Control> to) { var b = new TButton(text, BtnKind.Normal); b.Click += (s, e) => { var c = to(); if (c != null && f.Parent is Panel p) p.AutoScrollPosition = new Point(0, f.Top - p.AutoScrollPosition.Y + c.Top - T.Dpi(8)); }; jump.Add(b); }
            J("서버", () => hs); J("파일 전송", () => hf); J("실험실", () => hl); J("화면 · 업데이트 · 정보", () => { int i = f.Controls.IndexOf(hl); return i >= 0 && i + 1 < f.Controls.Count ? f.Controls[i + 1] : null; });
            var row = L.Row(jump.ToArray()); row.Margin = new Padding(0, 0, 0, T.Dpi(12)); f.Controls.Add(row);

            var fr = new TCard("처음 설정", "테마 · 서버 · 폴더 · 사용자 · 포트 · 전송 · 실험실을 한 단계씩 다시 정하거나, 옛 ServerNow · ClientNow 의 설정을 가져옵니다");
            var again = new TButton("처음 설정 다시…", BtnKind.Normal); again.Click += (s, e) => { if (!_demo) OpenSetup(); };
            var imp = new TButton("옛 앱에서 가져오기…", BtnKind.Normal); imp.Click += (s, e) => { if (!_demo) ImportNow(); };
            Full(fr, L.Row(again, imp));
            f.Controls.Add(fr);

            Label H(string s) { var l = new Label { Text = I18n.T(s), AutoSize = true, Font = T.Cur.Header, ForeColor = T.Cur.Text, BackColor = Color.Transparent, Margin = new Padding(0, T.Dpi(10), 0, T.Dpi(8)) }; f.Controls.Add(l); return l; }
            hs = H("서버"); BuildServerSettings(f);
            hf = H("파일 전송"); BuildFileSettings(f);
            BuildLabs(f); hl = f.Controls[f.Controls.Count - 1];
        }

        /// <summary>옛 앱의 데이터 폴더에서 복사 (설정 › 처음 설정)</summary>
        void ImportNow()
        {
            string sd = OldApps.ServerDir, cd = OldApps.ClientDir;
            if (sd == null && cd == null)
            {
                if (!Dialogs.Confirm(this, "설치한 ServerNow · ClientNow 의 설정을 찾지 못했습니다. 포터블로 쓰고 있었다면 그 폴더를 고르세요.", "폴더 고르기…", "취소")) return;
                using (var d = new FolderBrowserDialog { Description = I18n.T("ServerNow 또는 ClientNow 포터블 폴더") })
                {
                    if (d.ShowDialog(this) != DialogResult.OK) return;
                    sd = OldApps.Resolve(d.SelectedPath, "server.json"); cd = OldApps.Resolve(d.SelectedPath, "sites.json");
                }
                if (sd == null && cd == null) { Dialogs.Error(this, "이 폴더에는 가져올 설정이 없습니다."); return; }
            }
            var p = OldApps.Look(sd, cd);
            var what = (sd != null ? "• ServerNow — " + I18n.F("사용자 {0}명 · 폴더 {1}개", p.Users, p.Folders) + "\n" : "") + (cd != null ? "• ClientNow — " + I18n.F("사이트 {0}개", p.Sites) + "\n" : "");
            var msg = what + "\n" + (sd != null && Hub.Config.Users.Count > 0 ? I18n.T("지금 SNCNow 의 사용자 · 서버 설정은 ServerNow 것으로 바뀝니다 (사이트는 더해집니다).") + "\n" : "") + I18n.T("옛 앱의 파일은 바꾸거나 지우지 않습니다.");
            if (!Dialogs.Confirm(this, msg, "가져오기", "취소", false, I18n.T("옛 앱에서 가져오기"))) return;
            try
            {
                if (sd != null) { Servers.StopAll(); OldApps.ImportServer(sd); }
                if (cd != null) OldApps.ImportClient(cd, sd != null);
            }
            catch (Exception ex) { Dialogs.Error(this, ex.Message); }
            Servers.Apply(); SyncTray();
            CheckPorts();
            Kit.RequestRebuild();   // 테마 · 언어도 가져왔을 수 있음
        }

        /// <summary>실험실 (Labs): 기본 꺼짐, 켤 때 위험한 것은 한 번 더 확인. '(시스템)' 항목은 경고를 읽고 '이해했고 켭니다' 를 눌러야 켜짐</summary>
        void BuildLabs(FlowLayoutPanel f)
        {
            var card = new TCard("실험실", "아직 다듬는 중인 기능입니다.");
            var warn = L.Text("⚠ " + I18n.T("실험 기능은 불안정하거나 예고 없이 바뀌거나 빠질 수 있습니다. 문제가 생기면 끄세요."), false, 760);
            warn.ForeColor = T.Cur.Danger;
            Full(card, warn);
            foreach (var it in Labs.All)
            {
                var item = it;
                var ck = new TCheck("🧪 " + (item.Sys ? "⚠ " : "") + I18n.T(item.Name)) { Checked = !_demo && Labs.On(item.Key) };
                bool busy = false;
                void Back(bool v) { busy = true; ck.Checked = v; busy = false; }
                ck.CheckedChanged += async (s, e) =>
                {
                    if (busy || _demo) return;
                    bool want = ck.Checked;
                    if (want && item.Warn != null && !Dialogs.Confirm(this, item.Warn, "이해했고 켭니다", "취소", true, I18n.T("시스템 설정을 바꿉니다"))) { Back(false); return; }
                    if (want && item.Confirm != null && !Dialogs.Confirm(this, item.Confirm, "켜기", "취소", true)) { Back(false); return; }
                    string err = null;
                    ck.Enabled = false;
                    try { await Task.Run(() => err = Labs.TurnFromUi(item, want)); } finally { ck.Enabled = true; }
                    if (err != null) { Back(Labs.On(item.Key)); Dialogs.Error(this, I18n.T(err)); return; }
                    if (item.Sys) Banner(want ? I18n.T("바꿨습니다. 끄면 원래 값으로 돌아갑니다.") : I18n.T("원래 값으로 되돌렸습니다."), ("닫기", () => Banner(null), false));
                };
                Full(card, ck);
                var d = Sub(item.Desc); d.Margin = new Padding(T.Dpi(26), 0, 0, T.Dpi(6));
                Full(card, d);
            }
            var all = new TButton("모두 되돌리기", BtnKind.Danger, "");
            all.Click += async (s, e) =>
            {
                if (_demo || !Dialogs.Confirm(this, "모든 실험 기능을 끄고, 실험실이 바꾼 Windows 설정을 바꾸기 전 값으로 되돌릴까요?", "모두 되돌리기", "취소", true)) return;
                List<string> errs = null;
                all.Enabled = false;
                try { await Task.Run(() => errs = Labs.RevertAll(true)); } finally { all.Enabled = true; }
                if (errs.Count > 0) Dialogs.Error(this, string.Join("\n", errs));
                else Banner(I18n.T("실험실을 모두 되돌렸습니다."), ("닫기", () => Banner(null), false));
                RefreshPage();
            };
            Full(card, L.Row(all, Sub("모든 실험 기능을 끄고 바꾼 시스템 값을 원래대로 (제거할 때도 자동)")));
            Full(card, Sub("CLI: sncnow lab list · sncnow lab on|off <이름> · sncnow lab revert-all"));
            f.Controls.Add(card);
        }

        // ═══════════ 화면 예시 ═══════════
        public override IEnumerable<KeyValuePair<string, Action>> DevDialogs(string page)
        {
            if (page == "users") yield return new KeyValuePair<string, Action>("edit", () => EditUser(Hub.Config.Users[1]));
            if (page == "sites") yield return new KeyValuePair<string, Action>("edit", () => EditSite(Sites.All[2].Clone(), false));
        }
        public static void Demo() { _demo = true; DemoServer(); DemoFiles(); }
    }
}
