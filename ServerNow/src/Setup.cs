// ServerNow 처음 설정 단계: 모양 → 시작 → 폴더 · 사용자 → 서버 · 포트 → 인터넷 (UPnP) → 실험실 → 끝
// 처음 값은 지금 설정 그대로, [다음] 을 눌러야 그 단계가 적용됨 (건너뛰면 그대로).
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

namespace ServerNow
{
    public static class Setup
    {
        /// <summary>화면 예시 (값을 읽기만 · 시스템 조회 없이)</summary>
        public static bool Demo;

        public static List<FirstRun.Step> Steps() => new List<FirstRun.Step>
        {
            FirstRun.LookStep(), Start(), Folders(), Ports(), Internet(), LabsStep(), FirstRun.EndStep(EndExtra),
        };

        public static void Open(IWin32Window owner) => FirstRun.Run(owner, Steps);

        static void Note(string s) => FirstRun.Changes.Add(I18n.T(s));

        // ② 시작
        static FirstRun.Step Start() => new FirstRun.Step
        {
            Title = "시작", Desc = "Windows 에 로그인할 때 서버를 자동으로 켤지 정합니다.",
            Build = (w, f) =>
            {
                string am = Demo ? "off" : Sys.AutoMode;
                var auto = new TCombo(380, Sys.AutoModes.Select(m => (object)I18n.T(Sys.AutoModeLabel(m))).ToArray()) { SelectedIndex = Math.Max(0, Array.IndexOf(Sys.AutoModes, am)) };
                bool trayOn = Kit.GetBool("tray", true);
                var tr = new TCheck("창을 닫아도 알림 영역에서 서버 계속 실행") { Checked = trayOn };
                var c = w.Card(f, "실행");
                KitForm.Row(c, "로그온할 때", auto);
                KitForm.Full(c, KitForm.Sub("'조용히 실행' 은 작업 스케줄러로 관리자 권한을 받아 UAC 창 없이 켭니다. ServerNow 는 이미 관리자 권한으로 실행 중이라 따로 묻지 않습니다."));
                KitForm.Full(c, tr);
                return () =>
                {
                    if (Demo) return true;
                    var nm = Sys.AutoModes[auto.SelectedIndex];
                    if (nm != am)
                    {
                        if (!Sys.SetAutoMode(nm, out var err)) { Dialogs.Error(w, err); return false; }
                        Note(I18n.T("로그온할 때") + ": " + I18n.T(Sys.AutoModeLabel(nm)));
                    }
                    if (tr.Checked != trayOn) { Kit.Set("tray", tr.Checked); MainForm.SyncTray(); Note(I18n.T("알림 영역에서 계속 실행") + ": " + I18n.T(tr.Checked ? "켜짐" : "꺼짐")); }
                    return true;
                };
            }
        };

        // ③ 폴더 · 사용자
        static FirstRun.Step Folders() => new FirstRun.Step
        {
            Title = "공유 폴더 · 사용자", Desc = "다른 기기에서 접속할 사용자와 그 사용자에게 보일 폴더를 정합니다.",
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
                KitForm.Row(sc, "ClientNow 에 보이는 이름", sn);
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
            Title = "서버 · 포트", Desc = "켤 프로토콜과 포트, 접속을 받을 범위를 정합니다.",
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
                    ("ClientNow", cfg.Now, cfg.NowPort, "가장 빠름 · 암호화"),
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
                var disc = new TCheck("같은 네트워크의 ClientNow 가 이 서버를 찾을 수 있게") { Checked = cfg.Discovery };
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
                    if (net) Task.Run(() => Sys.EnsureFirewall());
                    if (changed) Note(I18n.T("서버") + ": " + string.Join(", ", rows.Where((r, i) => on[i]).Select((r, i) => I18n.T(r.label))));
                    if (net) Note(I18n.T(cfg.LanOnly ? "같은 네트워크에서만 접속 허용" : "모든 네트워크에서 접속 허용") + (cfg.Discovery ? "" : " · " + I18n.T("찾기 꺼짐")));
                    var bad = Servers.All.Where(l => l.Error != null && !l.Running).Select(l => l.Name + ": " + I18n.T(l.Error)).ToList();
                    if (bad.Count > 0) Dialogs.Error(w, string.Join("\n", bad));
                    return true;
                };
            }
        };

        // ⑤ 인터넷 (UPnP)
        static FirstRun.Step Internet() => new FirstRun.Step
        {
            Title = "인터넷에서 접속 (UPnP)", Desc = "밖에서도 접속하려면 공유기 포트를 열어야 합니다. 기본은 꺼짐입니다.",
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
                KitForm.Full(c, KitForm.Sub("FTP 는 열지 않습니다 (수동 포트가 많고 암호화되지 않음). 켜 둔 서버만 열고, 끄거나 ServerNow 를 끝내거나 제거하면 닫습니다. 공유기에는 1시간 임대로 등록하고 20분마다 다시 등록합니다."));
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
                    if (cfg.Upnp && cfg.LanOnly) { cfg.LanOnly = false; Task.Run(() => Sys.EnsureFirewall()); }
                    cfg.Save();
                    if (cfg.Upnp) Upnp.SyncAsync(); else Task.Run(() => Upnp.RemoveAll());
                    Note("UPnP: " + (cfg.Upnp ? I18n.T("켜짐") + " — " + string.Join(", ", cfg.UpnpWhat.Split(',').Select(k => I18n.T(Upnp.KindLabel(k)))) : I18n.T("꺼짐")));
                    return true;
                };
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
                foreach (var it in Labs.All)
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
                        try { await Task.Run(() => err = Labs.Turn(item, want)); } finally { if (!ck.IsDisposed) ck.Enabled = true; }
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
            var cfg = Hub.Config;
            KitForm.Full(c, L.Text(cfg.Users.Count == 0 ? "• " + I18n.T("'사용자' 페이지에서 사용자를 만들고 공유할 폴더를 고르세요.")
                : "• " + I18n.T("다른 기기에서 '한눈에' 의 주소로 접속하세요 (같은 네트워크면 ClientNow 가 자동으로 찾음)."), false, 700));
            KitForm.Full(c, L.Text("• " + I18n.T("Windows 파일 공유(SMB) 는 'Windows 공유' 페이지에서 따로 관리합니다."), false, 700));
        }
    }
}
