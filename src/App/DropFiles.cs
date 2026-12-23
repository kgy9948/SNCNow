// 관리자 권한으로 돌 때도 탐색기에서 끌어다 놓기: Windows 는 보통 권한의 탐색기 → 관리자 창의 OLE 끌기를 막으므로
// 그때만 옛 방식(WM_DROPFILES)으로 받음. 보통 권한이면 아무것도 안 함.
using System;
using System.Runtime.InteropServices;
using System.Text;
using System.Windows.Forms;
using NowKit;

namespace SNCNow
{
    sealed class DropFiles : NativeWindow
    {
        [DllImport("shell32.dll")] static extern void DragAcceptFiles(IntPtr h, bool on);
        [DllImport("shell32.dll", CharSet = CharSet.Unicode)] static extern uint DragQueryFile(IntPtr d, uint i, StringBuilder b, int n);
        [DllImport("shell32.dll")] static extern void DragFinish(IntPtr d);
        [DllImport("user32.dll")] static extern bool ChangeWindowMessageFilterEx(IntPtr h, uint msg, uint action, IntPtr info);
        const int WM_DROPFILES = 0x233;
        readonly Action<string[]> _got;
        DropFiles(Action<string[]> got) => _got = got;

        /// <summary>지금 권한에서 필요하면 붙임</summary>
        public static void Attach(Control c, Action<string[]> got)
        {
            if (!Kit.IsAdmin) return;
            c.AllowDrop = false;   // OLE 대상이 등록돼 있으면 WM_DROPFILES 가 오지 않음. 같은 창 안의 끌기도 파일이면 이쪽으로 들어옴
            var w = new DropFiles(got);
            void On()
            {
                w.AssignHandle(c.Handle);
                foreach (uint m in new uint[] { WM_DROPFILES, 0x4A, 0x49 }) ChangeWindowMessageFilterEx(c.Handle, m, 1, IntPtr.Zero);
                DragAcceptFiles(c.Handle, true);
            }
            if (c.IsHandleCreated) On(); c.HandleCreated += (s, e) => On(); c.HandleDestroyed += (s, e) => w.ReleaseHandle();
        }
        protected override void WndProc(ref Message m)
        {
            if (m.Msg != WM_DROPFILES) { base.WndProc(ref m); return; }
            uint n = DragQueryFile(m.WParam, 0xFFFFFFFF, null, 0); var r = new string[n];
            for (uint i = 0; i < n; i++) { var b = new StringBuilder((int)DragQueryFile(m.WParam, i, null, 0) + 1); DragQueryFile(m.WParam, i, b, b.Capacity); r[i] = b.ToString(); }
            DragFinish(m.WParam);
            try { _got(r); } catch (Exception ex) { Kit.Log("끌어다 놓기: " + ex.Message); }
        }
    }
}
