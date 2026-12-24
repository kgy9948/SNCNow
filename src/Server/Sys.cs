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
        const string Task = "NAMU.LABS\\SNCNow";
        public const string Rule = "SNCNow";
        /// <summary>창이 있는 exe (터미널에서는 콘솔용 사본 SNCNow.com 이 돌고 있을 수 있음)</summary>
        public static string GuiExe
        {
            get { var e = Path.ChangeExtension(Kit.ExePath, ".exe"); return File.Exists(e) ? e : Kit.ExePath; }
        }

        // ───── 자동 실행 ─────
        //   task = 조용히: 작업 스케줄러 (가장 높은 권한, 로그온 20초 뒤) — UAC 창 없음
        //   uac  = 알림: HKCU Run → 로그온할 때 UAC 창으로 관리자 권한 요청 (취소하면 조용히 끝)
        const string RunKey = @"Software\Microsoft\Windows\CurrentVersion\Run", RunName = "SNCNow";
        public static readonly string[] AutoModes = { "off", "task", "uac" };
        public static string AutoModeLabel(string m) => m == "task" ? "조용히 실행 — 서비스처럼, UAC 창 없음 (권장)" : m == "uac" ? "알림 — 로그온할 때 UAC 창으로 확인" : "자동으로 실행하지 않음";
        public static bool TaskExists => Ext("schtasks.exe", "/Query /TN \"" + Task + "\"", out _, 15000) == 0;
        static bool RunExists { get { if (SimSys.On) return SimSys.Get("run").Length > 0; try { using (var k = Registry.CurrentUser.OpenSubKey(RunKey)) return k?.GetValue(RunName) is string s && s.IndexOf(GuiExe, StringComparison.OrdinalIgnoreCase) >= 0; } catch { return false; } } }
        public static string AutoMode => TaskExists ? "task" : RunExists ? "uac" : "off";
        public static bool AutoStart => AutoMode != "off";
        public static bool SetAutoStart(bool on, out string err) => SetAutoMode(on ? "task" : "off", out err);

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
        public static bool MyTask => Ext("schtasks.exe", "/Query /TN \"" + Task + "\" /XML", out var o, 15000) == 0 && Mentions(o, GuiExe);
        public static bool MyFirewall => Ext("netsh.exe", "advfirewall firewall show rule name=\"" + Rule + "\" verbose", out var o, 15000) == 0 && Mentions(o, GuiExe);
        public static string MyAutoMode => MyTask ? "task" : RunExists ? "uac" : "off";
        public static void RemoveMyFirewall() { Ext("netsh.exe", "advfirewall firewall delete rule name=\"" + Rule + "\" program=\"" + GuiExe + "\"", out _, 15000); Kit.Set("fw.done", null); }
        /// <summary>로그온할 때 UAC 창으로 확인하는 자동 실행 (HKCU, 관리자 권한 필요 없음)</summary>
        public static void SetRun(bool on)
        {
            if (on == RunExists) return;
            if (SimSys.On) { SimSys.Set("run", on ? GuiExe : ""); return; }
            using (var k = Registry.CurrentUser.CreateSubKey(RunKey)) if (on) k.SetValue(RunName, "\"" + GuiExe + "\" --tray"); else k.DeleteValue(RunName, false);
        }
        public static bool SetTask(bool on, out string err)
        {
            int c = on ? Ext("schtasks.exe", "/Create /F /TN \"" + Task + "\" /SC ONLOGON /RL HIGHEST /DELAY 0000:20 /TR \"\\\"" + GuiExe + "\\\" --tray\"", out var o, 20000)
                : Ext("schtasks.exe", "/Delete /F /TN \"" + Task + "\"", out o, 20000);
            err = c == 0 ? null : (o ?? "").Trim();
            return c == 0;
        }

        /// <summary>자동 실행 방식 바꾸기. 작업 스케줄러는 관리자 권한 필요 (ServerNow 창 · 관리자 터미널)</summary>
        public static bool SetAutoMode(string mode, out string err)
        {
            err = null;
            // 창은 보통 권한으로 돌므로 작업 스케줄러를 만들고 지울 때만 관리자 확인(UAC)을 받음
            if (!Elevated && (mode == "task" || TaskExists)) return Admin.Run("autostart " + (mode == "task" ? "quiet" : mode), out err);
            try
            {
                if (SimSys.On) SimSys.Set("run", mode == "uac" ? GuiExe : "");
                else using (var k = Registry.CurrentUser.CreateSubKey(RunKey))
                    if (mode == "uac") k.SetValue(RunName, "\"" + GuiExe + "\" --tray"); else k.DeleteValue(RunName, false);
            }
            catch (Exception ex) { err = ex.Message; return false; }
            bool want = mode == "task";
            return want == TaskExists || SetTask(want, out err);
        }

        // ───── 방화벽: 이 exe 의 들어오는 연결 허용 (개인 · 도메인 네트워크, 로컬만이 아니면 공용도) ─────
        static string FwProfile => Hub.Config.LanOnly ? "private,domain" : "any";
        static string FwKey => GuiExe + "|" + FwProfile;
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
            Ext("netsh.exe", "advfirewall firewall delete rule name=\"" + Rule + "\"", out _, 15000);
            int c1 = Ext("netsh.exe", "advfirewall firewall add rule name=\"" + Rule + "\" dir=in action=allow protocol=TCP program=\"" + GuiExe + "\" enable=yes profile=" + profile, out _, 15000);
            int c2 = Ext("netsh.exe", "advfirewall firewall add rule name=\"" + Rule + "\" dir=in action=allow protocol=UDP localport=" + NowProto.DiscoveryPort + " program=\"" + GuiExe + "\" enable=yes profile=" + profile, out _, 15000);
            if (c1 == 0 && c2 == 0) Kit.Set("fw.done", key);
        }
        public static void RemoveFirewall() => Ext("netsh.exe", "advfirewall firewall delete rule name=\"" + Rule + "\"", out _, 15000);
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
            string ps = "New-SmbShare -Name '" + name.Replace("'", "''") + "' -Path '" + path.Replace("'", "''") + "' " + (write ? "-ChangeAccess" : "-ReadAccess") + " '" + acct.Replace("'", "''") + "' -Description 'SNCNow' -ErrorAction Stop | Out-Null";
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
