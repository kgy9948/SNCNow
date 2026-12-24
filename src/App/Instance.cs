// 창은 하나만: 이미 켜져 있으면 data\open.req 에 할 일을 적어 두고 끝냄 → 켜져 있는 쪽이 창을 열고 그 일을 함.
// (한쪽이 관리자 권한이어도 되도록 창 메시지 대신 파일을 씀)
using System;
using System.IO;
using System.Runtime.InteropServices;
using System.Text;
using System.Threading;
using NowKit;
using NowNet;

namespace SNCNow
{
    public static class Instance
    {
        static Mutex _m; static FileSystemWatcher _w;
        static string ReqPath => Path.Combine(Kit.DataDir, "open.req");
        [DllImport("user32.dll")] static extern bool AllowSetForegroundWindow(int pid);

        /// <summary>먼저 켜진 것이면 true. 아니면 what ("", "page:files", "url:sftp://…") 을 넘기고 false</summary>
        public static bool First(string what)
        {
            bool first;
            try { _m = new Mutex(true, LocalLink.Scoped("window"), out first); }
            catch (UnauthorizedAccessException) { first = false; }
            if (first) { try { File.Delete(ReqPath); } catch { } return true; }
            AllowSetForegroundWindow(-1);
            try { File.WriteAllText(ReqPath, what ?? "", new UTF8Encoding(false)); } catch (Exception ex) { Kit.Log("창 열기 요청 실패: " + ex.Message); }
            return false;
        }
        public static void Release() { try { _w?.Dispose(); _m?.Dispose(); } catch { } _m = null; }

        public static void Listen(Action<string> open)
        {
            if (_w != null) return;
            _w = new FileSystemWatcher(Kit.DataDir, "open.req") { NotifyFilter = NotifyFilters.LastWrite | NotifyFilters.FileName };
            FileSystemEventHandler h = (s, e) =>
            {
                for (int i = 0; i < 10; i++)
                    try { if (!File.Exists(ReqPath)) return; var t = File.ReadAllText(ReqPath, Encoding.UTF8); File.Delete(ReqPath); open(t.Trim()); return; }
                    catch (IOException) { Thread.Sleep(50); }
                    catch { return; }
            };
            _w.Created += h; _w.Changed += h; _w.EnableRaisingEvents = true;
            if (File.Exists(ReqPath)) ThreadPool.QueueUserWorkItem(_ => h(null, null));   // 창을 만드는 사이에 온 것
        }
    }
}
