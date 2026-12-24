// 관리자 권한이 필요한 일만 따로: 창은 보통 권한으로 돌고, 방화벽 · 공유 폴더 · 조용한 자동 실행 · 시스템 튜닝을 바꿀 때만
// 같은 exe 를 UAC 로 한 번 불러 그 명령만 하고 끝냄 (그래서 탐색기에서 끌어다 놓기가 늘 됨).
using System;
using System.Diagnostics;
using System.IO;
using System.Text;
using NowKit;

namespace NowNet
{
    public static class Admin
    {
        static string OutPath => Path.Combine(Kit.DataDir, "admin-result.txt");

        /// <summary>'SyncPier --admin 명령' 을 관리자 권한으로 실행하고 기다림. 실패하면 err 에 이유</summary>
        public static bool Run(string args, out string err)
        {
            err = null;
            try { File.Delete(OutPath); } catch { }
            try
            {
                if (SimSys.On && SimSys.Get("uac") == "deny") throw new System.ComponentModel.Win32Exception(1223);
                using (var p = Process.Start(SimSys.On ? new ProcessStartInfo(Sys.GuiExe, "--admin " + args) { UseShellExecute = false } : new ProcessStartInfo(Sys.GuiExe, "--admin " + args) { UseShellExecute = true, Verb = "runas", WorkingDirectory = Kit.ExeDir }))
                {
                    p.WaitForExit();
                    if (p.ExitCode == 0) return true;
                }
                try { err = File.ReadAllText(OutPath, Encoding.UTF8).Trim(); } catch { }
                if (string.IsNullOrEmpty(err)) err = "바꾸지 못했습니다. 자세한 내용은 로그를 보세요.";
            }
            catch (System.ComponentModel.Win32Exception ex) when (ex.NativeErrorCode == 1223) { err = "관리자 권한을 받지 못해 바꾸지 않았습니다."; }
            catch (Exception ex) { err = ex.Message; }
            Kit.Log("관리자 명령 실패: " + args.Split(' ')[0] + " — " + err);
            return false;
        }

        /// <summary>(관리자 쪽) 명령을 하고 오류 글만 파일로 넘김</summary>
        public static int Serve(Func<int> cmd)
        {
            SimSys.Elevated = SimSys.On; if (SimSys.On) AutoStart.SimElevate();
            var e = new StringWriter(); Console.SetError(e); Console.SetOut(TextWriter.Null);
            int c = cmd();
            try { File.WriteAllText(OutPath, e.ToString(), new UTF8Encoding(false)); } catch { }
            return c;
        }
    }
}
