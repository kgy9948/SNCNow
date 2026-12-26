// 공유 폴더의 리눅스 쪽: 권한 · 링크 · 이름의 대소문자 · 휴지통. 규칙은 ../src/Server/Vfs.cs 와 같음
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Text;
using NowKit;

namespace NowNet
{
    public sealed partial class Vfs
    {
        /// <summary>공유 폴더 밖을 가리키는 링크도 열기 (기본 꺼짐: 켜면 접속한 사람이 그 링크가 가리키는 곳까지 봄)</summary>
        public static bool LinksOut { get => Kit.GetBool("share.links", false); set => Kit.Set("share.links", value); }
        public const string AsideExt = ".syncpier~";

        /// <summary>링크를 모두 따라간 자리가 공유 폴더 안인지. 아직 없는 것은 있는 데까지로 봄</summary>
        static bool Inside(string root, string local)
        {
            if (LinksOut) return true; string top = Nix.RealPath(root) ?? root, p = local; while (Nix.Stat(p) == null) { if (p.Length <= root.Length) return true; p = Path.GetDirectoryName(p); }
            string real = Nix.RealPath(p); return real != null && (real == top || real.StartsWith(top == "/" ? "/" : top + "/", StringComparison.Ordinal));   // 끊긴 링크(null)로는 쓰지 않음: 가리키는 자리에 파일이 생김
        }
        static DateTime Utc(long ns) => ns == 0 ? DateTime.UnixEpoch : DateTime.UnixEpoch.AddTicks(ns / 100);
        static VEntry Entry(string path, string name, VPath p)
        {
            if (Nix.Stat(path, true) is not { } s || !s.IsDir && !s.IsReg) return null; bool lk = p != null && !p.CanWrite;
            return new VEntry { Name = name, IsDir = s.IsDir, Size = s.IsReg ? s.Size : 0, MTime = Utc(s.Mns), ATime = Utc(s.Ans), CTime = Utc(s.Bns != 0 ? s.Bns : s.Cns), Mode = s.Mode & 0x1FF, Locked = lk, Link = Nix.Stat(path) is { IsLink: true } && path != p?.Mount.Path, ReadOnly = lk || (s.Mode & 0x92) == 0 };
        }
        List<VEntry> Items(VPath p)
        {
            if (Nix.Stat(p.Local, true) is not { } d) throw new VfsException(VErr.NoSuchFile, "Not a directory"); if (!d.IsDir) throw new VfsException(VErr.NotDir, "Not a directory"); bool hide = Labs.On("hidehidden"); var r = new List<VEntry>(); string root = Nix.NoSlash(Path.GetFullPath(p.Mount.Path)), b = p.Local == "/" ? "/" : p.Local + "/";
            try { foreach (var f in Directory.EnumerateFileSystemEntries(p.Local, "*", new EnumerationOptions { AttributesToSkip = 0, IgnoreInaccessible = false })) { string n = Path.GetFileName(f); if (hide && n[0] == '.' || n.EndsWith(AsideExt) || n.Contains('\\')) continue; if (Nix.Stat(b + n) is { IsLink: true } && (!Inside(root, b + n) || Loop(p.Local, b + n))) continue; if (Entry(b + n, n, p) is { } e) r.Add(e); } }
            catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { throw VfsException.From(ex); } return r;
        }

        /// <summary>자기를 품은 폴더를 가리키는 링크: 통째로 받는 쪽이 끝없이 돌게 되므로 보이지 않음</summary>
        static bool Loop(string dir, string link) => Nix.RealPath(link) is { } t && Nix.RealPath(dir) is { } d && (d == t || d.StartsWith(t == "/" ? "/" : t + "/", StringComparison.Ordinal));
        /// <summary>링크가 가리키는 자리를 공유 폴더 안의 경로로</summary>
        public string LinkText(VPath p) { if (p.IsRoot || Nix.Stat(p.Local) is not { IsLink: true } || Nix.RealPath(p.Local) is not { } t) return null; string top = Nix.RealPath(p.Mount.Path) ?? p.Mount.Path, pre = Single ? "" : "/" + p.Mount.Name; return t == top ? pre + "/" : t.StartsWith(top + "/") ? pre + t.Substring(top.Length) : null; }
        /// <summary>링크로 들어간 폴더 안은 지우지 않음: 링크를 폴더로 아는 프로그램이 링크를 지우려다 가리키는 폴더를 비우지 않게 (진짜 자리에서는 지울 수 있음)</summary>
        static void NotThroughLink(VPath p) { if (LinksOut) return; string root = Nix.NoSlash(Path.GetFullPath(p.Mount.Path)); for (string d = Path.GetDirectoryName(p.Local); d != null && d.Length > root.Length; d = Path.GetDirectoryName(d)) if (Nix.Stat(d) is { IsLink: true }) throw new VfsException(VErr.Denied, "Inside a link: delete it in its real folder"); }

        static string Cut(string n, int max) { while (Encoding.UTF8.GetByteCount(n) > max) n = n.Substring(0, n.Length - 1); return n; }
        static string Free(string path) { string dir = Path.GetDirectoryName(path), n = Path.GetFileName(path); int dot = n.LastIndexOf('.'); if (dot <= 0) dot = n.Length; for (int i = 2; ; i++) { string q = Path.Combine(dir, Cut(n.Substring(0, dot), 200) + " (" + i + ")" + n.Substring(dot)); if (Nix.Stat(q) == null) return q; } }

        /// <summary>쓰기로 열기. 있던 파일을 비우고 새로 쓰는 것이면, 다 받을 때까지 앞의 파일을 옆에 두었다가 끝나면 지우고, 끊기면 휴지통에 남김</summary>
        FileStream Guarded(VPath p, FileMode mode, bool read)
        {
            var old = Nix.Stat(p.Local, true); if (old is { IsReg: false }) throw new VfsException(VErr.Denied, "Not a regular file"); LimitedFileStream Open(string at, FileMode m) => new(this, at, m, read ? FileAccess.ReadWrite : FileAccess.Write, FileShare.ReadWrite | FileShare.Delete, 1) { Virtual = p.Virtual };
            try
            {
                if (mode is not (FileMode.Create or FileMode.Truncate) || old is not { Size: > 0 } o) return Open(p.Local, mode); string real = Nix.RealPath(p.Local) ?? p.Local, aside = Path.Combine(Path.GetDirectoryName(real), "." + Cut(Path.GetFileName(real), 200) + "." + Guid.NewGuid().ToString("N").Substring(0, 6) + AsideExt); bool moved = o.Links == 1; LimitedFileStream f;
                if (!Nix.CanWrite(Path.GetDirectoryName(real))) return Open(real, mode);   // 폴더에 새 파일을 둘 수 없음: 전처럼 그 자리에서
                if (moved) { using (Open(real, FileMode.Open)) { } Nix.Rename(real, aside); try { f = Open(real, FileMode.CreateNew); } catch { Nix.RenameNew(aside, real); throw; } try { File.SetUnixFileMode(f.SafeFileHandle, (UnixFileMode)(o.Mode & 0x1FF)); } catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { } if (o.Uid != Nix.Stat(real)?.Uid || o.Gid != Nix.Stat(real)?.Gid) Nix.Chown(real, o.Uid, o.Gid); }
                else { File.Copy(real, aside); f = Open(real, FileMode.Create); }
                string user = UserName; f.Closed = done => { try { if (done) { File.Delete(aside); return; } string keep = Free(real); Nix.RenameNew(aside, keep); bool bin = Hub.Config.Recycle && Bin.Recycle(new[] { keep }).Count == 0; Hub.Event("", user, "", (bin ? "올리기가 끊겨 앞의 파일을 휴지통에 남김: " : "올리기가 끊겨 앞의 파일을 옆에 남김: ") + Path.GetFileName(keep)); } catch (Exception ex) { Kit.Log("앞의 파일 정리 실패: " + aside + " — " + ex.Message); } }; return f;
            }
            catch (VfsException) { throw; } catch (Exception ex) { throw VfsException.From(ex); }
        }
        static void Remove(VPath p) { if (Hub.Config.Recycle && Recycle.Send(p.Local)) return; File.Delete(p.Local); }

        /// <summary>이름 바꾸기 · 옮기기. 덮어쓰기는 한순간에 바꿔 끼움 (편집기 · sshfs 가 저장하는 방식)</summary>
        static void Move(VPath from, VPath to, bool overwrite)
        {
            if (Nix.Stat(from.Local) is not { } s) throw new VfsException(VErr.NoSuchFile, "No such file"); if (from.Local == to.Local) return; try
            {
                if (Nix.Stat(to.Local) is { } t)
                {
                    if (t.Ino == s.Ino && t.Dev == s.Dev) { if (string.Equals(from.Local, to.Local, StringComparison.OrdinalIgnoreCase) && t.Links == 1 | s.IsDir) Nix.Rename(from.Local, to.Local); else if (overwrite) File.Delete(from.Local); else throw new VfsException(VErr.Exists, "Already exists"); return; }
                    if (!overwrite || s.IsDir || t.IsDir) throw new VfsException(VErr.Exists, "Already exists");
                }
                try { if (overwrite && !s.IsDir) Nix.Rename(from.Local, to.Local); else if (!Nix.RenameNew(from.Local, to.Local)) throw new VfsException(VErr.Exists, "Already exists"); }
                catch (IOException ex) when ((ex.HResult & 0xFFFF) == 18)
                {
                    if (s.IsDir) throw new VfsException(VErr.Failure, "Cannot move a directory to another disk"); string tmp = Path.Combine(Path.GetDirectoryName(to.Local), "." + Guid.NewGuid().ToString("N").Substring(0, 8) + AsideExt);
                    try { File.Copy(from.Local, tmp); if (overwrite) Nix.Rename(tmp, to.Local); else if (!Nix.RenameNew(tmp, to.Local)) throw new VfsException(VErr.Exists, "Already exists"); } catch { File.Delete(tmp); throw; } File.Delete(from.Local);
                }
            }
            catch (VfsException) { throw; } catch (Exception ex) { throw VfsException.From(ex); }
        }
        /// <summary>권한 (rwx 만: setuid 같은 것은 받지 않음)</summary>
        public void SetMode(VPath p, uint mode) { NeedWrite(p); try { uint now = Nix.Stat(p.Local, true)?.Mode ?? 0; File.SetUnixFileMode(p.Local, (UnixFileMode)(now & 0xE00 | mode & 0x1FF)); } catch (Exception ex) { throw VfsException.From(ex); } }
    }
}
