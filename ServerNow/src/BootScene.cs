// ServerNow 부팅 애니메이션 장면 (NowKit/Boot/gen_boot.py 가 만든 파일. 고치려면 거기서)
internal static class BootScene
{
    public static readonly int Light = 0x6F83B8, Dark = 0x2F3E6E, Ms = 980;
    public static readonly string[] Parts =
    {
        "S|M38,33h32a5,5 0 0,1 5,5v8a5,5 0 0,1 -5,5h-32a5,5 0 0,1 -5,-5v-8a5,5 0 0,1 5,-5z|x 60 420 -62 0",
        "S|M38,57h32a5,5 0 0,1 5,5v8a5,5 0 0,1 -5,5h-32a5,5 0 0,1 -5,-5v-8a5,5 0 0,1 5,-5z|x 160 520 62 0",
        "S|M41,42h10|x 60 420 -62 0;a 480 560 0 1",
        "S|M41,66h10|x 160 520 62 0;a 580 660 0 1",
        "F|M61.2,42a3.8,3.8 0 1,0 7.6,0a3.8,3.8 0 1,0 -7.6,0z|p 65 42;s 640 780 0 1 b;a 780 830 1 0.3;a 830 890 1 3.3333",
        "W|700",
    };
}
