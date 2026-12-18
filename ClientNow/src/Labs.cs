// 실험실 (Labs): 기본 꺼짐, 설정 키 lab.<이름>. 꺼져 있으면 아무 영향 없음.
// Apply/Revert 가 있는 것은 '시스템 튜닝' — 켤 때 경고, 원래 값을 data\labs-backup.json 에 백업해 끄면 그대로 복원 (관리자 권한 필요)
using System;
using System.Collections.Generic;
using System.Linq;
using System.Media;
using System.Runtime.InteropServices;
using System.Windows.Forms;
using Microsoft.Win32;
using NowKit;
using NowLabs;

namespace ClientNow
{
    public static class Labs
    {
        public sealed class Item
        {
            public string Key, Name, Desc, Warn;
            public Func<string> Apply, Revert;
            public bool Sys => Apply != null;
        }
        public static readonly Item[] All =
        {
            new Item { Key = "awake", Name = "전송 중에는 잠자기 막기", Desc = "올리기 · 받기가 남아 있는 동안 이 PC 가 절전(잠자기)으로 들어가지 않게 합니다. 전송이 끝나거나 ClientNow 를 끝내면 바로 풀립니다 (Windows 설정은 바꾸지 않음)." },
            new Item { Key = "done", Name = "전송이 끝나면 알림", Desc = "ClientNow 창이 뒤에 있을 때 대기열의 전송이 모두 끝나면 작업 표시줄 단추를 깜빡이고 알림 소리를 냅니다." },
            new Item { Key = "smbthrottle", Name = "SMB 대역폭 제한 끄기 (시스템)", Desc = "Windows SMB 클라이언트의 대역폭 제한(EnableBandwidthThrottling)을 꺼서, 지연이 큰 연결(VPN · 먼 NAS)에서 SMB 사이트 · 탐색기 복사 속도를 올려 봅니다.",
                Apply = SmbApply, Revert = SmbRevert,
                Warn = "Windows 시스템 설정을 바꿉니다 (관리자 권한 필요).\n\n바꾸는 것:\n• SMB 클라이언트 설정 EnableBandwidthThrottling → False (Set-SmbClientConfiguration)\n  = HKLM\\SYSTEM\\CurrentControlSet\\Services\\LanmanWorkstation\\Parameters 의 DisableBandwidthThrottling (DWORD) → 1\n\n생길 수 있는 문제:\n• 느린 회선에서 큰 SMB 복사를 하는 동안 같은 PC 의 다른 네트워크 작업(통화 · 게임 등)이 느려질 수 있음\n• 이 PC 의 모든 SMB 연결(탐색기 · 네트워크 드라이브 포함)에 적용됨\n\n되돌리기: 이 항목을 끄거나 '실험실 › 모두 되돌리기' 를 누르면 바꾸기 전 값(없던 값이면 지움)으로 정확히 돌아갑니다. ClientNow 를 제거할 때도 자동으로 되돌립니다." },
        };

        public static bool On(string key)
        {
            var it = All.FirstOrDefault(x => x.Key == key);
            if (it != null && it.Sys) return SysBackup.Has(key);
            return Kit.GetBool("lab." + key, false);
        }
        public static Item Find(string key) => All.FirstOrDefault(x => x.Key.Equals(key ?? "", StringComparison.OrdinalIgnoreCase));

        /// <summary>이 프로세스에서 켜기 · 끄기 (시스템 튜닝은 관리자 권한일 때만). null 이면 성공</summary>
        public static string Turn(Item it, bool on)
        {
            if (it.Sys)
            {
                if (!Kit.IsAdmin) return "관리자 권한이 필요합니다.";
                string err = on ? it.Apply() : it.Revert();
                if (err != null) return err;
                return null;   // 시스템 항목의 켜짐 = 백업이 있음 (관리자 프로세스의 설정 파일에 쓰지 않음 — 창 쪽 설정을 덮지 않게)
            }
            Kit.Set("lab." + it.Key, on);
            return null;
        }

        /// <summary>창에서: 시스템 튜닝이고 관리자 권한이 없으면 UAC 로 'ClientNow lab on|off' 를 띄우고 기다림. null 이면 성공</summary>
        public static string TurnFromUi(Item it, bool on)
        {
            if (!it.Sys || Kit.IsAdmin) return Turn(it, on);
            if (!Kit.RelaunchElevated("lab " + (on ? "on " : "off ") + it.Key + " --yes", true)) return "관리자 권한을 받지 못해 바꾸지 않았습니다.";
            return On(it.Key) == on ? null : "바꾸지 못했습니다. 자세한 내용은 로그를 보세요.";
        }

        /// <summary>모든 실험 기능 끄기 + 바꾼 시스템 값을 원래대로. 실패한 항목의 오류 목록</summary>
        public static List<string> RevertAll(bool fromUi)
        {
            var errs = new List<string>();
            foreach (var it in All)
            {
                if (!On(it.Key)) continue;
                var e = fromUi ? TurnFromUi(it, false) : Turn(it, false);
                if (e != null) errs.Add(I18n.T(it.Name) + ": " + I18n.T(e));
            }
            return errs;
        }

        // ── 시스템: SMB 대역폭 제한 ──
        const string LwPath = @"SYSTEM\CurrentControlSet\Services\LanmanWorkstation\Parameters", LwName = "DisableBandwidthThrottling";
        static string SmbApply()
        {
            if (SysBackup.Has("smbthrottle")) return null;
            using (var r = RegTweak.Hklm64)
            {
                try { SysBackup.Put("smbthrottle", RegTweak.Read(r, LwPath, LwName)); }
                catch (Exception ex) { return ex.Message; }
                if (Ps.Run("Set-SmbClientConfiguration -EnableBandwidthThrottling $false -Force -Confirm:$false -ErrorAction Stop", out var o) != 0)
                {
                    SmbRevert();
                    return Ps.Clean(o);
                }
            }
            Kit.Log("실험실: SMB 대역폭 제한 끔");
            return null;
        }
        static string SmbRevert()
        {
            if (!(SysBackup.Get("smbthrottle") is Dictionary<string, object> b)) return null;
            bool was = !(b.TryGetValue("x", out var x) && x is bool ex && ex && b["v"] is double d && d != 0);   // 원래 제한이 켜져 있었는지
            // 1) 서비스에 바로 알리도록 cmdlet 으로, 2) 레지스트리 값은 백업 그대로 (없던 값이면 지움)
            Ps.Run("Set-SmbClientConfiguration -EnableBandwidthThrottling $" + (was ? "true" : "false") + " -Force -Confirm:$false -ErrorAction Stop", out var o);
            using (var r = RegTweak.Hklm64)
            {
                var err = RegTweak.RevertReg("smbthrottle", r, LwPath, LwName);
                if (err != null) return err;
            }
            Kit.Log("실험실: SMB 대역폭 제한 되돌림");
            return null;
        }

        // ── 전송 중 잠자기 막기 · 끝나면 알림 (창의 1초 타이머가 부름 — 같은 UI 스레드) ──
        static bool _wasBusy;
        public static void Tick(Form f, bool busy)
        {
            Awake.Hold(busy && On("awake"));
            if (_wasBusy && !busy && On("done") && f != null && !f.IsDisposed && Form.ActiveForm != f)
            {
                Flash(f);
                try { SystemSounds.Asterisk.Play(); } catch { }
            }
            _wasBusy = busy;
        }

        [StructLayout(LayoutKind.Sequential)] struct FLASHWINFO { public uint cbSize; public IntPtr hwnd; public uint dwFlags, uCount, dwTimeout; }
        [DllImport("user32.dll")] static extern bool FlashWindowEx(ref FLASHWINFO fi);
        static void Flash(Form f)
        {
            try
            {
                var fi = new FLASHWINFO { hwnd = f.Handle, dwFlags = 0x3 | 0xC, uCount = 5, dwTimeout = 0 };   // 창 · 작업 표시줄, 창을 볼 때까지
                fi.cbSize = (uint)Marshal.SizeOf(fi);
                FlashWindowEx(ref fi);
            }
            catch { }
        }
    }
}
