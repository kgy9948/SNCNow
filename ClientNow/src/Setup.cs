// ClientNow 처음 설정 단계: 모양 → 시작 → 전송 → 네트워크 (서버 찾기 · NowLink) → 실험실 → 끝
// 처음 값은 지금 설정 그대로, [다음] 을 눌러야 그 단계가 적용됨 (건너뛰면 그대로).
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Threading.Tasks;
using System.Windows.Forms;
using NowKit;
using NowKit.UI;
using NowNet;

namespace ClientNow
{
    public static class Setup
    {
        public static bool Demo;
        /// <summary>찾은 서버를 사이트로 저장할 때 여는 편집 창 (메인 창이 줌)</summary>
        public static Func<IWin32Window, Site, bool> EditSite;

        public static List<FirstRun.Step> Steps() => new List<FirstRun.Step>
        {
            FirstRun.LookStep(), Start(), Transfer(), Network(), LabsStep(), FirstRun.EndStep(),
        };

        static void Note(string s) => FirstRun.Changes.Add(I18n.T(s));

        // ② 시작: 파일 화면 모양 · 처음 보일 내 PC 폴더
        static FirstRun.Step Start() => new FirstRun.Step
        {
            Title = "시작", Desc = "ClientNow 를 열었을 때 보일 화면을 정합니다.",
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
                return () =>
                {
                    if (Demo) return true;
                    if ((vw.SelectedIndex == 1) != win) { Kit.Set("view", vw.SelectedIndex == 1 ? "windows" : "commander"); Note(I18n.T("파일 화면") + ": " + vw.SelectedItem); }
                    if (dir.Box.Text != cur && Directory.Exists(dir.Box.Text)) { Kit.Set("local.dir", dir.Box.Text); Note(I18n.T("내 PC 쪽 시작 폴더") + ": " + dir.Box.Text); }
                    return true;
                };
            }
        };

        // ③ 전송
        static FirstRun.Step Transfer() => new FirstRun.Step
        {
            Title = "전송", Desc = "파일을 주고받는 방식을 정합니다.",
            Build = (w, f) =>
            {
                int par0 = (int)Kit.GetNum("parallel", 4), conf0 = Math.Max(0, Math.Min(4, (int)Kit.GetNum("conflict", 0)));
                bool hid0 = Kit.GetBool("hidden", false);
                var par = new TNumber(1, 16, 96) { Value = par0 };
                var opts = new[] { "매번 묻기", "덮어쓰기", "이어서 받기 · 올리기", "건너뛰기", "더 새 것만" };
                var conf = new TCombo(240, opts.Select(o => (object)I18n.T(o)).ToArray()) { SelectedIndex = conf0 };
                var hid = new TCheck("내 PC 의 숨김 · 시스템 파일 보기") { Checked = hid0 };
                var c = w.Card(f, "전송");
                KitForm.Row(c, "동시 전송 수", L.Row(par, L.Text("빠른 연결 · 찾은 서버에 씀 (사이트는 사이트마다)", true)));
                KitForm.Row(c, "같은 이름이 있을 때", conf);
                KitForm.Full(c, hid);
                return () =>
                {
                    if (Demo) return true;
                    if ((int)par.Value != par0) { Kit.Set("parallel", (int)par.Value); Note(I18n.T("동시 전송 수") + ": " + (int)par.Value); }
                    if (conf.SelectedIndex != conf0) { Kit.Set("conflict", conf.SelectedIndex); Note(I18n.T("같은 이름이 있을 때") + ": " + I18n.T(opts[conf.SelectedIndex])); }
                    if (hid.Checked != hid0) { Kit.Set("hidden", hid.Checked); Note(I18n.T("내 PC 의 숨김 · 시스템 파일 보기") + ": " + I18n.T(hid.Checked ? "켜짐" : "꺼짐")); }
                    return true;
                };
            }
        };

        // ④ 네트워크: 같은 네트워크의 ServerNow 찾기 → 사이트로 저장, 이 PC 의 ServerNow 와 NowLink
        static FirstRun.Step Network() => new FirstRun.Step
        {
            Title = "네트워크", Desc = "같은 네트워크에서 켜져 있는 ServerNow 를 찾아 사이트로 저장합니다 (선택).",
            Build = (w, f) =>
            {
                var c = w.Card(f, "네트워크에서 찾기", "UDP 7981 로 ServerNow (PC · Android) 를 찾습니다");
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
                    if (l.Count == 0) res.Controls.Add(L.Text(I18n.T("찾은 서버가 없습니다. 같은 공유기에 있는지, ServerNow 의 '네트워크에서 찾기' 가 켜져 있는지 확인하세요."), true, 640));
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
                        res.Controls.Add(L.Row(L.Text(x.Name + "  ·  " + x.Address + "  ·  ServerNow " + x.Version, false, 440), sv));
                    }
                };
                KitForm.Full(c, find);
                KitForm.Full(c, res);
                var lk = w.Card(f, "이 PC 의 ServerNow (NowLink)");
                string srv = Demo ? null : NowPair.FindExe("ServerNow");
                KitForm.Full(lk, L.Text(Sites.HasLocalLink ? I18n.T("연결됨 — 사이트에 NowLink 가 있습니다.")
                    : srv != null ? I18n.T("이 PC 에 ServerNow 가 있습니다. ServerNow › 설정 › 'ClientNow 연결 (NowLink)' 에서 비밀번호 없이 연결할 수 있습니다.")
                    : I18n.T("이 PC 에 ServerNow 가 없습니다. 다른 PC 의 서버는 위에서 찾거나 '사이트' 에서 주소로 추가하세요."), true, 680));
                return null;
            }
        };

        // ⑤ 실험실 (켜고 끄는 것은 설정 › 실험실과 같음)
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
    }
}
