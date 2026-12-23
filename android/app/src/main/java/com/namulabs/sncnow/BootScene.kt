// SNCNow 부팅 애니메이션 장면 (NowKit/Boot/gen_boot.py 가 만든 파일. 고치려면 거기서)
package com.namulabs.sncnow

internal object BootScene {
    const val LIGHT = 0xFF539FDB.toInt()
    const val DARK = 0xFF20589F.toInt()
    const val MS = 980f
    val PARTS = arrayOf(
        "S|M38,32h32a5,5 0 0,1 5,5v8a5,5 0 0,1 -5,5h-32a5,5 0 0,1 -5,-5v-8a5,5 0 0,1 5,-5z|x 60 420 -62 0;y 430 500 0 3;y 500 640 0 -3 b",
        "S|M41,41h10|x 60 420 -62 0;a 420 500 0 1;y 430 500 0 3;y 500 640 0 -3 b",
        "S|M42,76V60M35.5,66.5L42,60l6.5,6.5|x 120 460 62 0;y 430 500 0 -3;y 500 640 0 3 b;y 660 740 0 -5;y 740 880 0 5 io",
        "S|M66,60V76M59.5,69.5L66,76l6.5,-6.5|x 120 460 62 0;y 430 500 0 -3;y 500 640 0 3 b;y 660 740 0 5;y 740 880 0 -5 io",
        "F|M61.2,41a3.8,3.8 0 1,0 7.6,0a3.8,3.8 0 1,0 -7.6,0z|p 65 41;y 430 500 0 3;y 500 640 0 -3 b;s 560 720 0 1 b",
        "W|460",
    )
}
