// 가상 파일 시스템: 사용자마다 허용된 폴더(마운트)만 보이게 가둠 (SFTP · SCP · FTP · WebDAV · NOW 공통)
// 마운트가 하나면 그 폴더가 "/" 이고, 여럿이면 "/" 아래에 마운트 이름들이 폴더처럼 보임
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
#if LINUX
using NowKit;
#endif

namespace NowNet
{
    public sealed class Mount
    {
        public string Name, Path;
        public bool Write;
        public Mount Clone() => new Mount { Name = Name, Path = Path, Write = Write };
    }

    public enum VErr { NoSuchFile = 2, Denied = 3, Failure = 4, Exists = 11, NotEmpty = 18, NotDir = 19, IsDir = 24 }

    public sealed class VfsException : Exception
    {
        public readonly VErr Code;
        public VfsException(VErr c, string m) : base(m) { Code = c; }
        public static VfsException From(Exception ex)
        {
            switch (ex)
            {
                case VfsException v: return v;
                case FileNotFoundException _: case DirectoryNotFoundException _: return new VfsException(VErr.NoSuchFile, "No such file");
                case UnauthorizedAccessException _: return new VfsException(VErr.Denied, "Permission denied");
#if LINUX
                case IOException io when (io.HResult & 0xFFFF) == 17: return new VfsException(VErr.Exists, "Already exists");
                case IOException io when (io.HResult & 0xFFFF) == 39: return new VfsException(VErr.NotEmpty, "Directory not empty");
                case IOException io when (io.HResult & 0xFFFF) is 28 or 122: return new VfsException(VErr.Failure, "No space left on device");
#endif
                case IOException io when (io.HResult & 0xFFFF) == 80 || (io.HResult & 0xFFFF) == 183: return new VfsException(VErr.Exists, "Already exists");
                case IOException io when (io.HResult & 0xFFFF) == 145: return new VfsException(VErr.NotEmpty, "Directory not empty");
                case IOException io when (io.HResult & 0xFFFF) == 32 || (io.HResult & 0xFFFF) == 33: return new VfsException(VErr.Denied, "File is in use");
                default: return new VfsException(VErr.Failure, ex.Message);
            }
        }
    }

    public sealed class VEntry
    {
        public string Name;
        public bool IsDir, ReadOnly;
        public long Size;
        public DateTime MTime, ATime, CTime;   // UTC
        /// <summary>리눅스: 실제 권한 (0 = 모름) · 읽기 전용으로 내준 폴더</summary>
        public uint Mode; public bool Locked, Link;
    }

    /// <summary>가상 경로를 해석한 결과</summary>
    public sealed class VPath
    {
        public string Virtual;      // 정규화된 가상 경로 ("/" 로 시작, 끝 "/" 없음, 루트는 "/")
        public Mount Mount;         // null 이면 가상 루트 (마운트 목록)
        public string Local;        // 실제 경로 (가상 루트면 null)
        public bool IsRoot => Mount == null;
        public bool IsMountRoot;    // 마운트 폴더 자체 (지우기 · 이름 바꾸기 금지)
        public bool CanWrite => Mount != null && Mount.Write;
        public string Name => Virtual == "/" ? "/" : Virtual.Substring(Virtual.LastIndexOf('/') + 1);
    }

    public sealed partial class Vfs
    {
        public readonly List<Mount> Mounts;
        public Vfs(IEnumerable<Mount> m) { Mounts = m.Where(x => !string.IsNullOrEmpty(x.Path)).ToList(); }
        /// <summary>속도 제한: 이 연결(세션)의 버킷 · 사용자 이름</summary>
        public string UserName;
        public readonly Bucket UpBucket = new Bucket(), DownBucket = new Bucket();
        bool Single => Mounts.Count == 1;

#if !LINUX
        static readonly HashSet<string> Reserved = new HashSet<string>(StringComparer.OrdinalIgnoreCase)
        { "CON", "PRN", "AUX", "NUL", "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9", "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9", "CONIN$", "CONOUT$" };
        static readonly char[] Bad = { '\\', ':', '*', '?', '"', '<', '>', '|', '\0' };
#endif

        /// <summary>"a/../b//c/." → "/b/c" (루트 위로는 못 올라감)</summary>
        public static string Normalize(string p, string cwd = "/")
        {
            p = (p ?? "").Replace('\\', '/');
            if (!p.StartsWith("/")) p = (cwd ?? "/").TrimEnd('/') + "/" + p;
            var st = new List<string>();
            foreach (var s in p.Split('/'))
            {
                if (s == "" || s == ".") continue;
                if (s == "..") { if (st.Count > 0) st.RemoveAt(st.Count - 1); continue; }
                st.Add(s);
            }
            return "/" + string.Join("/", st);
        }

        public static string Join(string dir, string name) => dir == "/" ? "/" + name : dir + "/" + name;
        public static string Parent(string v) { int i = v.LastIndexOf('/'); return i <= 0 ? "/" : v.Substring(0, i); }

        public VPath Resolve(string path, string cwd = "/")
        {
            var v = Normalize(path, cwd);
            var segs = v == "/" ? new string[0] : v.Substring(1).Split('/');
#if LINUX
            if (v.IndexOf('\0') >= 0) throw new VfsException(VErr.Denied, "Invalid character in name");
#else
            foreach (var s in segs)
            {
                if (s.IndexOfAny(Bad) >= 0 || s.Any(c => c < 32)) throw new VfsException(VErr.Denied, "Invalid character in name: " + s);
                var bare = s.Split('.')[0].TrimEnd(' ');
                if (Reserved.Contains(bare)) throw new VfsException(VErr.Denied, "Reserved name: " + s);
            }
#endif
            if (Mounts.Count == 0) throw new VfsException(VErr.Denied, "No shared folders");
            Mount m; int skip;
            if (Single) { m = Mounts[0]; skip = 0; }
            else
            {
                if (segs.Length == 0) return new VPath { Virtual = "/" };
                m = Mounts.FirstOrDefault(x => string.Equals(x.Name, segs[0], StringComparison.OrdinalIgnoreCase));
                if (m == null) throw new VfsException(VErr.NoSuchFile, "No such path: " + v);
                skip = 1;
            }
#if LINUX
            var root = Nix.NoSlash(Path.GetFullPath(m.Path));
            string local = segs.Length > skip ? (root == "/" ? "" : root) + "/" + string.Join("/", segs.Skip(skip)) : root;
            if (!Inside(root, local)) throw new VfsException(VErr.Denied, "Link leads outside of the shared folder");
#else
            var root = Path.GetFullPath(m.Path).TrimEnd('\\');
            if (root.Length == 2 && root[1] == ':') root += "\\"; // "D:" → "D:\"
            string local = segs.Length > skip ? Path.GetFullPath(Path.Combine(root, string.Join("\\", segs.Skip(skip)))) : root;
            var rootSep = root.EndsWith("\\") ? root : root + "\\";
            if (!local.Equals(root, StringComparison.OrdinalIgnoreCase) && !local.StartsWith(rootSep, StringComparison.OrdinalIgnoreCase))
                throw new VfsException(VErr.Denied, "Outside of the shared folders");
#endif
            return new VPath { Virtual = v, Mount = m, Local = local, IsMountRoot = segs.Length == skip };
        }

        /// <summary>이름의 대소문자를 가리지 않는 Windows 와 가리는 리눅스</summary>
#if LINUX
        internal const StringComparison PathCmp = StringComparison.Ordinal;
#else
        internal const StringComparison PathCmp = StringComparison.OrdinalIgnoreCase;
#endif
        /// <summary>디스크의 같은 파일 · 폴더인가 (대소문자만 다른 이름도)</summary>
        public bool Same(VPath a, VPath b)
        {
            if (a.IsRoot || b.IsRoot) return a.IsRoot && b.IsRoot; if (string.Equals(a.Local, b.Local, PathCmp)) return true;
#if LINUX
            return Nix.Stat(a.Local) is { } x && Nix.Stat(b.Local) is { } y && x.Ino == y.Ino && x.Dev == y.Dev && (x.IsDir || string.Equals(a.Local, b.Local, StringComparison.OrdinalIgnoreCase));   // 대소문자를 가리지 않는 디스크. 하드 링크는 서로 다른 파일로 침
#else
            return false;
#endif
        }
        /// <summary>a 가 폴더 b 안에 있나</summary>
        public bool Within(VPath a, VPath b) => !a.IsRoot && (b.IsRoot || a.Local.StartsWith(b.Local.TrimEnd(Path.DirectorySeparatorChar) + Path.DirectorySeparatorChar, PathCmp));

        /// <summary>올리기가 끝까지 됨: 덮어쓰기 전의 파일을 이제 치워도 됨</summary>
        public static void Finish(FileStream f) { if (f is LimitedFileStream l) l.Complete = true; }

        // ───────── 조회 ─────────
        public VEntry Stat(VPath p)
        {
            if (p.IsRoot) return new VEntry { Name = "/", IsDir = true, ReadOnly = true, MTime = DateTime.UtcNow, ATime = DateTime.UtcNow, CTime = DateTime.UtcNow };
#if LINUX
            return Entry(p.Local, p.IsMountRoot && !Single ? p.Mount.Name : Path.GetFileName(p.Local), p);
#else
            try
            {
                var d = new DirectoryInfo(p.Local);
                if (d.Exists) return FromFs(d, p.IsMountRoot && !Single ? p.Mount.Name : d.Name, p);
                var f = new FileInfo(p.Local);
                if (f.Exists) return FromFs(f, f.Name, p);
                return null;
            }
            catch (Exception ex) { throw VfsException.From(ex); }
#endif
        }

#if !LINUX
        static VEntry FromFs(FileSystemInfo i, string name, VPath p)
        {
            var e = new VEntry { Name = name, IsDir = i is DirectoryInfo, MTime = i.LastWriteTimeUtc, ATime = i.LastAccessTimeUtc, CTime = i.CreationTimeUtc };
            if (i is FileInfo f) { e.Size = f.Length; e.ReadOnly = f.IsReadOnly; }
            if (p != null && !p.CanWrite) e.ReadOnly = true;
            return e;
        }
#endif

        public IEnumerable<VEntry> List(VPath p)
        {
            if (p.IsRoot)
            {
                foreach (var m in Mounts)
                {
                    DateTime t = DateTime.UtcNow;
                    try { t = Directory.GetLastWriteTimeUtc(m.Path); } catch { }
                    yield return new VEntry { Name = m.Name, IsDir = true, ReadOnly = !m.Write, MTime = t, ATime = t, CTime = t };
                }
                yield break;
            }
#if LINUX
            foreach (var e in Items(p)) yield return e;
#else
            DirectoryInfo d;
            IEnumerable<FileSystemInfo> items;
            try
            {
                d = new DirectoryInfo(p.Local);
                if (!d.Exists) throw new VfsException(File.Exists(p.Local) ? VErr.NotDir : VErr.NoSuchFile, "Not a directory");
                items = d.EnumerateFileSystemInfos();
            }
            catch (Exception ex) { throw VfsException.From(ex); }
            var en = items.GetEnumerator();
            bool hide = Labs.On("hidehidden");
            while (true)
            {
                VEntry e = null;
                try
                {
                    if (!en.MoveNext()) break;
                    var i = en.Current;
                    if (i.Name.EndsWith(Keep.Ext)) continue;   // 덮어쓰는 동안 옆에 둔 앞의 파일
                    if ((i.Attributes & FileAttributes.Hidden) != 0 && (i.Attributes & FileAttributes.System) != 0) continue;  // $RECYCLE.BIN 등
                    if (hide && ((i.Attributes & FileAttributes.Hidden) != 0 || i.Name.StartsWith("."))) continue;   // 실험실: 숨김 파일 감추기
                    e = FromFs(i, i.Name, p);
                }
                catch (UnauthorizedAccessException) { continue; }
                catch (IOException) { continue; }
                yield return e;
            }
#endif
        }

        // ───────── 쓰기 ─────────
        void NeedWrite(VPath p, bool allowMountRoot = false)
        {
            if (p.IsRoot) throw new VfsException(VErr.Denied, "The root is read-only");
            if (!p.CanWrite) throw new VfsException(VErr.Denied, "Read-only folder");
            if (p.IsMountRoot && !allowMountRoot) throw new VfsException(VErr.Denied, "A shared folder itself cannot be changed");
        }

        public FileStream OpenRead(VPath p)
        {
            if (p.IsRoot || Directory.Exists(p.Local)) throw new VfsException(VErr.IsDir, "Is a directory");
#if LINUX
            if (Nix.Stat(p.Local, true) is { IsReg: false }) throw new VfsException(VErr.Denied, "Not a regular file");   // 파이프 · 장치를 열면 멈춤
#endif
            try { return new LimitedFileStream(this, p.Local, FileMode.Open, FileAccess.Read, FileShare.ReadWrite | FileShare.Delete, 1, FileOptions.SequentialScan); }
            catch (Exception ex) { throw VfsException.From(ex); }
        }

        public FileStream OpenWrite(VPath p, FileMode mode, bool read = false)
        {
            NeedWrite(p);
            if (Directory.Exists(p.Local)) throw new VfsException(VErr.IsDir, "Is a directory");
#if LINUX
            return Guarded(p, mode, read);
#else
            LimitedFileStream Open(string at, FileMode m) => new LimitedFileStream(this, at, m, read ? FileAccess.ReadWrite : FileAccess.Write, FileShare.ReadWrite | FileShare.Delete, 1) { Virtual = p.Virtual };
            try
            {
                var i = new FileInfo(p.Local); bool there = i.Exists && i.Length > 0;
                if (there && (mode == FileMode.Create || mode == FileMode.Truncate)) return Keep.Over(i.FullName, UserName, Open);   // 다 받을 때까지 앞의 파일을 지킴
                return there && mode != FileMode.CreateNew ? Keep.Again(i.FullName, () => Open(p.Local, mode)) : Open(p.Local, mode);
            }
            catch (VfsException) { throw; }
            catch (Exception ex) { throw VfsException.From(ex); }
#endif
        }

        public void Mkdir(VPath p)
        {
            NeedWrite(p);
            if (Directory.Exists(p.Local) || File.Exists(p.Local)) throw new VfsException(VErr.Exists, "Already exists");
            try { Directory.CreateDirectory(p.Local); } catch (Exception ex) { throw VfsException.From(ex); }
        }

        public void Rmdir(VPath p, bool recursive = false)
        {
            NeedWrite(p);
            if (!Directory.Exists(p.Local)) throw new VfsException(File.Exists(p.Local) ? VErr.NotDir : VErr.NoSuchFile, "Not a directory");
            // 빈 폴더는 그냥 지우고, 안에 든 것과 함께 지울 때만 휴지통으로 (설정 › 보안 › 휴지통)
#if LINUX
            NotThroughLink(p); if (Nix.Stat(p.Local) is { IsLink: true }) { try { Remove(p); } catch (Exception ex) { throw VfsException.From(ex); } return; }   // 링크는 링크만
#endif
            if (recursive && Hub.Config.Recycle && Directory.EnumerateFileSystemEntries(p.Local).Any() && Recycle.Send(p.Local)) return;
            try { Directory.Delete(p.Local, recursive); } catch (Exception ex) { throw VfsException.From(ex); }
        }

        public void Delete(VPath p)
        {
            NeedWrite(p);
#if LINUX
            if (Nix.Stat(p.Local) is { IsDir: true }) throw new VfsException(VErr.IsDir, "Is a directory"); if (Nix.Stat(p.Local) == null) throw new VfsException(VErr.NoSuchFile, "No such file"); NotThroughLink(p); try { Remove(p); } catch (Exception ex) { throw VfsException.From(ex); }
#else
            if (!File.Exists(p.Local)) throw new VfsException(VErr.NoSuchFile, "No such file");
            try
            {
                var a = File.GetAttributes(p.Local);
                if ((a & FileAttributes.ReadOnly) != 0) File.SetAttributes(p.Local, a & ~FileAttributes.ReadOnly);
                if (Hub.Config.Recycle && Recycle.Send(p.Local)) return;
                File.Delete(p.Local);
            }
            catch (Exception ex) { throw VfsException.From(ex); }
#endif
        }

        /// <summary>덮일 파일 · 폴더를 잠깐 옆으로 (Keep.Hold)</summary>
        internal Keep.Hold Hold(VPath p) { NeedWrite(p); try { return new Keep.Hold(p.Local); } catch (Exception ex) { throw VfsException.From(ex); } }

        /// <summary>같은 마운트 안에서만 (다른 마운트로는 복사 후 삭제)</summary>
        public void Rename(VPath from, VPath to, bool overwrite)
        {
            NeedWrite(from); NeedWrite(to);
#if LINUX
            Move(from, to, overwrite);
#else
            bool isDir = Directory.Exists(from.Local);
            if (!isDir && !File.Exists(from.Local)) throw new VfsException(VErr.NoSuchFile, "No such file");
            bool sameName = string.Equals(from.Local, to.Local, StringComparison.OrdinalIgnoreCase);
            if (!sameName && (Directory.Exists(to.Local) || File.Exists(to.Local)))
            {
                if (!overwrite || isDir || Directory.Exists(to.Local)) throw new VfsException(VErr.Exists, "Already exists");
                if ((File.GetAttributes(to.Local) & FileAttributes.ReadOnly) != 0) File.SetAttributes(to.Local, File.GetAttributes(to.Local) & ~FileAttributes.ReadOnly);
                // 옮기기가 안 되면 있던 파일이 그대로 돌아옴
                try { using (var h = new Keep.Hold(to.Local)) { MoveFile(from, to); h.Commit(); } } catch (Exception ex) { throw VfsException.From(ex); }
                return;
            }
            try
            {
                if (from.Mount != to.Mount && !string.Equals(Path.GetPathRoot(from.Local), Path.GetPathRoot(to.Local), StringComparison.OrdinalIgnoreCase))
                {
                    if (isDir) throw new VfsException(VErr.Failure, "Cannot move a directory to another drive");
                    MoveFile(from, to);
                }
                else if (isDir) Directory.Move(from.Local, to.Local);
                else File.Move(from.Local, to.Local);
            }
            catch (Exception ex) { throw VfsException.From(ex); }
#endif
        }

#if !LINUX
        /// <summary>파일 하나를 새 이름으로 (다른 드라이브면 다 복사된 뒤에 원본을 지움)</summary>
        static void MoveFile(VPath from, VPath to)
        {
            if (string.Equals(Path.GetPathRoot(from.Local), Path.GetPathRoot(to.Local), StringComparison.OrdinalIgnoreCase)) { File.Move(from.Local, to.Local); return; }
            try { File.Copy(from.Local, to.Local, false); } catch { try { File.Delete(to.Local); } catch { } throw; }
            File.Delete(from.Local);
        }
#endif

        public void SetTimes(VPath p, DateTime? mtimeUtc, DateTime? atimeUtc)
        {
            NeedWrite(p, true);
            try
            {
                if (Directory.Exists(p.Local))
                {
                    if (mtimeUtc.HasValue) Directory.SetLastWriteTimeUtc(p.Local, mtimeUtc.Value);
                    if (atimeUtc.HasValue) Directory.SetLastAccessTimeUtc(p.Local, atimeUtc.Value);
                }
                else
                {
                    if (mtimeUtc.HasValue) File.SetLastWriteTimeUtc(p.Local, mtimeUtc.Value);
                    if (atimeUtc.HasValue) File.SetLastAccessTimeUtc(p.Local, atimeUtc.Value);
                }
            }
            catch (Exception ex) { throw VfsException.From(ex); }
        }

        public void SetReadOnly(VPath p, bool ro)
        {
            NeedWrite(p, true);
            try
            {
                if (!File.Exists(p.Local)) return;
#if LINUX
                SetMode(p, (Nix.Stat(p.Local, true)?.Mode ?? 0x1A4) & 0x1FF & ~0x92u | (ro ? 0u : 0x80u));
#else
                var a = File.GetAttributes(p.Local);
                File.SetAttributes(p.Local, ro ? a | FileAttributes.ReadOnly : a & ~FileAttributes.ReadOnly);
#endif
            }
            catch (Exception ex) { throw VfsException.From(ex); }
        }

        public void Truncate(VPath p, long size)
        {
            using (var f = OpenWrite(p, FileMode.Open)) { f.SetLength(size); Finish(f); }
        }

        /// <summary>디스크 남은 공간 (가상 루트면 첫 마운트 기준)</summary>
        public (long total, long free) Space(VPath p)
        {
            try
            {
#if LINUX
                var d = new DriveInfo(p.Local ?? Mounts[0].Path);
#else
                var d = new DriveInfo(Path.GetPathRoot(p.Local ?? Mounts[0].Path));
#endif

                return (d.TotalSize, d.AvailableFreeSpace);
            }
            catch { return (0, 0); }
        }
    }
}
