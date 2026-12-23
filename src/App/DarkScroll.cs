// 어두운 테마에서 카드 페이지의 스크롤 막대도 어둡게
using System;
using System.Runtime.InteropServices;
using System.Windows.Forms;
using NowKit.UI;

namespace SNCNow
{
    static class DarkScroll
    {
        [DllImport("uxtheme.dll", CharSet = CharSet.Unicode)] static extern int SetWindowTheme(IntPtr h, string app, string id);
        public static void Apply(Control c)
        {
            if (!T.Cur.Dark || !(c is ScrollableControl s) || !s.AutoScroll) return;
            void On() => SetWindowTheme(c.Handle, "DarkMode_Explorer", null);
            if (c.IsHandleCreated) On(); c.HandleCreated += (o, e) => On();
        }
    }
}
