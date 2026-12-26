// 수신 소켓 · 주소 · 오류 메시지 도우미
using System;
using System.Collections.Generic;
using System.Linq;
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;

namespace NowNet
{
    public interface IListener
    {
        string Name { get; }
        int Port { get; }
        string Error { get; }
        bool Running { get; }
        bool Start(int port);
        void Stop();
    }

    public static class Net
    {
        /// <summary>환경 변수 SNCNOW_BIND=127.0.0.1 이면 이 PC 안에서만 받음 (시험용: 방화벽 창이 뜨지 않고 밖에서 보이지 않음)</summary>
        public static readonly bool LoopbackOnly = Environment.GetEnvironmentVariable("SNCNOW_BIND") == "127.0.0.1";

        /// <summary>IPv4 + IPv6 둘 다 받는 수신 소켓 (loop = 이 PC 안에서만)</summary>
        public static TcpListener Listen(int port, bool loop = false)
        {
            TcpListener l;
            if (loop || LoopbackOnly) l = new TcpListener(IPAddress.Loopback, port);
            else try
            {
                l = new TcpListener(IPAddress.IPv6Any, port);
                l.Server.DualMode = true;
            }
            catch { l = new TcpListener(IPAddress.Any, port); }
            l.Server.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.ExclusiveAddressUse, true);
            l.Start(64);
            return l;
        }

        public static string Friendly(Exception ex, int port)
        {
            if (ex is SocketException se)
            {
                if (se.SocketErrorCode == SocketError.AddressAlreadyInUse) return "포트 " + port + " 을(를) 다른 프로그램이 사용 중";
                if (se.SocketErrorCode == SocketError.AccessDenied) return "포트 " + port + " 사용 권한 없음 (관리자 권한 또는 예약된 포트)";
            }
            return ex.Message;
        }

        public static IPAddress Clean(IPAddress ip) => ip != null && ip.IsIPv4MappedToIPv6 ? ip.MapToIPv4() : ip;

        public static string LocalName() => Environment.MachineName;

        /// <summary>이 PC 의 LAN IPv4 주소 (가상 어댑터 · 루프백 제외, 게이트웨이 있는 것 먼저)</summary>
        public static List<string> LocalIPs()
        {
            var r = new List<(string ip, bool gw)>();
            try
            {
                foreach (var ni in NetworkInterface.GetAllNetworkInterfaces())
                {
                    if (ni.OperationalStatus != OperationalStatus.Up || ni.NetworkInterfaceType == NetworkInterfaceType.Loopback) continue;
                    var d = (ni.Description + " " + ni.Name).ToLowerInvariant();
                    if (d.Contains("virtual") || d.Contains("vmware") || d.Contains("hyper-v") || d.Contains("vethernet") || d.Contains("wsl") || d.Contains("tap-") || d.Contains("bluetooth") || d.Contains("docker") || d.Contains("virbr") || d.Contains("veth") || d.Contains("br-")) continue;
                    var p = ni.GetIPProperties();
                    bool gw = p.GatewayAddresses.Any(g => g.Address.AddressFamily == AddressFamily.InterNetwork && !g.Address.Equals(IPAddress.Any));
                    foreach (var a in p.UnicastAddresses)
                        if (a.Address.AddressFamily == AddressFamily.InterNetwork && !IPAddress.IsLoopback(a.Address) && !a.Address.ToString().StartsWith("169.254."))
                            r.Add((a.Address.ToString(), gw));
                }
            }
            catch { }
            return r.OrderByDescending(x => x.gw).Select(x => x.ip).Distinct().ToList();
        }
    }
}
