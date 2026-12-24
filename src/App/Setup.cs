// 처음 설정 (한 번에): 옛 앱에서 가져오기 → 무엇으로 쓸지 → 모양 → 서버 켜기 → 폴더 · 사용자 → 포트 → 인터넷 → 파일 전송 → 서버 찾기 → 실험실 → 끝
// 처음 값은 지금 설정 그대로, [다음] 을 눌러야 그 단계가 적용됨 (건너뛰면 그대로). 고른 기능의 단계만, 서버를 켜지 않으면 폴더 · 포트 단계도 나오지 않음.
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
    public static class Setup
    {
        /// <summary>화면 예시 (값을 읽기만 · 시스템 조회 없이)</summary>
        public static bool Demo;
        /// <summary>찾은 서버를 사이트로 저장할 때 여는 편집 창 (메인 창이 줌)</summary>
        public static Func<IWin32Window, Site, bool> EditSite;

        public static List<FirstRun.Step> Steps() => new List<FirstRun.Step>
        {
            Import(), Role(), FirstRun.LookStep(), Power(), Folders(), Ports(), Internet(), Files(), Network(), LabsStep(), FirstRun.EndStep(EndExtra),
        };

        static void Note(string s) => FirstRun.Changes.Add(I18n.T(s));

        // ① 옛 앱에서 가져오기 (이 PC 에 설정이 있을 때만)
        static FirstRun.Step Import() => new FirstRun.Step
        {
            Title = "쓰던 설정 가져오기", Desc = "이 PC 에서 쓰던 ServerNow · ClientNow 를 찾았습니다. 설정을 복사해 오면 바로 이어서 쓸 수 있습니다.",
            When = () => Demo || OldApps.ServerDir != null || OldApps.ClientDir != null,
            Build = (w, f) =>
            {
                string sd = Demo ? "x" : OldApps.ServerDir, cd = Demo ? "x" : OldApps.ClientDir;
                var p = Demo ? new OldApps.Peek { Users = 3, Folders = 4, Sites = 4 } : OldApps.Look(sd, cd);
                bool did = Kit.Get("imported.server", "").Length + Kit.Get("imported.client", "").Length > 0;
                var c = w.Card(f, "가져올 것");
                var s1 = new TCheck(I18n.F("ServerNow — 사용자 {0}명 · 폴더 {1}개, 포트 · 보안 · 서버 키", p.Users, p.Folders)) { Checked = sd != null && !did && Hub.Config.Users.Count == 0, Visible = sd != null };
                var c1 = new TCheck(I18n.F("ClientNow — 사이트 {0}개(저장한 비밀번호 포함), 기억한 서버, 전송 설정", p.Sites)) { Checked = cd != null && !did, Visible = cd != null };
                if (Demo) s1.Checked = c1.Checked = true;
                KitForm.Full(c, s1); KitForm.Full(c, c1);
                KitForm.Full(c, KitForm.Sub("복사만 합니다. 옛 앱의 파일은 바꾸거나 지우지 않으니 언제든 옛 앱으로 돌아갈 수 있습니다."));
                if (did) KitForm.Full(c, KitForm.Sub("전에 한 번 가져왔습니다. 다시 고르면 서버 설정은 ServerNow 것으로 바뀌고, 사이트는 없는 것만 더합니다."));
                return () =>
                {
                    if (Demo || (!s1.Checked && !c1.Checked)) return true;
                    string th = Kit.Get("theme", "auto"), lg = Kit.Get("lang", "auto");
                    if (s1.Checked) { Servers.StopAll(); OldApps.ImportServer(sd); Note(I18n.F("ServerNow 에서 가져옴 — 사용자 {0}명 · 폴더 {1}개", p.Users, p.Folders)); }
                    if (c1.Checked) { int n = OldApps.ImportClient(cd, s1.Checked || OldApps.ServerDir == null); Note(I18n.F("ClientNow 에서 가져옴 — 사이트 {0}개", n)); }
                    if (Roles.Ask)
                    {
                        Roles.Fit(s1.Checked, c1.Checked);   // 쓰던 앱에 맞추고 묻지 않음
                        if (Roles.Name != "both") Note(I18n.F("쓰던 앱에 맞춰 {0} 켰습니다 — 설정 맨 위에서 바꿀 수 있습니다", I18n.T(Roles.Server ? "서버 기능만" : "클라이언트 기능만")));
                    }
                    if (s1.Checked && Roles.Server)
                    {
                        var busy = OldApps.Busy(Hub.Config);
                        if (Hub.Config.On && busy.Count > 0 && OldApps.Running) MainForm.AskOld(w, string.Join(", ", busy.Select(b => b.name + " " + b.port)));
                        Servers.Apply(); MainForm.SyncTray();
                    }
                    if (th != Kit.Get("theme", "auto") || lg != Kit.Get("lang", "auto")) w.RestartLook();
                    return true;
                };
            }
        };

        // ② 무엇으로 쓸지 (고르지 않고 건너뛰면 둘 다, 서버는 켜지 않음)
        static bool _picked;   // 이번 마법사에서 '서버로 쓰기' 를 골랐음 → 서버 단계에서 켜기가 골라져 있음
        static FirstRun.Step Role() => new FirstRun.Step
        {
            Title = "무엇으로 쓸까요?", Desc = "고른 쪽의 화면과 설정만 보입니다. 나중에 설정 맨 위에서 바꿀 수 있습니다.",
            When = () => Demo || Roles.Ask || _asked,
            Build = (w, f) =>
            {
                string sel = Roles.Ask || Demo ? null : Roles.Name;
                var opts = new[]
                {
                    ("client", "클라이언트로 쓰기", "다른 서버 · NAS · PC 에 접속해 파일을 주고받습니다."),
                    ("server", "서버로 쓰기", "다른 기기가 이 PC 의 폴더에 접속해 파일을 가져가고 올립니다."),
                    ("both", "둘 다", "이 PC 의 폴더도 내주고, 다른 서버에도 접속합니다."),
                };
                var need = L.Text("하나를 고르거나 '건너뛰기' 를 누르세요. 건너뛰면 둘 다 쓰고, 서버는 켜지 않습니다.", true, 700);
                var btns = new List<TButton>();
                void Paint() { for (int i = 0; i < btns.Count; i++) { btns[i].Kind = opts[i].Item1 == sel ? BtnKind.Primary : BtnKind.Normal; btns[i].Text = (opts[i].Item1 == sel ? "✓ " : "") + I18n.T(opts[i].Item2); btns[i].Invalidate(); } }
                foreach (var (key, name, what) in opts)
                {
                    var k = key; var c = new TCard(null);
                    var b = new TButton(name, BtnKind.Normal) { AutoWidth = false, Width = T.Dpi(230), Height = T.Fh(40), AccessibleName = I18n.T(name) + ". " + I18n.T(what) };
                    b.Click += (s, e) => { sel = k; need.Visible = false; Paint(); };
                    btns.Add(b); var tx = L.Text(what, false, 440); KitForm.Full(c, L.Row(b, tx)); tx.Margin = new Padding(T.Dpi(10), T.Fh(11), 0, 0);
                    f.Controls.Add(c);
                }
                f.Controls.Add(need); Paint();
                return () =>
                {
                    if (Demo) return true;
                    if (sel == null) { need.ForeColor = T.Cur.Danger; need.Visible = true; return false; }
                    string was = Roles.Name; bool first = Roles.Ask;
                    if (!MainForm.SwitchRoles(w, sel != "client", sel != "server") && !MainForm.OffWhenIdle) return false;
                    Roles.Asked(); _asked = true; _picked = first && sel == "server";
                    if (first || was != sel) Note(I18n.T("쓰는 기능") + ": " + I18n.T(Roles.Label(sel)));
                    return true;
                };
            }
        };
        static bool _asked;   // 이번에 물어봤음 (이전 단계로 돌아와 다시 고를 수 있게)
        /// <summary>설정에서 '처음 설정 다시' 로 열 때는 늘 물어봄</summary>
        public static void AskRole() { _asked = true; _picked = false; }

        // ③ 서버를 쓸지 · 언제 켤지
        static FirstRun.Step Power() => new FirstRun.Step
        {
            When = () => Roles.Server, Title = "서버", Desc = Roles.Client ? "다른 기기가 이 PC 의 폴더에 접속하게 할지 정합니다. 파일을 보내고 받기만 한다면 켜지 않아도 됩니다." : "서버를 지금 켤지, 로그온할 때도 저절로 켤지 정합니다.",
            Build = (w, f) =>
            {
                var cfg = Hub.Config;
                var c = w.Card(f, "서버");
                var on = new TCheck(Roles.Client ? "이 PC 를 파일 서버로 쓰기" : "서버 켜기") { Checked = cfg.On || _picked };
                KitForm.Full(c, on);
                KitForm.Full(c, KitForm.Sub(Roles.Client ? "켜면 다음 단계에서 사용자 · 폴더 · 포트를 정합니다. 언제든 '한눈에' 에서 켜고 끌 수 있습니다." : "켜면 다음 단계에서 사용자 · 폴더 · 포트를 정합니다. 언제든 '서버' 페이지에서 켜고 끌 수 있습니다."));
                string am = Demo ? "off" : Sys.AutoMode;
                var auto = new TCombo(380, Sys.AutoModes.Select(m => (object)I18n.T(Sys.AutoModeLabel(m))).ToArray()) { SelectedIndex = Math.Max(0, Array.IndexOf(Sys.AutoModes, am)) };
                bool trayOn = Kit.GetBool("tray", true);
                var tr = new TCheck("서버가 켜져 있으면 창을 닫아도 알림 영역에서 계속 실행") { Checked = trayOn };
                var rc = w.Card(f, "실행");
                KitForm.Row(rc, "로그온할 때", auto);
                KitForm.Full(rc, KitForm.Sub("'조용히 실행' 은 작업 스케줄러로 UAC 창 없이 켭니다. 정할 때 한 번만 관리자 확인(UAC)을 받습니다."));
                KitForm.Full(rc, tr);
                void En() { auto.Enabled = tr.Enabled = on.Checked; }
                on.CheckedChanged += (s, e) => En(); En();
                return () =>
                {
                    if (Demo) return true;
                    _picked = false;
                    if (on.Checked != cfg.On)
                    {
                        cfg.On = on.Checked; cfg.Save(); Note(I18n.T("서버") + ": " + I18n.T(cfg.On ? "켜짐" : "꺼짐"));
                        var busy = cfg.On ? OldApps.Busy(cfg) : null;
                        if (cfg.On && busy.Count > 0 && OldApps.Running) MainForm.AskOld(w, string.Join(", ", busy.Select(b => b.name + " " + b.port)));
                        Servers.Apply();
                    }
                    var nm = Sys.AutoModes[auto.SelectedIndex];
                    if (on.Checked && nm != am)
                    {
                        if (!Sys.SetAutoMode(nm, out var err)) { Dialogs.Error(w, I18n.T(err)); return false; }
                        am = nm; Note(I18n.T("로그온할 때") + ": " + I18n.T(Sys.AutoModeLabel(nm)));
                    }
                    if (tr.Checked != trayOn) { Kit.Set("tray", tr.Checked); Note(I18n.T("알림 영역에서 계속 실행") + ": " + I18n.T(tr.Checked ? "켜짐" : "꺼짐")); }
                    MainForm.SyncTray();
                    return true;
                };
            }
        };

        // ③ 폴더 · 사용자
        static FirstRun.Step Folders() => new FirstRun.Step
        {
            When = () => Roles.Server && Hub.Config.On, Title = "공유 폴더 · 사용자", Desc = "다른 기기에서 접속할 사용자와 그 사용자에게 보일 폴더를 정합니다.",
            Build = (w, f) =>
            {
                var cfg = Hub.Config;
                var c = w.Card(f, cfg.Users.Count == 0 ? "첫 사용자 만들기" : "사용자 더 만들기 (선택)",
                    cfg.Users.Count == 0 ? "비워 두면 나중에 '사용자' 페이지에서 만들 수 있습니다." : I18n.T("지금 사용자") + ": " + string.Join(", ", cfg.Users.Select(u => u.Name)) + " — " + I18n.T("비워 두면 그대로 둡니다."));
                var name = new TInput(260); var pw1 = new TInput(260); var pw2 = new TInput(260);
                pw1.Box.UseSystemPasswordChar = pw2.Box.UseSystemPasswordChar = true;
                var dir = new TInput(380); dir.Box.ReadOnly = true;
                var pick = new TButton("폴더 고르기…", BtnKind.Normal, "");
                pick.Click += (s, e) =>
                {
                    using (var d = new FolderBrowserDialog { Description = I18n.T("이 사용자에게 보일 폴더") })
                        if (d.ShowDialog(w) == DialogResult.OK) dir.Box.Text = d.SelectedPath;
                };
                var write = new TCheck("이 폴더에 올리고 지우는 것도 허용 (읽기 · 쓰기)");
                KitForm.Row(c, "이름 (영문 · 숫자)", name);
                KitForm.Row(c, "비밀번호", pw1);
                KitForm.Row(c, "비밀번호 확인", pw2);
                KitForm.Row(c, "보이는 폴더", L.Row(dir, pick));
                KitForm.Full(c, write);
                var sc = w.Card(f, "서버 이름");
                var sn = new TInput(260); sn.Box.Text = cfg.ServerName;
                KitForm.Row(sc, "보이는 이름", sn);
                return () =>
                {
                    string n = name.Box.Text.Trim();
                    bool any = n.Length > 0 || pw1.Box.Text.Length > 0 || dir.Box.Text.Length > 0;
                    if (any)
                    {
                        if (!Program.ValidName(n)) { Dialogs.Error(w, "이름은 영문 · 숫자 · . _ - 로 1~32자입니다."); return false; }
                        if (cfg.Find(n) != null) { Dialogs.Error(w, I18n.F("이미 있는 사용자: {0}", n)); return false; }
                        if (pw1.Box.Text.Length < 4) { Dialogs.Error(w, "비밀번호는 4자 이상이어야 합니다."); return false; }
                        if (pw1.Box.Text != pw2.Box.Text) { Dialogs.Error(w, "비밀번호가 서로 다릅니다."); return false; }
                        if (!Directory.Exists(dir.Box.Text)) { Dialogs.Error(w, "보이는 폴더를 고르세요."); return false; }
                    }
                    if (Demo) return true;
                    if (any)
                    {
                        var u = new User { Name = n };
                        u.SetPassword(pw1.Box.Text);
                        u.Mounts.Add(new Mount { Name = Program.MountName(dir.Box.Text), Path = dir.Box.Text, Write = write.Checked });
                        cfg.Users.Add(u);
                        Note(I18n.F("사용자 {0} — {1} ({2})", n, dir.Box.Text, I18n.T(write.Checked ? "읽기 · 쓰기" : "읽기 전용")));
                    }
                    var nn = sn.Box.Text.Trim();
                    if (nn.Length > 0 && nn != cfg.ServerName) { cfg.ServerName = nn; Note(I18n.T("서버 이름") + ": " + nn); any = true; }
                    if (any) cfg.Save();
                    return true;
                };
            }
        };

        // ④ 서버 · 포트
        static FirstRun.Step Ports() => new FirstRun.Step
        {
            When = () => Roles.Server && Hub.Config.On, Title = "서버 · 포트", Desc = "켤 프로토콜과 포트, 접속을 받을 범위를 정합니다.",
            Build = (w, f) =>
            {
                var cfg = Hub.Config;
                var c = w.Card(f, "프로토콜", "켜 둔 것만 이 PC 에서 연결을 기다립니다");
                TNumber N(int v) => new TNumber(1, 65535, 96) { Value = v };
                var rows = new (string label, bool on, int port, string note)[]
                {
                    ("SFTP · SCP", cfg.Sftp, cfg.SftpPort, "암호화 · 대부분의 앱이 지원"),
                    ("FTP · FTPS", cfg.Ftp, cfg.FtpPort, "오래된 앱 · 카메라 · 프린터"),
                    ("WebDAV", cfg.Dav, cfg.DavPort, "Windows 탐색기 · 파일 앱"),
                    ("NOW 고속 연결", cfg.Now, cfg.NowPort, "가장 빠름 · 암호화"),
                    ("웹 (브라우저)", cfg.Web, cfg.WebPort, "앱 없이 브라우저로"),
                };
                var cks = new List<TCheck>(); var nums = new List<TNumber>();
                foreach (var r in rows)
                {
                    var ck = new TCheck(r.label) { Checked = r.on }; var nb = N(r.port);
                    cks.Add(ck); nums.Add(nb);
                    KitForm.Full(c, L.Row(ck, nb, L.Text(r.note, true, 360)));
                }
                var nc = w.Card(f, "네트워크");
                var lan = new TCheck("같은 네트워크(LAN · VPN)에서만 접속 허용") { Checked = cfg.LanOnly };
                var disc = new TCheck("같은 네트워크의 다른 기기가 이 서버를 찾을 수 있게") { Checked = cfg.Discovery };
                KitForm.Full(nc, lan); KitForm.Full(nc, disc);
                KitForm.Full(nc, KitForm.Sub("인터넷에서 접속하려면 다음 단계의 UPnP 또는 공유기의 포트 포워딩이 필요합니다."));
                return () =>
                {
                    var ports = nums.Select(x => (int)x.Value).ToArray();
                    if (ports.Distinct().Count() < ports.Length) { Dialogs.Error(w, "포트가 서로 겹칩니다."); return false; }
                    bool[] on = cks.Select(x => x.Checked).ToArray();
                    bool changed = on[0] != cfg.Sftp || on[1] != cfg.Ftp || on[2] != cfg.Dav || on[3] != cfg.Now || on[4] != cfg.Web
                        || ports[0] != cfg.SftpPort || ports[1] != cfg.FtpPort || ports[2] != cfg.DavPort || ports[3] != cfg.NowPort || ports[4] != cfg.WebPort;
                    bool net = lan.Checked != cfg.LanOnly || disc.Checked != cfg.Discovery;
                    if (!changed && !net) return true;
                    if (!lan.Checked && cfg.LanOnly && !Dialogs.Confirm(w, "모든 네트워크에서 접속을 받으면 인터넷의 누구나 이 PC 에 접속을 시도할 수 있습니다 (공유기에서 포트를 열었을 때). 계속할까요?", "허용", "취소", true)) return false;
                    if (Demo) return true;
                    cfg.Sftp = on[0]; cfg.Ftp = on[1]; cfg.Dav = on[2]; cfg.Now = on[3]; cfg.Web = on[4];
                    cfg.SftpPort = ports[0]; cfg.FtpPort = ports[1]; cfg.DavPort = ports[2]; cfg.NowPort = ports[3]; cfg.WebPort = ports[4];
                    cfg.LanOnly = lan.Checked; cfg.Discovery = disc.Checked;
                    cfg.Save(); Servers.Apply();
                    if (net && Kit.IsAdmin) Task.Run(() => Sys.EnsureFirewall());
                    if (changed) Note(I18n.T("서버") + ": " + string.Join(", ", rows.Where((r, i) => on[i]).Select((r, i) => I18n.T(r.label))));
                    if (net) Note(I18n.T(cfg.LanOnly ? "같은 네트워크에서만 접속 허용" : "모든 네트워크에서 접속 허용") + (cfg.Discovery ? "" : " · " + I18n.T("찾기 꺼짐")));
                    var busy = OldApps.Busy(cfg);
                    if (busy.Count > 0 && OldApps.Running) MainForm.AskOld(w, string.Join(", ", busy.Select(b => b.name + " " + b.port)));
                    var bad = Servers.All.Where(l => l.Error != null && !l.Running && (l != Servers.Now || cfg.Now)).Select(l => l.Name + ": " + I18n.T(l.Error)).ToList();
                    if (bad.Count > 0) Dialogs.Error(w, string.Join("\n", bad));
                    return true;
                };
            }
        };

        // ⑤ 인터넷 (UPnP)
        static FirstRun.Step Internet() => new FirstRun.Step
        {
            When = () => Roles.Server && Hub.Config.On, Title = "인터넷에서 접속 (UPnP)", Desc = "밖에서도 접속하려면 공유기 포트를 열어야 합니다. 기본은 꺼짐입니다.",
            Build = (w, f) =>
            {
                var cfg = Hub.Config;
                var c = w.Card(f, "UPnP 로 공유기 포트 열기");
                var warn = L.Text("⚠ " + I18n.T("켜면 이 PC 가 인터넷에 노출됩니다. 꼭 필요할 때만 켜세요."), false, 700);
                warn.ForeColor = T.Cur.Danger;
                KitForm.Full(c, warn);
                var on = new TCheck("UPnP 로 공유기 포트 열기") { Checked = cfg.Upnp };
                bool busy = false;
                on.CheckedChanged += (s, e) =>
                {
                    if (busy || !on.Checked || cfg.Upnp) return;
                    if (!Dialogs.Confirm(w, Program.UpnpWarning, "이해했고 켭니다", "취소", true, I18n.T("인터넷에 노출됩니다"))) { busy = true; on.Checked = false; busy = false; }
                };
                KitForm.Full(c, on);
                var what = (cfg.UpnpWhat ?? "").Split(',').Select(x => x.Trim()).ToList();
                var kinds = new List<(string k, TCheck ck)>();
                foreach (var k in Upnp.Kinds)
                {
                    string extra = k == "web" ? (cfg.WebTls ? " (HTTPS)" : " — " + I18n.T("암호화 없음 (HTTP)")) : k == "dav" ? (cfg.DavTls ? " (HTTPS)" : " — " + I18n.T("암호화 없음 (HTTP)")) : "";
                    var ck = new TCheck(I18n.T(Upnp.KindLabel(k)) + extra) { Checked = what.Contains(k) };
                    ck.Margin = new Padding(T.Dpi(26), 0, 0, 0);
                    kinds.Add((k, ck)); KitForm.Full(c, ck);
                }
                KitForm.Full(c, KitForm.Sub("FTP 는 열지 않습니다 (수동 포트가 많고 암호화되지 않음). 켜 둔 서버만 열고, 끄거나 SNCNow 를 끝내거나 제거하면 닫습니다. 공유기에는 1시간 임대로 등록하고 20분마다 다시 등록합니다."));
                var res = L.Text(Upnp.Status.Length > 0 ? Upnp.Status + (Upnp.External.Length > 0 ? " · " + I18n.T("바깥 주소") + " " + Upnp.External : "") : "", true, 700);
                var scan = new TButton("공유기 찾기 (확인만)", BtnKind.Normal, "");
                scan.Click += async (s, e) =>
                {
                    if (Demo) return;
                    scan.Enabled = false; res.Text = I18n.T("찾는 중…");
                    List<Upnp.Gateway> l = null;
                    try { await Task.Run(() => l = Upnp.Discover(3000)); } catch { l = new List<Upnp.Gateway>(); }
                    if (res.IsDisposed) return;
                    scan.Enabled = true;
                    res.Text = l.Count == 0 ? I18n.T("공유기를 찾지 못했습니다 — 공유기가 UPnP 를 지원하지 않거나 꺼져 있습니다")
                        : I18n.F("UPnP 공유기를 찾았습니다: {0}", string.Join(", ", l.Select(g => g.Name)));
                };
                KitForm.Full(c, L.Row(scan, res));
                return () =>
                {
                    var nw = string.Join(",", kinds.Where(x => x.ck.Checked).Select(x => x.k));
                    if (on.Checked && nw.Length == 0) { Dialogs.Error(w, "열 서버를 하나 이상 고르세요."); return false; }
                    if (on.Checked == cfg.Upnp && (nw == cfg.UpnpWhat || !on.Checked)) return true;
                    if (on.Checked && cfg.Users.Count == 0) { Dialogs.Error(w, "먼저 사용자를 만드세요 (이전 단계 또는 '사용자' 페이지)."); return false; }
                    if (Demo) return true;
                    cfg.Upnp = on.Checked;
                    if (nw.Length > 0) cfg.UpnpWhat = nw;
                    if (cfg.Upnp && cfg.LanOnly) { cfg.LanOnly = false; if (Kit.IsAdmin) Task.Run(() => Sys.EnsureFirewall()); }
                    cfg.Save();
                    if (cfg.Upnp) Upnp.SyncAsync(); else Task.Run(() => Upnp.RemoveAll());
                    Note("UPnP: " + (cfg.Upnp ? I18n.T("켜짐") + " — " + string.Join(", ", cfg.UpnpWhat.Split(',').Select(k => I18n.T(Upnp.KindLabel(k)))) : I18n.T("꺼짐")));
                    return true;
                };
            }
        };

        // ⑥ 파일 전송: 파일 화면 모양 · 처음 보일 내 PC 폴더
        static FirstRun.Step Files() => new FirstRun.Step
        {
            When = () => Roles.Client, Title = "파일 전송", Desc = "다른 서버와 파일을 주고받는 화면과 방식을 정합니다.",
            Build = (w, f) =>
            {
                bool win = Kit.Get("view", "commander") == "windows";
                var vw = new TCombo(340, new object[] { I18n.T("두 창 — 커맨더처럼 (내 PC | 서버)"), I18n.T("한 창 — Windows 탐색기처럼 (서버만)") }) { SelectedIndex = win ? 1 : 0 };
                string cur = Kit.Get("local.dir", Environment.GetFolderPath(Environment.SpecialFolder.UserProfile));
                var dir = new TInput(360); dir.Box.Text = cur; dir.Box.ReadOnly = true;
                var pick = new TButton("폴더 고르기…", BtnKind.Normal, "");
                pick.Click += (s, e) =>
                {
                    using (var d = new FolderBrowserDialog { SelectedPath = dir.Box.Text })
                        if (d.ShowDialog(w) == DialogResult.OK) dir.Box.Text = d.SelectedPath;
                };
                var c = w.Card(f, "파일 화면");
                KitForm.Row(c, "모양", vw);
                KitForm.Row(c, "내 PC 쪽 시작 폴더", L.Row(dir, pick));
                KitForm.Full(c, KitForm.Sub("두 창은 왼쪽에 내 PC, 오른쪽에 서버를 보여 주고 끌어다 놓아 주고받습니다."));
                int par0 = (int)Kit.GetNum("parallel", 4), conf0 = Math.Max(0, Math.Min(4, (int)Kit.GetNum("conflict", 0)));
                bool hid0 = Kit.GetBool("hidden", false);
                var par = new TNumber(1, 16, 96) { Value = par0 };
                var opts = new[] { "매번 묻기", "덮어쓰기", "이어서 받기 · 올리기", "건너뛰기", "더 새 것만" };
                var conf = new TCombo(240, opts.Select(o => (object)I18n.T(o)).ToArray()) { SelectedIndex = conf0 };
                var hid = new TCheck("내 PC 의 숨김 · 시스템 파일 보기") { Checked = hid0 };
                var tc = w.Card(f, "전송");
                KitForm.Row(tc, "동시 전송 수", L.Row(par, L.Text("빠른 연결 · 찾은 서버에 씀 (사이트는 사이트마다)", true)));
                KitForm.Row(tc, "같은 이름이 있을 때", conf);
                KitForm.Full(tc, hid);
                return () =>
                {
                    if (Demo) return true;
                    if ((vw.SelectedIndex == 1) != win) { Kit.Set("view", vw.SelectedIndex == 1 ? "windows" : "commander"); Note(I18n.T("파일 화면") + ": " + vw.SelectedItem); }
                    if (dir.Box.Text != cur && Directory.Exists(dir.Box.Text)) { Kit.Set("local.dir", dir.Box.Text); Note(I18n.T("내 PC 쪽 시작 폴더") + ": " + dir.Box.Text); }
                    if ((int)par.Value != par0) { Kit.Set("parallel", (int)par.Value); Note(I18n.T("동시 전송 수") + ": " + (int)par.Value); }
                    if (conf.SelectedIndex != conf0) { Kit.Set("conflict", conf.SelectedIndex); Note(I18n.T("같은 이름이 있을 때") + ": " + I18n.T(opts[conf.SelectedIndex])); }
                    if (hid.Checked != hid0) { Kit.Set("hidden", hid.Checked); Note(I18n.T("내 PC 의 숨김 · 시스템 파일 보기") + ": " + I18n.T(hid.Checked ? "켜짐" : "꺼짐")); }
                    return true;
                };
            }
        };


        // ④ 네트워크: 같은 네트워크의 SNCNow · ServerNow 찾기 → 사이트로 저장, 이 PC 의 ServerNow 와 NowLink
        static FirstRun.Step Network() => new FirstRun.Step
        {
            When = () => Roles.Client, Title = "다른 서버 찾기", Desc = "같은 네트워크에서 켜져 있는 SNCNow · ServerNow 를 찾아 사이트로 저장합니다 (선택).",
            Build = (w, f) =>
            {
                var c = w.Card(f, "네트워크에서 찾기", "UDP 7981 로 SNCNow · ServerNow (PC · Android) 를 찾습니다");
                var res = new FlowLayoutPanel { FlowDirection = FlowDirection.TopDown, AutoSize = true, WrapContents = false, BackColor = System.Drawing.Color.Transparent, Margin = Padding.Empty };
                var find = new TButton("찾기", BtnKind.Primary, "");
                find.Click += async (s, e) =>
                {
                    if (Demo) return;
                    find.Enabled = false; res.Controls.Clear(); res.Controls.Add(L.Text(I18n.T("찾는 중…"), true));
                    List<Discover.Found> l = null;
                    try { await Task.Run(() => l = Discover.Run(1500)); } catch { l = new List<Discover.Found>(); }
                    if (res.IsDisposed) return;
                    find.Enabled = true; res.Controls.Clear();
                    if (l.Count == 0) res.Controls.Add(L.Text(I18n.T("찾은 서버가 없습니다. 같은 공유기에 있는지, 서버의 '네트워크에서 찾기' 가 켜져 있는지 확인하세요."), true, 640));
                    foreach (var x in l)
                    {
                        var xx = x;
                        var sv = new TButton("사이트로 저장…", BtnKind.Normal, "");
                        sv.Click += (o, a) =>
                        {
                            var st = new Site { Name = xx.Name, Host = xx.Address, Parallel = (int)Kit.GetNum("parallel", 4) };
                            if (xx.Now > 0) { st.Proto = "now"; st.Port = xx.Now == 7980 ? 0 : xx.Now; }
                            else if (xx.Sftp > 0) { st.Proto = "sftp"; st.Port = xx.Sftp == 22 ? 0 : xx.Sftp; }
                            else if (xx.Dav > 0) { st.Proto = xx.DavTls ? "davs" : "dav"; st.Port = xx.Dav; }
                            else if (xx.Ftp > 0) { st.Proto = xx.FtpTls ? "ftpes" : "ftp"; st.Port = xx.Ftp == 21 ? 0 : xx.Ftp; }
                            if (EditSite != null && EditSite(w, st)) { Note(I18n.F("사이트 '{0}' 을(를) 저장했습니다.", st.Name)); sv.Enabled = false; }
                        };
                        res.Controls.Add(L.Row(L.Text(x.Name + "  ·  " + x.Address + "  ·  " + x.App + " " + x.Version, false, 440), sv));
                    }
                };
                KitForm.Full(c, find);
                KitForm.Full(c, res);
                return null;
            }
        };

        // ⑥ 실험실 (켜고 끄는 것은 설정 › 실험실과 같음: 시스템을 건드리는 것은 원래 경고 창을 거침)
        static FirstRun.Step LabsStep() => new FirstRun.Step
        {
            Title = "실험실", Desc = "아직 다듬는 중인 기능입니다. 모두 기본 꺼짐이고, 여기서 켜면 바로 적용됩니다.",
            Build = (w, f) =>
            {
                var c = w.Card(f, "실험실");
                var warn = L.Text("⚠ " + I18n.T("실험 기능은 불안정하거나 예고 없이 바뀌거나 빠질 수 있습니다. 문제가 생기면 끄세요."), false, 700);
                warn.ForeColor = T.Cur.Danger;
                KitForm.Full(c, warn);
                foreach (var it in Labs.Shown)
                {
                    var item = it;
                    var ck = new TCheck("🧪 " + (item.Sys ? "⚠ " : "") + I18n.T(item.Name)) { Checked = !Demo && Labs.On(item.Key) };
                    bool busy = false;
                    void Back(bool v) { busy = true; ck.Checked = v; busy = false; }
                    ck.CheckedChanged += async (s, e) =>
                    {
                        if (busy || Demo) return;
                        bool want = ck.Checked;
                        if (want && item.Warn != null && !Dialogs.Confirm(w, item.Warn, "이해했고 켭니다", "취소", true, I18n.T("시스템 설정을 바꿉니다"))) { Back(false); return; }
                        if (want && item.Confirm != null && !Dialogs.Confirm(w, item.Confirm, "켜기", "취소", true)) { Back(false); return; }
                        string err = null;
                        ck.Enabled = false;
                        try { await Task.Run(() => err = Labs.TurnFromUi(item, want)); } finally { if (!ck.IsDisposed) ck.Enabled = true; }
                        if (err != null) { if (!ck.IsDisposed) Back(Labs.On(item.Key)); Dialogs.Error(w, I18n.T(err)); return; }
                        Note("🧪 " + I18n.T(item.Name) + ": " + I18n.T(want ? "켜짐" : "꺼짐"));
                    };
                    KitForm.Full(c, ck);
                    var d = KitForm.Sub(item.Desc); d.Margin = new Padding(T.Dpi(26), 0, 0, T.Dpi(6));
                    KitForm.Full(c, d);
                }
                KitForm.Full(c, KitForm.Sub("설정 › 실험실 › '모두 되돌리기' 로 언제든 원래대로 돌릴 수 있습니다."));
                return null;
            }
        };

        static void EndExtra(FirstRun w, FlowLayoutPanel f)
        {
            var c = w.Card(f, "다음에 할 일");
            var cfg = Hub.Config; bool srv = Roles.Server && cfg.On;
            if (Roles.Server && !cfg.On && !Roles.Client) KitForm.Full(c, L.Text("• " + I18n.T("준비가 되면 '서버' 페이지에서 '서버 켜기' 를 누르세요."), false, 700));
            if (srv) KitForm.Full(c, L.Text(cfg.Users.Count == 0 ? "• " + I18n.T("'사용자' 페이지에서 사용자를 만들고 공유할 폴더를 고르세요.")
                : "• " + I18n.T(!Roles.Client ? "다른 기기에서 '서버' 페이지의 주소로 접속하세요 (같은 네트워크의 SNCNow 는 자동으로 찾음)." : "다른 기기에서 '한눈에' 의 주소로 접속하세요 (같은 네트워크의 SNCNow 는 자동으로 찾음)."), false, 700));
            if (Roles.Client) KitForm.Full(c, L.Text("• " + I18n.T(Roles.Server ? "다른 서버에 접속하려면 '한눈에' 의 '새 연결' 을 누르거나 '사이트' 에 저장해 두세요." : "'파일' 페이지 위쪽에 주소를 넣어 접속하거나, 자주 쓰는 곳은 '사이트' 에 저장해 두세요."), false, 700));
            if (srv) KitForm.Full(c, L.Text("• " + I18n.T("Windows 파일 공유(SMB) 는 'Windows 공유' 페이지에서 따로 관리합니다."), false, 700));
        }
    }
}
