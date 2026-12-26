// (검수용) --shot 으로 화면을 그릴 때의 지어낸 자료. 배포본에는 자료가 들어가지 않음
using System;
using System.Collections.Generic;
using System.Net;
using NowKit;
using NowNet;
using SncClient;

namespace SNCNow
{
    static class Demo
    {
        public static readonly List<(string n, bool d, long s, DateTime t)> Local = new(); public static readonly List<TJob> Jobs = new();
        public static void Fill(MainWindow w)
        {
#if NOWSHOT
            string T(string k, string e) => I18n.En ? e : k; var d = DateTime.Today.AddHours(-30); Hub.Config = new ServerConfig { On = true, Web = true, ServerName = T("서재 컴퓨터", "Study PC") }; var u = new User { Name = "family", LastLogin = "2026-12-20 19:12" }; u.Mounts.Add(new Mount { Name = T("사진", "Photos"), Path = Kit.Home + "/Pictures", Write = true }); u.Mounts.Add(new Mount { Name = T("음악", "Music"), Path = Kit.Home + "/Music" }); Hub.Config.Users.Add(u); var g = new User { Name = "guest", Expires = "2027-01-31" }; g.Mounts.Add(new Mount { Name = T("나눔", "Public"), Path = Kit.Home + "/Public" }); Hub.Config.Users.Add(g);
            Sites.All = new() { new Site { Name = T("집 NAS", "Home NAS"), Proto = "sftp", Host = "nas.example.org", User = "family" }, new Site { Name = T("거실 PC", "Living room PC"), Proto = "now", Host = "192.168.0.10", User = "family" }, new Site { Name = T("웹 호스팅", "Web hosting"), Proto = "ftpes", Host = "ftp.example.com", User = "site" } };
            foreach (var (n, dir, s) in new[] { (T("여름 여행", "Summer trip"), true, 0L), (T("영수증", "Receipts"), true, 0), (T("견적서.pdf", "Quote.pdf"), false, 482113), (T("발표 자료.odp", "Slides.odp"), false, 8812034), ("notes.txt", false, 2210) }) Local.Add((n, dir, s, d = d.AddHours(-7.3))); w._ritems = new(); foreach (var (n, dir, s) in new[] { (T("백업", "Backup"), true, 0L), (T("영화", "Movies"), true, 0), (T("사진", "Photos"), true, 0), ("archive-2026.tar.gz", false, 734003200), ("readme.md", false, 1820) }) w._ritems.Add(new RItem { Name = n, IsDir = dir, Size = s, MTime = d = d.AddHours(-9.1) }); w._s = Session.Demo(Sites.All[0], null); w._rdir = "/family";
            Jobs.Add(new TJob { Up = true, Local = "/home/user/Documents/" + T("발표 자료.odp", "Slides.odp"), Remote = "/family/" + T("발표 자료.odp", "Slides.odp"), Size = 8812034, Done = 5400000, Speed = 2411724, State = TState.Running }); Jobs.Add(new TJob { Local = "/home/user/Documents/archive-2026.tar.gz", Remote = "/family/archive-2026.tar.gz", Size = 734003200, State = TState.Queued }); Jobs.Add(new TJob { Up = true, Local = "/home/user/Documents/notes.txt", Remote = "/family/notes.txt", Size = 2210, Done = 2210, State = TState.Done });
            var x = Hub.Open("SFTP", new IPEndPoint(IPAddress.Parse("192.168.0.31"), 50222), () => { }); x.User = "family"; x.Down = 48234496; x.Up = 1204; lock (Hub.Events) { Hub.Events.Clear(); foreach (var (h, p, n, t) in new[] { (9.1, "SFTP", "family", "로그인"), (9.2, "SFTP", "family", "다운로드 /" + T("사진", "Photos") + "/IMG_2041.jpg"), (9.4, "Web", "guest", "로그인") }) Hub.Events.Add(new Hub.Ev { At = DateTime.Today.AddHours(h), Proto = p, User = n, Remote = "192.168.0.31", Text = t }); }
#endif
        }
    }
}
