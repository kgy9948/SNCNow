// ServerNow · ClientNow 공용 '처음 설정' 마법사 틀 (단계 · 건너뛰기 · 이전 · 다음 · 시작하기)
//   단계마다 Build 가 화면을 만들고 '적용' 동작을 돌려준다. [다음] 을 눌러야 그 단계의 선택이 적용되고, [건너뛰기] 는 적용하지 않고 넘어감
//   → 아무것도 고르지 않으면 앱 동작이 바뀌지 않음. 창을 처음 띄우는 순간 '본 것' 으로 저장 (중간에 닫아도 다시 뜨지 않음).
//   키보드: Enter 다음 · Esc 닫기 · Alt+← 이전 · Alt+→ / Ctrl+Enter 건너뛰기
using System;
using System.Collections.Generic;
using System.Drawing;
using System.IO;
using System.Linq;
using System.Windows.Forms;
using NowKit.UI;

namespace NowKit
{
    public sealed class FirstRun : ThemedForm
    {
        public const string DoneKey = "firstrun.done";
        public static bool Done => Kit.GetBool(DoneKey, false);

        public sealed class Step
        {
            public string Title, Desc;
            /// <summary>화면을 만들고 [다음] 때 부를 적용 동작을 돌려줌 (없으면 null). 적용이 false 면 그 단계에 머무름</summary>
            public Func<FirstRun, FlowLayoutPanel, Func<bool>> Build;
            /// <summary>false 면 이 단계를 건너뜀 (예: 서버를 안 쓰면 포트 단계는 묻지 않음)</summary>
            public Func<bool> When;
        }

        /// <summary>바꾼 것 (마지막 요약에 보임) · 건너뛴 단계</summary>
        public static readonly List<string> Changes = new List<string>();
        static readonly List<string> Skipped = new List<string>();
        public static bool LookChanged;

        readonly List<Step> _steps;
        int _i;
        Func<bool> _apply;
        int _restartAt = -1;
        readonly FlowLayoutPanel _body;
        readonly Label _no, _title, _desc;
        readonly TProgress _bar;
        readonly TButton _skip, _back, _next;
        /// <summary>개발용 화면 찍기 (활성화하지 않음)</summary>
        public static bool NoActivate;
        protected override bool ShowWithoutActivation => NoActivate;

        /// <summary>마법사 열기 (모양을 바꾸면 새 테마 · 언어로 다음 단계부터 다시 그림). 끝나면 모양이 바뀌었을 때 메인 창을 다시 만듦</summary>
        public static void Run(IWin32Window owner, Func<List<Step>> steps, int start = 0)
        {
            Kit.Set(DoneKey, true);
            Changes.Clear(); Skipped.Clear(); LookChanged = false;
            int at = start;
            while (true)
            {
                using (var w = new FirstRun(steps(), at))
                {
                    if (owner == null) { w.StartPosition = FormStartPosition.CenterScreen; w.ShowInTaskbar = true; w.ShowDialog(); }
                    else w.ShowDialog(owner);
                    if (w._restartAt < 0) break;
                    at = w._restartAt;
                }
            }
            if (LookChanged) Kit.RequestRebuild();
        }

        public FirstRun(List<Step> steps, int at)
        {
            _steps = steps; _i = Math.Max(0, Math.Min(steps.Count - 1, at)); while (_i < steps.Count - 1 && !Active(_i)) _i++;
            T.DpiScale = T.FormScale(this);
            var t = T.Cur;
            Text = Kit.Meta.Name + " — " + I18n.T("처음 설정");
            ShowMinMax = false; MinimizeBox = MaximizeBox = false;
            FormBorderStyle = FormBorderStyle.FixedSingle;
            StartPosition = FormStartPosition.CenterParent;
            ShowInTaskbar = false;
            KeyPreview = true;
            try { Icon = Icon.ExtractAssociatedIcon(Kit.ExePath); } catch { }
            var wa = Screen.FromPoint(Cursor.Position).WorkingArea;
            ClientSize = new Size(Math.Min(T.Dpi(780), wa.Width - 40), Math.Min(T.Dpi(640), wa.Height - 40));

            var head = new Panel { Dock = DockStyle.Top, Height = T.Fh(112), BackColor = t.Window };
            _no = new Label { AutoSize = true, Font = t.Small, ForeColor = t.SubText, BackColor = Color.Transparent, Location = new Point(T.Dpi(28), T.Dpi(12)) };
            _title = new Label { AutoSize = true, Font = t.Header, ForeColor = t.Text, BackColor = Color.Transparent, Location = new Point(T.Dpi(28), T.Fh(30)) };
            _desc = new Label { AutoSize = true, ForeColor = t.SubText, BackColor = Color.Transparent, Location = new Point(T.Dpi(28), T.Fh(68)) };
            _bar = new TProgress(100) { Location = new Point(T.Dpi(28), T.Fh(96)) };
            head.Controls.AddRange(new Control[] { _no, _title, _desc, _bar });
            head.Resize += (o, e) => { _bar.Width = head.Width - T.Dpi(56); _desc.MaximumSize = new Size(head.Width - T.Dpi(56), T.Fh(26)); };

            var foot = new Panel { Dock = DockStyle.Bottom, Height = T.Dpi(62), BackColor = Kit.Mix(t.Window, t.Surface, 0.5) };
            _skip = new TButton("건너뛰기", BtnKind.Ghost, "");
            _back = new TButton("이전", BtnKind.Normal, "");
            _next = new TButton("다음", BtnKind.Primary, "");
            foot.Controls.AddRange(new Control[] { _skip, _back, _next });
            foot.Resize += (o, e) => LayoutFoot(foot);
            _skip.Click += (o, e) => Skip();
            _back.Click += (o, e) => Go(_i - 1);
            _next.Click += (o, e) => Next();

            _body = new FlowLayoutPanel
            {
                Dock = DockStyle.Fill, FlowDirection = FlowDirection.TopDown, WrapContents = false, AutoScroll = true,
                Padding = new Padding(T.Dpi(28), T.Dpi(8), T.Dpi(20), T.Dpi(10)), BackColor = t.Window
            };
            SNCNow.DarkScroll.Apply(_body);
            Controls.Add(_body); Controls.Add(foot); Controls.Add(head);
            Shown += (o, e) => { Build(); LayoutFoot(foot); };
            KeyDown += (o, e) =>
            {
                bool inText = ActiveControl is TextBoxBase tb && tb.Multiline || ActiveControl is TInput ti && ti.Box.Multiline;
                if (e.KeyCode == Keys.Escape) { e.Handled = true; Close(); }
                else if (e.KeyCode == Keys.Enter && e.Control || e.Alt && e.KeyCode == Keys.Right) { e.Handled = e.SuppressKeyPress = true; if (_skip.Visible) Skip(); }
                else if (e.KeyCode == Keys.Enter && !inText) { e.Handled = e.SuppressKeyPress = true; Next(); }
                else if (e.Alt && e.KeyCode == Keys.Left) { e.Handled = true; Go(_i - 1); }
            };
        }

        /// <summary>본문 폭 (카드 · 글 너비)</summary>
        public int BodyW => _body.ClientSize.Width - _body.Padding.Horizontal - T.Dpi(6);

        void LayoutFoot(Panel foot)
        {
            int pad = T.Dpi(28), y = (foot.Height - _next.Height) / 2;
            _next.Location = new Point(foot.Width - pad - _next.Width, y);
            _back.Location = new Point(_next.Left - T.Dpi(8) - _back.Width, y);
            _skip.Location = new Point(pad, y);
        }

        void Go(int i)
        {
            int d = i < _i ? -1 : 1;
            while (i > 0 && i < _steps.Count - 1 && !Active(i)) i += d;
            if (i < 0 || i >= _steps.Count || !Active(i)) return;
            _i = i; Build();
        }
        bool Active(int i) => _steps[i].When?.Invoke() ?? true;
        void Skip()
        {
            if (_i >= _steps.Count - 1) { Close(); return; }
            if (!Skipped.Contains(_steps[_i].Title)) Skipped.Add(_steps[_i].Title);
            Go(_i + 1);
        }
        void Next()
        {
            try { if (_apply != null && !_apply()) return; }
            catch (Exception ex) { Kit.Log("처음 설정 적용 실패: " + ex); Dialogs.Error(this, ex.Message); return; }
            Skipped.Remove(_steps[_i].Title);
            if (_i >= _steps.Count - 1) { Close(); return; }
            if (_restartPending) { _restartAt = _i + 1; Close(); return; }
            Go(_i + 1);
        }
        bool _restartPending;
        /// <summary>테마 · 언어를 바꿨을 때 (적용 동작 안에서 부름): 다음 단계를 새 모양으로 다시 그림</summary>
        public void RestartLook()
        {
            LookChanged = true; _restartPending = true;
            I18n.Init(Kit.Get("lang", "auto")); Kit.ApplyTheme();
        }

        void Build()
        {
            NoFlicker.Freeze(_body, () =>
            {
                _body.SuspendLayout();
                foreach (Control c in _body.Controls.Cast<Control>().ToArray()) c.Dispose();
                _body.Controls.Clear();
                var s = _steps[_i];
                _no.Text = I18n.F("{0} / {1} 단계", Enumerable.Range(0, _i + 1).Count(Active), Enumerable.Range(0, _steps.Count).Count(Active));
                _title.Text = I18n.T(s.Title);
                _desc.Text = I18n.T(s.Desc ?? "");
                _bar.Value = Enumerable.Range(0, _i + 1).Count(Active) / (double)Enumerable.Range(0, _steps.Count).Count(Active);
                _back.Visible = Enumerable.Range(0, _i).Any(Active);
                bool last = _i == _steps.Count - 1;
                _next.Text = I18n.T(last ? "시작하기" : "다음");
                _skip.Visible = !last;
                _apply = s.Build?.Invoke(this, _body);
                foreach (Control c in _body.Controls)
                {
                    if (c is TCard card) card.SetWidth(BodyW);
                    else if (c is Label l && l.AutoSize) l.MaximumSize = new Size(BodyW, 0);
                }
                _body.ResumeLayout(true);
            });
            if (_next.Parent is Panel p) LayoutFoot(p);
            _next.Focus();
        }

        /// <summary>(개발 · 검수용) 화면 밖에 띄워 단계마다 PNG 로 저장 (적용은 하지 않음):  앱.exe --shot-firstrun 폴더 [--en]</summary>
        public static void Shot(string dir, bool en, Func<List<Step>> steps)
        {
            Directory.CreateDirectory(dir);
            Application.EnableVisualStyles();
            Application.SetCompatibleTextRenderingDefault(false);
            I18n.Init(en ? "en" : "ko");
            DevShot.On = true; NoActivate = true;
            foreach (var th in new[] { "light", "dark" })
            {
                // 테마는 설정 파일을 건드리지 않고 화면에만
                var b = (th == "light" ? Theme.All[0] : Theme.All[1]).Clone(); T.Cur = b;
                var list = steps();
                using (var w = new FirstRun(list, 0) { StartPosition = FormStartPosition.Manual, Location = new Point(-30000, -30000), ShowInTaskbar = false })
                {
                    w.Show(); Pump(400);
                    for (int i = 0; i < list.Count; i++)
                    {
                        w.Go(i); Pump(300);
                        using (var bmp = new Bitmap(w.Width, w.Height))
                        {
                            w.DrawToBitmap(bmp, new Rectangle(Point.Empty, w.Size));
                            bmp.Save(Path.Combine(dir, Kit.Meta.Name + "-firstrun-" + (i + 1) + "-" + th + (en ? "-en" : "") + ".png"), System.Drawing.Imaging.ImageFormat.Png);
                        }
                    }
                    w.Close();
                }
            }
        }
        static void Pump(int ms) { var end = DateTime.Now.AddMilliseconds(ms); while (DateTime.Now < end) { Application.DoEvents(); System.Threading.Thread.Sleep(15); } }

        // ── 단계 화면 도우미 ──
        public TCard Card(FlowLayoutPanel f, string title, string sub = null)
        {
            var c = new TCard(title, sub);
            f.Controls.Add(c);
            return c;
        }
        public static Label Para(FlowLayoutPanel f, string s, bool sub = false)
        {
            var l = L.Text(I18n.T(s), sub, 900);
            l.Margin = new Padding(0, T.Dpi(2), 0, T.Dpi(10));
            f.Controls.Add(l);
            return l;
        }

        /// <summary>① 모양: 테마 · 언어 (공용)</summary>
        public static Step LookStep() => new Step
        {
            Title = "모양", Desc = "테마와 언어를 고릅니다.",
            Build = (w, f) =>
            {
                var choices = Kit.ThemeChoices;
                var th = new TCombo(300, choices.Select(Kit.ThemeLabel).Cast<object>().ToArray()) { SelectedIndex = Math.Max(0, Array.IndexOf(choices, Kit.Get("theme", "auto"))) };
                var langs = new[] { "auto", "ko", "en" };
                var lg = new TCombo(300, "자동 (Windows 언어)", "한국어", "English") { SelectedIndex = Math.Max(0, Array.IndexOf(langs, Kit.Get("lang", "auto"))) };
                var c = w.Card(f, "화면");
                KitForm.Row(c, "테마", th);
                KitForm.Row(c, "언어", lg);
                KitForm.Full(c, KitForm.Sub("기본은 '자동' — Windows 의 밝은 · 어두운 모드와 표시 언어를 따릅니다."));
                return () =>
                {
                    string nt = choices[th.SelectedIndex], nl = langs[lg.SelectedIndex];
                    if (nt != Kit.Get("theme", "auto") || nl != Kit.Get("lang", "auto"))
                    {
                        Kit.Set("theme", nt); Kit.Set("lang", nl);
                        Changes.Add(I18n.T("모양") + ": " + I18n.T(Kit.ThemeLabel(nt)) + " · " + (nl == "ko" ? "한국어" : nl == "en" ? "English" : I18n.T("자동 (Windows 언어)")));
                        w.RestartLook();
                    }
                    return true;
                };
            }
        };

        /// <summary>⑥ 끝: 바꾼 것 · 건너뛴 단계 요약</summary>
        public static Step EndStep(Action<FirstRun, FlowLayoutPanel> extra = null) => new Step
        {
            Title = "준비 끝", Desc = "설정에서 언제든 바꿀 수 있습니다.",
            Build = (w, f) =>
            {
                var c = w.Card(f, "바꾼 것");
                if (Changes.Count == 0) KitForm.Full(c, KitForm.Sub("바꾼 것이 없습니다 — 지금까지의 설정 그대로 씁니다."));
                foreach (var x in Changes) KitForm.Full(c, L.Text("• " + x, false, 900));
                if (Skipped.Count > 0) KitForm.Full(c, KitForm.Sub(I18n.T("건너뛴 단계") + ": " + string.Join(", ", Skipped.Select(I18n.T))));
                extra?.Invoke(w, f);
                Para(f, "이 마법사는 설정 › '처음 설정 다시' 로 언제든 다시 열 수 있습니다.", true);
                return null;
            }
        };
    }
}
