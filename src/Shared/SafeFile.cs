// 설정 파일 쓰기 · 읽기: 쓰는 도중에 다른 쪽(뒤에서 도는 서버 · 창 · 명령줄)이 읽어도, 도중에 꺼져도 설정이 비지 않게
using System;
using System.IO;
using System.Text;
using System.Threading;
using NowKit;

namespace NowNet
{
    public static class SafeFile
    {
        /// <summary>옆에 다 쓴 뒤 바꿔 끼움. 앞의 내용은 .bak 에 (backup = false 면 .bak 을 건드리지 않음)</summary>
        public static void Write(string path, string text, bool backup = true)
        {
            Directory.CreateDirectory(Path.GetDirectoryName(path));
#if LINUX
            for (int i = 0; ; i++) try { Kit.WritePrivate(path, text, backup && i < 10); return; } catch (IOException) when (i < 12) { Thread.Sleep(25); }   // 둘이 함께 저장하면 .bak 을 만들다 부딪힐 수 있음
#else
            string tmp = path + "." + Guid.NewGuid().ToString("N").Substring(0, 6) + ".tmp";
            try
            {
                using (var f = new FileStream(tmp, FileMode.CreateNew, FileAccess.Write)) { var b = new UTF8Encoding(false).GetBytes(text); f.Write(b, 0, b.Length); f.Flush(true); }   // 디스크까지: 전원이 나가도 빈 파일이 남지 않게
                for (int i = 0; ; i++)
                    try { if (File.Exists(path)) File.Replace(tmp, path, backup ? path + ".bak" : null, true); else File.Move(tmp, path); return; }
                    catch (IOException) when (i < 40) { Thread.Sleep(25); }   // 다른 쪽이 막 읽는 중
            }
            finally { try { File.Delete(tmp); } catch { } }
#endif
        }

        static object Try(string path, ref string why)
        {
            try { if (!File.Exists(path)) { why = "없음"; return null; } var o = MiniJson.Parse(File.ReadAllText(path, Encoding.UTF8)); if (o == null) why = "빈 파일"; return o; } catch (Exception ex) { why = ex.Message; return null; }
        }
        public static object ReadJson(string path) => ReadJson(path, out _);
        /// <summary>JSON 읽기. 바꿔 끼우는 순간이면 조금 기다렸다 다시. 끝내 못 읽으면 예비(.bak · .good)로 되살림.
        /// how: ok · none(처음부터 없음) · spare(예비로 되살림) · bad(깨졌고 예비도 없음)</summary>
        public static object ReadJson(string path, out string how)
        {
            string why = null; how = "ok"; bool spare = File.Exists(path + ".bak") || File.Exists(path + ".good");
            for (int i = 0; i < 20; i++)
            {
                var o = Try(path, ref why); if (o != null) return o;
                if (!spare && !File.Exists(path)) { how = "none"; return null; }
                Thread.Sleep(25);
            }
            Kit.Log(Path.GetFileName(path) + " 읽기 실패: " + why);
            bool there = File.Exists(path); if (there) try { File.Copy(path, path + ".broken", true); } catch { }   // 다음 저장에 덮이기 전에 남겨 둠
            foreach (var s in new[] { ".bak", ".good" })
            {
                var o = Try(path + s, ref why); if (o == null) continue;
                how = "spare"; Kit.Log(Path.GetFileName(path) + " 을(를) " + s + " 로 되살림");
                try { Write(path, File.ReadAllText(path + s, Encoding.UTF8), false); } catch (Exception ex) { Kit.Log("되살린 것 저장 실패: " + ex.Message); }   // 깨진 것이 .bak 으로 밀려 들어가지 않게 backup 없이
                return o;
            }
            how = there ? "bad" : "none"; return null;
        }
    }
}
