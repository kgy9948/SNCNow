// Windows 연동: 로그온 시 자동 실행(작업 스케줄러) · 방화벽 규칙 · SMB(Windows 파일 공유) 관리
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Management;
using System.Text;
using Microsoft.Win32;
using NowKit;

namespace NowNet
{
    public static class Sys
    {
        public const string Rule = "SyncPier", OldRule = "SNCNow";   // 옛 이름의 규칙은 새 규칙을 만들 때 · 치울 때 함께 지움
        /// <summary>창이 있는 exe (터미널에서는 콘솔용 사본 SNCNow.com 이 돌고 있을 수 있음)</summary>
        public static string GuiExe
        {
            get { var e = Path.ChangeExtension(Kit.ExePath, ".exe"); return File.Exists(e) ? e : Kit.ExePath; }
        }

        // ───── 자동 실행 (방식 · 작업 · Run 값은 NowKit 의 AutoStart 가 맡음) ─────
        /// <summary>서버는 네트워크에서 접속을 받고 설정 파일도 일반 프로그램이 고칠 수 있으므로, 관리자 권한으로 저절로 켜는 방식은 넣지 않음</summary>
        public static readonly AutoStartSpec Auto = new AutoStartSpec
        {
            Testing = true,
            Modes = new[] { "normal", "admin-uac", "boot" }, OldTask = "normal", BootLimited = true, OldRun = a => a.Contains("--tray") ? "admin-uac" : "normal",
            Notes =
            {
                ["normal"] = "확인 창 없이 조용히 켭니다. 서버 · 파일 전송이 모두 됩니다.", ["admin-uac"] = "관리자만 볼 수 있는 폴더를 공유할 때만 필요합니다. 취소하면 켜지지 않습니다.",
                ["boot"] = "아무도 로그인하지 않아도 서버가 내 계정의 보통 권한으로 돕니다. 로그인하면 창이 그 서버에 이어서 붙습니다. 네트워크 드라이브에 있는 폴더는 로그인한 뒤에만 열립니다.",
            },
            NoAdmin = "네트워크에서 접속을 받는 서버라서, 관리자 권한으로 조용히 켜는 방식은 일부러 넣지 않았습니다.",
            Installed = target => { if (FirewallRuleExists() || Ext("netsh.exe", "advfirewall firewall show rule name=\"" + OldRule + "\"", out _, 15000) == 0) { Kit.Set("fw.done", null); EnsureFirewall(); } },
        };
        public static bool AutoStart => NowKit.AutoStart.Read().Mode != "off";
        /// <summary>이 설치본의 자동 실행 중 치울 때 관리자 확인이 필요한 것이 있나</summary>
        public static bool MyTask { get { var s = NowKit.AutoStart.Read(); return s.Task && NowKit.AutoStart.IsMine(); } }
        /// <summary>이 설치본의 자동 실행을 한 줄로 적은 것 ("방식;기다림;창;아이콘"). 없으면 ""</summary>
        public static string MyAuto { get { var s = NowKit.AutoStart.Read(); return s.Mode == "off" || !NowKit.AutoStart.IsMine() ? "" : (Auto.Modes.Contains(s.Mode) && s.Problem != "old" ? s.Mode : Auto.OldTask) + ";" + s.Delay + ";" + (s.Window ? 1 : 0) + ";" + (s.Visible || s.Mode != "boot" ? 1 : 0); } }
        /// <summary>적어 둔 것을 읽음 (1.1.0 의 task · uac 도). 모르는 글이면 null</summary>
        public static string[] ParseAuto(string a)
        {
            a = a == "task" ? "normal;0;0;1" : a == "uac" ? "admin-uac;0;0;1" : a; var p = (a ?? "").Split(';');
            return p.Length == 4 && Auto.Modes.Contains(p[0]) && int.TryParse(p[1], out int d) && d >= 0 && d <= 300 ? p : null;
        }
        public static bool SetAuto(string a, out string err) { var p = ParseAuto(a); if (p == null) { err = null; return true; } return NowKit.AutoStart.Set(p[0], int.Parse(p[1]), p[2] == "1", p[3] == "1", true, out err) == NowKit.AutoStart.Ok; }

        /// <summary>작업 스케줄러 · 방화벽 명령은 모두 여기로 (시험에서는 가짜 Windows 로)</summary>
        static int Ext(string file, string args, out string o, int ms) => SimSys.On ? SimSys.Run(file, args, out o) : Kit.Run(file, args, out o, ms);
        /// <summary>관리자 권한으로 돌고 있음</summary>
        public static bool Elevated => SimSys.On ? SimSys.Elevated : Kit.IsAdmin;

        // ───── 이 exe 가 만든 것만 (서버 기능을 끌 때 치움): 다른 폴더에 있는 SNCNow 의 것은 건드리지 않음 ─────
        /// <summary>명령 출력에 이 exe 경로가 있나. 콘솔 글자표 때문에 한글이 깨질 수 있어 영문 · 숫자 부분만 비교</summary>
        internal static bool Mentions(string output, string exe)
        {
            string A(string x) => System.Text.RegularExpressions.Regex.Replace(x ?? "", @"[^\x21-\x7E]+", "").ToLowerInvariant();
            return A((output ?? "").Replace("&amp;", "&")).Contains(A(exe));
        }
        public static bool MyFirewall => Ext("netsh.exe", "advfirewall firewall show rule name=\"" + Rule + "\" verbose", out var o, 15000) == 0 && Mentions(o, GuiExe);
        public static void RemoveMyFirewall() { Ext("netsh.exe", "advfirewall firewall delete rule name=\"" + Rule + "\" program=\"" + GuiExe + "\"", out _, 15000); if (HasCopy) Ext("netsh.exe", "advfirewall firewall delete rule name=\"" + Rule + "\" program=\"" + Protected.CopyExe + "\"", out _, 15000); Kit.Set("fw.done", null); }
        /// <summary>로그인 전에 도는 보호된 복사본이 따로 있음 → 방화벽도 두 exe 를 함께 허용</summary>
        static bool HasCopy => File.Exists(Protected.CopyExe);
        static string MainExe => Protected.IsCopy ? Protected.CopySource ?? GuiExe : GuiExe;
        // ───── 방화벽: 이 exe 의 들어오는 연결 허용 (개인 · 도메인 네트워크, 로컬만이 아니면 공용도) ─────
        static string FwProfile => Hub.Config.LanOnly ? "private,domain" : "any";
        static string FwKey => MainExe + "|" + FwProfile + (HasCopy ? "|copy" : "");
        /// <summary>지금 설정에 맞는 방화벽 규칙이 있음 (관리자 권한 없이 확인)</summary>
        public static bool FirewallOk => Kit.Get("fw.done", "") == FwKey && FirewallRuleExists();
        public static bool AllowFirewall(out string err)
        {
            err = null;
            if (!Elevated) return Admin.Run("firewall on", out err);
            EnsureFirewall();
            if (FirewallOk) return true;
            err = "방화벽 규칙을 만들지 못했습니다."; return false;
        }
        public static void EnsureFirewall()
        {
            if (!Elevated) return;
            string profile = FwProfile;
            var key = FwKey;
            if (Kit.Get("fw.done", "") == key && Ext("netsh.exe", "advfirewall firewall show rule name=\"" + Rule + "\"", out _, 15000) == 0) return;
            RemoveFirewall();
            bool ok = true;
            foreach (var exe in HasCopy && !Protected.Same(MainExe, Protected.CopyExe) ? new[] { MainExe, Protected.CopyExe } : new[] { MainExe })
            {
                ok &= Ext("netsh.exe", "advfirewall firewall add rule name=\"" + Rule + "\" dir=in action=allow protocol=TCP program=\"" + exe + "\" enable=yes profile=" + profile, out _, 15000) == 0;
                ok &= Ext("netsh.exe", "advfirewall firewall add rule name=\"" + Rule + "\" dir=in action=allow protocol=UDP localport=" + NowProto.DiscoveryPort + " program=\"" + exe + "\" enable=yes profile=" + profile, out _, 15000) == 0;
            }
            if (ok) Kit.Set("fw.done", key);
        }
        public static void RemoveFirewall() { foreach (var n in new[] { Rule, OldRule }) Ext("netsh.exe", "advfirewall firewall delete rule name=\"" + n + "\"", out _, 15000); }
        public static bool FirewallRuleExists() => Ext("netsh.exe", "advfirewall firewall show rule name=\"" + Rule + "\"", out _, 15000) == 0;

        // ───── SMB ─────
        public sealed class Share { public string Name, Path, Desc, Access = ""; public bool Special; }

        public static List<Share> Shares()
        {
            var r = new List<Share>();
            try
            {
                using (var s = new ManagementObjectSearcher("SELECT Name, Path, Description, Type FROM Win32_Share"))
                    foreach (ManagementObject o in s.Get())
                    {
                        uint type = Convert.ToUInt32(o["Type"]);
                        if ((type & 0xFF) != 0) continue;   // 디스크만 (프린터 · IPC 제외)
                        r.Add(new Share { Name = (string)o["Name"], Path = (string)o["Path"], Desc = (string)o["Description"] ?? "", Special = (type & 0x80000000) != 0 || ((string)o["Name"]).EndsWith("$") });
                    }
            }
            catch (Exception ex) { Kit.Log("공유 목록 실패: " + ex.Message); }
            // 권한 (PowerShell 한 번으로)
            try
            {
                if (r.Any(x => !x.Special) && Kit.Run("powershell.exe", "-NoProfile -Command \"[Console]::OutputEncoding=[Text.Encoding]::UTF8; Get-SmbShareAccess -Name * -ErrorAction SilentlyContinue | ForEach-Object { $_.Name + \\\"`t\\\" + $_.AccountName + \\\"`t\\\" + $_.AccessRight + \\\"`t\\\" + $_.AccessControlType }\"", out var o, 30000, Encoding.UTF8) == 0)
                {
                    foreach (var line in o.Split('\n'))
                    {
                        var f = line.Trim().Split('\t'); if (f.Length < 4 || f[3] != "Allow") continue;
                        var sh = r.FirstOrDefault(x => x.Name.Equals(f[0], StringComparison.OrdinalIgnoreCase)); if (sh == null) continue;
                        var who = f[1].Contains("\\") ? f[1].Substring(f[1].LastIndexOf('\\') + 1) : f[1];
                        sh.Access += (sh.Access.Length > 0 ? ", " : "") + who + " (" + (f[2] == "Full" ? "R/W" : f[2] == "Change" ? "R/W" : "R") + ")";
                    }
                }
            }
            catch { }
            return r;
        }

        /// <summary>who: "everyone" 또는 Windows 계정 이름. write: 변경 권한</summary>
        public static bool AddShare(string name, string path, string who, bool write, out string err)
        {
            err = null;
            if (string.IsNullOrWhiteSpace(name) || name.IndexOfAny(new[] { '\\', '/', ':', '*', '?', '"', '<', '>', '|', ',', ';', '=', '+', '[', ']' }) >= 0) { err = "공유 이름에 쓸 수 없는 문자가 있습니다."; return false; }
            if (!Directory.Exists(path)) { err = "폴더가 없습니다."; return false; }
            if (!Kit.IsAdmin) return Admin.Run("smb add " + Kit.Quote(name) + " " + Kit.Quote(path) + (who == "everyone" ? "" : " --user " + Kit.Quote(who)) + (write ? " --write" : ""), out err);
            string acct = who == "everyone" ? "*S-1-1-0" : who;  // SID 로 쓰면 언어와 상관없음
            string ps = "New-SmbShare -Name '" + name.Replace("'", "''") + "' -Path '" + path.Replace("'", "''") + "' " + (write ? "-ChangeAccess" : "-ReadAccess") + " '" + acct.Replace("'", "''") + "' -Description 'SyncPier' -ErrorAction Stop | Out-Null";
            if (acct.StartsWith("*S-")) ps = ps.Replace("'" + acct + "'", "(New-Object Security.Principal.SecurityIdentifier('S-1-1-0')).Translate([Security.Principal.NTAccount]).Value");
            int c = Kit.Run("powershell.exe", "-NoProfile -Command \"[Console]::OutputEncoding=[Text.Encoding]::UTF8; " + ps.Replace("\"", "\\\"") + "\"", out var o, 60000, Encoding.UTF8);
            if (c != 0) { err = Clean(o); return false; }
            EnableSmbFirewall();
            return true;
        }

        public static bool RemoveShare(string name, out string err)
        {
            err = null;
            if (!Kit.IsAdmin) return Admin.Run("smb del " + Kit.Quote(name), out err);
            int c = Kit.Run("net.exe", "share \"" + name + "\" /delete /y", out var o, 30000);
            if (c != 0) err = Clean(o);
            return c == 0;
        }

        /// <summary>"파일 및 프린터 공유" 방화벽 규칙 묶음 켜기 (언어와 상관없는 그룹 ID)</summary>
        public static void EnableSmbFirewall()
        {
            Kit.Run("powershell.exe", "-NoProfile -Command \"Enable-NetFirewallRule -Group '@FirewallAPI.dll,-28502' -ErrorAction SilentlyContinue\"", out _, 60000);
        }

        /// <summary>현재 연결된 네트워크가 공용 프로필이면 그 이름들 (공용이면 SMB · 찾기가 막힘)</summary>
        public static List<string> PublicNetworks()
        {
            var r = new List<string>();
            try
            {
                if (Kit.Run("powershell.exe", "-NoProfile -Command \"[Console]::OutputEncoding=[Text.Encoding]::UTF8; Get-NetConnectionProfile | Where-Object NetworkCategory -eq 'Public' | ForEach-Object { $_.Name }\"", out var o, 20000, Encoding.UTF8) == 0)
                    r.AddRange(o.Split('\n').Select(x => x.Trim()).Where(x => x.Length > 0));
            }
            catch { }
            return r;
        }
        public static bool SetPrivate(out string err)
        {
            if (!Kit.IsAdmin) return Admin.Run("network-private", out err);
            int c = Kit.Run("powershell.exe", "-NoProfile -Command \"Get-NetConnectionProfile | Where-Object NetworkCategory -eq 'Public' | Set-NetConnectionProfile -NetworkCategory Private -ErrorAction Stop\"", out var o, 30000, Encoding.UTF8);
            err = c == 0 ? null : Clean(o);
            return c == 0;
        }

        static string Clean(string o)
        {
            o = (o ?? "").Trim();
            var lines = o.Split('\n').Select(x => x.Trim()).Where(x => x.Length > 0 && !x.StartsWith("+ ") && !x.StartsWith("At line") && !x.StartsWith("위치 ") && !x.Contains("CategoryInfo") && !x.Contains("FullyQualifiedErrorId")).ToList();
            return lines.Count > 0 ? string.Join(" ", lines.Take(3)) : "실패";
        }

        /// <summary>Windows 자체 OpenSSH 서버(sshd)가 22 번을 쓰고 있는지</summary>
        public static bool SshdRunning()
        {
            try { using (var s = new System.ServiceProcess.ServiceController("sshd")) return s.Status == System.ServiceProcess.ServiceControllerStatus.Running; }
            catch { return false; }
        }
    }
}
