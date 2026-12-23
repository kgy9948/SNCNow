// 브라우저로 열었을 때의 파일 목록 페이지 (라이트 · 다크는 prefers-color-scheme, 한국어 · 영어는 Accept-Language)
package com.namulabs.sncnow.server

import com.namulabs.sncnow.t
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object Web {
    private val dateFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault())

    fun page(v: String, dir: File, acc: Access, lang: String, free: Long): String {
        val ko = lang == "ko"
        fun L(k: String, e: String) = if (ko) k else e
        fun h(s: String) = HttpBits.xml(s)
        val items = (dir.listFiles() ?: emptyArray()).filter { Hub.vfs?.inside(it) == true }
            .sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase() }))
        val sb = StringBuilder(8192)
        sb.append("<!doctype html><html lang=\"").append(lang).append("\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
        sb.append("<title>").append(h(if (v == "/") Hub.deviceName else v.substringAfterLast('/'))).append(" · SNCNow</title><style>")
        sb.append(
            ":root{color-scheme:light dark;--bg:#F5F6FA;--card:#fff;--ln:#E3E5EC;--fg:#15171C;--mu:#6A6F7E;--ac:#2F7BD0;--bad:#D64545}" +
            "@media(prefers-color-scheme:dark){:root{--bg:#111215;--card:#1B1C21;--ln:#2E3038;--fg:#ECECF1;--mu:#9A9CAA;--ac:#5FA3EA;--bad:#FF6B6B}}" +
            "*{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--fg);font:15px/1.5 system-ui,-apple-system,'Segoe UI','Noto Sans KR',sans-serif}" +
            "main{max-width:960px;margin:0 auto;padding:20px 14px 60px}header{display:flex;align-items:center;gap:12px;margin-bottom:12px}" +
            ".logo{width:36px;height:36px;border-radius:10px;background:linear-gradient(135deg,#539FDB,#20589F);flex:none}" +
            "h1{font-size:19px;margin:0}.sub{color:var(--mu);font-size:13px}.crumb{margin:6px 0 14px;word-break:break-all}.crumb a{color:var(--ac);text-decoration:none}" +
            ".bar{display:flex;flex-wrap:wrap;gap:8px;margin-bottom:12px}button,.btn{font:inherit;border:1px solid var(--ln);background:var(--card);color:var(--fg);border-radius:11px;padding:7px 14px;cursor:pointer;text-decoration:none;display:inline-block}" +
            "button.pri{background:var(--ac);border-color:var(--ac);color:#fff}button:disabled{opacity:.5}" +
            ".card{background:var(--card);border:1px solid var(--ln);border-radius:16px;overflow:hidden}table{width:100%;border-collapse:collapse}" +
            "td{padding:10px 12px;border-bottom:1px solid var(--ln);vertical-align:middle}tr:last-child td{border-bottom:0}" +
            "td.n a{color:var(--fg);text-decoration:none;word-break:break-all}td.n a:hover{color:var(--ac)}.d{font-weight:600}" +
            "td.s,td.t{color:var(--mu);white-space:nowrap;text-align:right;font-variant-numeric:tabular-nums;font-size:13px}td.a{white-space:nowrap;text-align:right}" +
            "td.a a,td.a button{font-size:13px;padding:3px 9px;margin-left:4px}td.a .del{color:var(--bad)}.empty{padding:28px;text-align:center;color:var(--mu)}" +
            "#drop{display:none;position:fixed;inset:0;background:rgba(47,123,208,.22);border:3px dashed var(--ac);z-index:9;align-items:center;justify-content:center;font-size:20px;font-weight:600}" +
            "#prog{display:none;margin-bottom:12px}#prog div{height:6px;border-radius:3px;background:var(--ln);overflow:hidden}#prog i{display:block;height:100%;width:0;background:var(--ac)}" +
            "#msg{color:var(--mu);font-size:13px;margin-top:4px}footer{color:var(--mu);font-size:12px;margin-top:16px;text-align:center}" +
            "@media(max-width:600px){td.t{display:none}}</style></head><body><main>")
        sb.append("<header><div class=\"logo\"></div><div><h1>").append(h(Hub.deviceName)).append("</h1><div class=\"sub\">SNCNow · ")
            .append(h(if (acc.guest) L("손님 · 읽기 전용", "Guest · read-only") else acc.user + " · " + if (acc.write) L("읽기 · 쓰기", "read-write") else L("읽기 전용", "read-only")))
            .append("</div></div></header>")
        // 경로
        sb.append("<div class=\"crumb\"><a href=\"/\">").append(L("공유 폴더", "Shared folder")).append("</a>")
        var acc2 = ""
        for (seg in v.split('/').filter { it.isNotEmpty() }) {
            acc2 += "/$seg"
            sb.append(" / <a href=\"").append(h(HttpBits.encodePath(acc2, true))).append("\">").append(h(seg)).append("</a>")
        }
        sb.append("</div><div class=\"bar\">")
        if (acc.write) {
            sb.append("<button class=\"pri\" onclick=\"document.getElementById('f').click()\">").append(L("올리기", "Upload")).append("</button>")
            sb.append("<input type=\"file\" id=\"f\" multiple hidden onchange=\"up(this.files)\">")
            sb.append("<button onclick=\"mk()\">").append(L("새 폴더", "New folder")).append("</button>")
        }
        sb.append("<a class=\"btn\" href=\"?zip\">").append(L("이 폴더를 ZIP 으로", "Download as ZIP")).append("</a>")
        if (acc.guest) sb.append("<a class=\"btn\" href=\"?login\">").append(L("로그인", "Sign in")).append("</a>")
        sb.append("</div><div id=\"prog\"><div><i></i></div><div id=\"msg\"></div></div><div class=\"card\"><table>")
        if (v != "/") sb.append("<tr><td class=\"n\" colspan=\"4\"><a class=\"d\" href=\"").append(h(HttpBits.encodePath(Vfs.parent(v), true))).append("\">↩ ..</a></td></tr>")
        val base = if (v == "/") "" else v
        for (f in items) {
            val dir = f.isDirectory
            val href = HttpBits.encodePath("$base/${f.name}", dir)
            sb.append("<tr><td class=\"n\"><a").append(if (dir) " class=\"d\"" else "").append(" href=\"").append(h(href)).append("\">")
                .append(if (dir) "📁 " else "").append(h(f.name)).append("</a></td>")
            sb.append("<td class=\"s\">").append(if (dir) "" else Hub.fmtSize(f.length())).append("</td>")
            sb.append("<td class=\"t\">").append(dateFmt.format(Instant.ofEpochMilli(f.lastModified()))).append("</td><td class=\"a\">")
            if (dir) sb.append("<a class=\"btn\" href=\"").append(h(href)).append("?zip\">ZIP</a>")
            else sb.append("<a class=\"btn\" href=\"").append(h(href)).append("?dl\">").append(L("받기", "Get")).append("</a>")
            if (acc.write && !Files.isSymbolicLink(f.toPath())) {
                sb.append("<button data-n=\"").append(h(f.name)).append("\" onclick=\"rn(this.dataset.n)\">").append(L("이름", "Rename")).append("</button>")
                sb.append("<button class=\"del\" data-n=\"").append(h(f.name)).append("\" onclick=\"del(this.dataset.n)\">").append(L("지우기", "Delete")).append("</button>")
            }
            sb.append("</td></tr>")
        }
        if (items.isEmpty()) sb.append("<tr><td class=\"empty\" colspan=\"4\">").append(L("비어 있는 폴더", "This folder is empty")).append("</td></tr>")
        sb.append("</table></div><footer>").append(L("남은 공간 ", "Free space ")).append(Hub.fmtSize(free))
            .append(" · SNCNow for Android · NAMU.LABS</footer></main>")
        if (acc.write) sb.append("<div id=\"drop\">").append(L("여기에 놓으면 올립니다", "Drop to upload")).append("</div>")
        sb.append("<script>const T={up:'").append(L("올리는 중", "Uploading")).append("',done:'").append(L("다 올렸습니다", "Upload complete"))
            .append("',fail:'").append(L("실패", "Failed")).append("',mk:'").append(L("새 폴더 이름", "New folder name"))
            .append("',del:'").append(L("지울까요? 되돌릴 수 없습니다.", "Delete? This cannot be undone."))
            .append("',rn:'").append(L("새 이름", "New name")).append("'};")
        sb.append(
            "const P=location.pathname;function act(q,d){return fetch(P+'?'+q,{method:'POST',headers:{'X-SNCNow':'1','Content-Type':'application/x-www-form-urlencoded'},body:new URLSearchParams(d)})" +
            ".then(r=>{if(!r.ok)return r.text().then(t=>{throw new Error(t)});location.reload()}).catch(e=>alert(T.fail+': '+e.message))}" +
            "function mk(){const n=prompt(T.mk);if(n)act('mkdir',{name:n})}function del(n){if(confirm(n+'\\n'+T.del))act('delete',{name:n})}" +
            "function rn(n){const t=prompt(T.rn,n);if(t&&t!==n)act('rename',{from:n,to:t})}" +
            "function up(files){if(!files||!files.length)return;const fd=new FormData();let tot=0;for(const f of files){fd.append('file',f,f.name);tot+=f.size}" +
            "const pg=document.getElementById('prog'),bar=pg.querySelector('i'),msg=document.getElementById('msg');pg.style.display='block';" +
            "const x=new XMLHttpRequest();x.open('POST',P+'?upload');x.setRequestHeader('X-SNCNow','1');" +
            "x.upload.onprogress=e=>{if(e.lengthComputable){const p=e.loaded/e.total*100;bar.style.width=p+'%';msg.textContent=T.up+' '+files.length+' · '+p.toFixed(0)+'%'}};" +
            "x.onload=()=>{if(x.status<300){msg.textContent=T.done;location.reload()}else msg.textContent=T.fail+': '+x.responseText};x.onerror=()=>msg.textContent=T.fail;x.send(fd)}" +
            "const dr=document.getElementById('drop');if(dr){let c=0;addEventListener('dragenter',e=>{e.preventDefault();c++;dr.style.display='flex'});" +
            "addEventListener('dragleave',e=>{if(--c<=0){c=0;dr.style.display='none'}});addEventListener('dragover',e=>e.preventDefault());" +
            "addEventListener('drop',e=>{e.preventDefault();c=0;dr.style.display='none';up(e.dataTransfer.files)})}</script></body></html>")
        return sb.toString()
    }
}
