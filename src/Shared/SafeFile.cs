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
        /// <summary>옆에 다 쓴 뒤 바꿔 끼움. 앞의 내용은 .bak 에</summary>
        public static void Write(string path, string text)
        {
            Directory.CreateDirectory(Path.GetDirectoryName(path));
#if LINUX
            for (int i = 0; ; i++) try { Kit.WritePrivate(path, text, i < 10); return; } catch (IOException) when (i < 12) { Thread.Sleep(25); }   // 둘이 함께 저장하면 .bak 을 만들다 부딪힐 수 있음
#else
            string tmp = path + "." + Guid.NewGuid().ToString("N").Substring(0, 6) + ".tmp";
            try
            {
                File.WriteAllText(tmp, text, new UTF8Encoding(false));
                for (int i = 0; ; i++)
                    try { if (File.Exists(path)) File.Replace(tmp, path, path + ".bak", true); else File.Move(tmp, path); return; }
                    catch (IOException) when (i < 40) { Thread.Sleep(25); }   // 다른 쪽이 막 읽는 중
            }
            finally { try { File.Delete(tmp); } catch { } }
#endif
        }

        /// <summary>JSON 읽기. 바꿔 끼우는 순간이면 조금 기다렸다 다시, 끝내 못 읽으면 .bak. 처음부터 없으면 바로 null</summary>
        public static object ReadJson(string path)
        {
            string why = null;
            for (int i = 0; i < 20; i++)
            {
                try
                {
                    if (!File.Exists(path)) { if (!File.Exists(path + ".bak")) return null; why = "없음"; }
                    else { var o = MiniJson.Parse(File.ReadAllText(path, Encoding.UTF8)); if (o != null) return o; why = "빈 파일"; }
                }
                catch (Exception ex) { why = ex.Message; }
                Thread.Sleep(25);
            }
            Kit.Log(Path.GetFileName(path) + " 읽기 실패: " + why);
            try { if (File.Exists(path)) File.Copy(path, path + ".broken", true); } catch { }   // 다음 저장에 덮이기 전에 남겨 둠
            try { return File.Exists(path + ".bak") ? MiniJson.Parse(File.ReadAllText(path + ".bak", Encoding.UTF8)) : null; } catch { return null; }
        }
    }
}
