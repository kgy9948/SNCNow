// 실험실의 '시스템 튜닝' 공통 부분 (ServerNow · ClientNow 같은 내용):
//   바꾸기 전 원래 값을 data\labs-backup.json 에 저장하고, 끄면 정확히 원래대로 돌려 놓음.
//   켜져 있는지 = 백업이 있는지 (다른 프로세스 · 관리자 권한으로 바꿔도 같은 파일을 봄)
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Runtime.InteropServices;
using System.Text;
using Microsoft.Win32;
using NowKit;

namespace NowLabs
{
    public static class SysBackup
    {
        static readonly object L = new object();
        static string FilePath => Path.Combine(Kit.DataDir, "labs-backup.json");

        static Dictionary<string, object> Load()
        {
            try { return File.Exists(FilePath) ? MiniJson.Obj(MiniJson.Parse(File.ReadAllText(FilePath, Encoding.UTF8))) ?? new Dictionary<string, object>() : new Dictionary<string, object>(); }
            catch { return new Dictionary<string, object>(); }
        }
        public static object Get(string key) { lock (L) return Load().TryGetValue(key, out var v) ? v : null; }
        public static bool Has(string key) => Get(key) != null;
        public static bool Any { get { lock (L) return Load().Count > 0; } }

        /// <summary>v == null 이면 지움. 다 지워지면 파일도 지움</summary>
        public static void Put(string key, object v)
        {
            lock (L)
            {
                var d = Load();
                if (v == null) d.Remove(key); else d[key] = v;
                if (d.Count == 0) { try { File.Delete(FilePath); } catch { } return; }
                string tmp = FilePath + ".tmp";
                File.WriteAllText(tmp, MiniJson.Write(d), new UTF8Encoding(false));
                if (File.Exists(FilePath)) File.Replace(tmp, FilePath, null); else File.Move(tmp, FilePath);
            }
        }
    }

    /// <summary>레지스트리 값 하나를 정확히 백업 · 복원 (없던 값이면 지움, 종류 그대로)</summary>
    public static class RegTweak
    {
        public static Dictionary<string, object> Read(RegistryKey root, string path, string name)
        {
            using (var k = root.OpenSubKey(path))
            {
                var v = k?.GetValue(name, null, RegistryValueOptions.DoNotExpandEnvironmentNames);
                if (v == null) return MiniJson.O("x", false);
                var kind = k.GetValueKind(name);
                object s;
                switch (kind)
                {
                    case RegistryValueKind.DWord: s = (double)unchecked((uint)(int)v); break;
                    case RegistryValueKind.QWord: s = unchecked((ulong)(long)v).ToString(); break;
                    case RegistryValueKind.Binary: s = Convert.ToBase64String((byte[])v); break;
                    case RegistryValueKind.MultiString: s = ((string[])v).Cast<object>().ToList(); break;
                    default: s = Convert.ToString(v); break;
                }
                return MiniJson.O("x", true, "k", kind.ToString(), "v", s);
            }
        }

        public static void Restore(RegistryKey root, string path, string name, Dictionary<string, object> b)
        {
            if (!(b.TryGetValue("x", out var x) && x is bool ex && ex))
            {
                using (var k = root.OpenSubKey(path, true)) k?.DeleteValue(name, false);
                return;
            }
            var kind = (RegistryValueKind)Enum.Parse(typeof(RegistryValueKind), (string)b["k"]);
            object v = b["v"], w;
            switch (kind)
            {
                case RegistryValueKind.DWord: w = unchecked((int)(uint)(double)v); break;
                case RegistryValueKind.QWord: w = unchecked((long)ulong.Parse((string)v)); break;
                case RegistryValueKind.Binary: w = Convert.FromBase64String((string)v); break;
                case RegistryValueKind.MultiString: w = ((List<object>)v).Select(o => Convert.ToString(o)).ToArray(); break;
                default: w = (string)v; break;
            }
            using (var k = root.CreateSubKey(path)) k.SetValue(name, w, kind);
        }

        /// <summary>백업한 뒤 값 쓰기. 실패하면 백업을 지우고 오류 문구</summary>
        public static string Apply(string key, RegistryKey root, string path, string name, object value, RegistryValueKind kind)
        {
            if (SysBackup.Has(key)) return null;
            try
            {
                SysBackup.Put(key, Read(root, path, name));
                using (var k = root.CreateSubKey(path)) k.SetValue(name, value, kind);
                return null;
            }
            catch (Exception ex) { RevertReg(key, root, path, name); SysBackup.Put(key, null); return ex.Message; }
        }

        public static string RevertReg(string key, RegistryKey root, string path, string name)
        {
            if (!(SysBackup.Get(key) is Dictionary<string, object> b)) return null;
            try { Restore(root, path, name, b); SysBackup.Put(key, null); return null; }
            catch (Exception ex) { return ex.Message; }
        }

        public static RegistryKey Hklm64 => RegistryKey.OpenBaseKey(RegistryHive.LocalMachine, RegistryView.Registry64);
    }

    public static class Ps
    {
        /// <summary>PowerShell 스크립트 실행 (인코딩된 명령이라 따옴표 걱정 없음). 출력은 UTF-8</summary>
        public static int Run(string script, out string output, int timeoutMs = 60000)
        {
            string full = "$ProgressPreference='SilentlyContinue'; [Console]::OutputEncoding=[Text.Encoding]::UTF8; " + script;
            string enc = Convert.ToBase64String(Encoding.Unicode.GetBytes(full));
            return Kit.Run("powershell.exe", "-NoProfile -NonInteractive -ExecutionPolicy Bypass -EncodedCommand " + enc, out output, timeoutMs, Encoding.UTF8);
        }
        public static string Q(string s) => "'" + (s ?? "").Replace("'", "''") + "'";
        public static string Clean(string o)
        {
            var lines = (o ?? "").Split('\n').Select(x => x.Trim()).Where(x => x.Length > 0 && !x.StartsWith("+ ") && !x.StartsWith("At line") && !x.StartsWith("위치 ") && !x.Contains("CategoryInfo") && !x.Contains("FullyQualifiedErrorId")).ToList();
            return lines.Count > 0 ? string.Join(" ", lines.Take(3)) : "실패";
        }
    }

    /// <summary>잠자기 막기 (SetThreadExecutionState). 프로세스가 끝나면 Windows 가 알아서 풀어 줌 — 시스템 설정은 바꾸지 않음</summary>
    public static class Awake
    {
        [DllImport("kernel32.dll")] static extern uint SetThreadExecutionState(uint f);
        const uint Continuous = 0x80000000, System = 0x00000001;
        static bool _held;
        /// <summary>같은 스레드에서 불러야 함 (상태는 부른 스레드에 붙음)</summary>
        public static void Hold(bool on)
        {
            if (on == _held) return;
            SetThreadExecutionState(on ? Continuous | System : Continuous);
            _held = on;
        }
        public static bool Held => _held;
    }
}
