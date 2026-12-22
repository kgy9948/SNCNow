// ClientNow 부팅 애니메이션 장면 (NowKit/Boot/gen_boot.py 가 만든 파일. 고치려면 거기서)
internal static class BootScene
{
    public static readonly int Light = 0x38BBFF, Dark = 0x1173D0, Ms = 980;
    public static readonly string[] Parts =
    {
        "S|M41,35h26a4,4 0 0,1 4,4v18a4,4 0 0,1 -4,4h-26a4,4 0 0,1 -4,-4v-18a4,4 0 0,1 4,-4z|p 54 61;sy 160 480 0 1 b",
        "S|M30,70H78|p 54 70;sx 70 330 0 1",
        "S|M54,41v8|y 460 720 -24 0 b;a 460 540 0 1;y 740 800 0 3;y 800 900 0 -3 io",
        "F|M54,56l-7,-7h14z|y 460 720 -24 0 b;a 460 540 0 1;y 740 800 0 3;y 800 900 0 -3 io",
        "W|720",
    };
}
