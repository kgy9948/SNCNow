// FTPS · WebDAV(HTTPS) · ClientNow 연결용 자체 서명 인증서 (처음 한 번 만들고 DPAPI 로 감싸 보관)
using System;
using System.IO;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;
using NowKit;

namespace NowNet
{
    public static class Cert
    {
        static X509Certificate2 _c;
        static string FilePath => Path.Combine(Kit.DataDir, "server-cert.pfx.dpapi");

        /// <summary>로그인 전에는 사용자 열쇠 저장소를 열 수 없음 → PC 저장소에 임시로 올림 (끝나면 지워짐)</summary>
        internal static bool MachineKeys;
        static X509KeyStorageFlags Flags => X509KeyStorageFlags.Exportable | (MachineKeys ? X509KeyStorageFlags.MachineKeySet : 0);
        /// <summary>파일이 바뀌었을 때 (가져오기) 다시 읽게</summary>
        public static void Forget() { lock (typeof(Cert)) _c = null; }
        public static X509Certificate2 Get()
        {
            lock (typeof(Cert))
            {
                if (_c != null) return _c;
                try
                {
                    if (File.Exists(FilePath))
                    {
                        var raw = ProtectedData.Unprotect(File.ReadAllBytes(FilePath), null, DataProtectionScope.LocalMachine);
                        _c = new X509Certificate2(raw, (string)null, Flags);
                        if (_c.NotAfter > DateTime.Now.AddDays(30)) return _c;
                    }
                }
                catch (Exception ex) { Kit.Log("인증서 읽기 실패 → 새로 만듦: " + ex.Message); }
                _c = Create();
                return _c;
            }
        }

        static X509Certificate2 Create()
        {
            using (var rsa = RSA.Create(2048))
            {
                var name = Environment.MachineName;
                var req = new CertificateRequest("CN=" + name + ", O=SNCNow", rsa, HashAlgorithmName.SHA256, RSASignaturePadding.Pkcs1);
                var san = new SubjectAlternativeNameBuilder();
                san.AddDnsName(name); san.AddDnsName("localhost");
                foreach (var ip in Net.LocalIPs()) try { san.AddIpAddress(System.Net.IPAddress.Parse(ip)); } catch { }
                req.CertificateExtensions.Add(san.Build());
                req.CertificateExtensions.Add(new X509KeyUsageExtension(X509KeyUsageFlags.DigitalSignature | X509KeyUsageFlags.KeyEncipherment, false));
                req.CertificateExtensions.Add(new X509EnhancedKeyUsageExtension(new OidCollection { new Oid("1.3.6.1.5.5.7.3.1") }, false));
                using (var c = req.CreateSelfSigned(DateTimeOffset.Now.AddDays(-1), DateTimeOffset.Now.AddYears(10)))
                {
                    var pfx = c.Export(X509ContentType.Pfx);
                    Directory.CreateDirectory(Path.GetDirectoryName(FilePath));
                    File.WriteAllBytes(FilePath, ProtectedData.Protect(pfx, null, DataProtectionScope.LocalMachine));
                    return new X509Certificate2(pfx, (string)null, Flags);
                }
            }
        }

        public static string Fingerprint(X509Certificate c)
        {
            using (var s = SHA256.Create()) return BitConverter.ToString(s.ComputeHash(c.GetRawCertData())).Replace("-", ":");
        }
        public static string Fingerprint() => Fingerprint(Get());
    }
}
