package com.namulabs.sncnow.client

import com.namulabs.sncnow.Card
import com.namulabs.sncnow.LocalPal
import com.namulabs.sncnow.Ui
import com.namulabs.sncnow.t
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

/** 열린 서버 하나 (둘러보기용 연결 — 전송은 대기열이 연결을 따로 엶) */
class Browser(val site: Site) {
    private var remote: Remote? = null
    private val mutex = Mutex()
    var path by mutableStateOf("/")
    var items by mutableStateOf<List<RItem>>(emptyList())
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    val selected = mutableStateListOf<String>()
    var sort by mutableStateOf(Store.get("sort", "name"))
    var desc by mutableStateOf(Store.get("desc") == "1")

    /** 처음 연결 + 시작 폴더 목록. 실패하면 오류 글 */
    suspend fun start(): String? {
        return try {
            val home = use { it.home }
            val start = if (site.proto == "smb" || site.proto == "dav" || site.proto == "davs") home
                        else if (site.path.isNotBlank()) RPath.norm(if (site.path.startsWith("/")) site.path else RPath.join(home, site.path)) else home
            val list = use { it.list(start) }
            path = start; items = list; null
        } catch (e: Exception) { close(); Remotes.friendly(e) }
    }

    suspend fun <T> use(block: (Remote) -> T): T = mutex.withLock {
        withContext(Dispatchers.IO) {
            var r = remote?.takeIf { it.alive } ?: Remotes.connect(site).also { remote = it }
            try { block(r) } catch (e: RemoteException) {
                if (r.alive && !site.local) throw e   // '이 휴대폰' 은 서버 설정이 바뀌었을 수 있어 한 번 다시 이어 봄
                // 끊겼으면 한 번 다시 연결
                try { r.close() } catch (_: Exception) {}
                r = Remotes.connect(site).also { remote = it }
                block(r)
            }
        }
    }

    suspend fun open(p: String) {
        loading = true; error = null
        try {
            val list = use { it.list(p) }
            path = p; items = list; selected.clear()
        } catch (e: Exception) { error = Remotes.friendly(e) }
        loading = false
    }
    suspend fun refresh() = open(path)

    fun sorted(): List<RItem> {
        val cmp: Comparator<RItem> = when (sort) {
            "date" -> compareBy { it.mtime }
            "size" -> compareBy { it.size }
            else -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        }
        val c = if (desc) cmp.reversed() else cmp
        return items.sortedWith(compareBy<RItem> { !it.isDir }.then(c))
    }

    fun close() {
        val r = remote; remote = null
        if (r != null) Thread { try { r.close() } catch (_: Exception) {} }.start()
    }
}

private val kinds = mapOf(
    "image" to listOf("jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "bmp", "svg", "raw", "dng", "tif", "tiff"),
    "video" to listOf("mp4", "mkv", "mov", "avi", "webm", "m4v", "wmv", "flv", "ts"),
    "audio" to listOf("mp3", "flac", "wav", "m4a", "aac", "ogg", "opus", "wma"),
    "archive" to listOf("zip", "7z", "rar", "tar", "gz", "bz2", "xz", "zst", "tgz"),
    "doc" to listOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "hwp", "hwpx", "odt", "ods"),
    "text" to listOf("txt", "md", "log", "csv", "json", "xml", "yml", "yaml", "ini", "cfg", "conf"),
    "code" to listOf("kt", "java", "cs", "c", "cpp", "h", "py", "js", "ts", "html", "css", "sh", "go", "rs", "php", "rb"),
    "apk" to listOf("apk", "exe", "msi", "dmg", "deb", "rpm", "appx"),
)
private fun kindOf(name: String): String { val e = name.substringAfterLast('.', "").lowercase(); return kinds.entries.firstOrNull { e in it.value }?.key ?: "file" }

@Composable
private fun itemIcon(it: RItem): Pair<ImageVector, Color> {
    val p = LocalPal.current
    if (it.isDir) return Icons.Outlined.Folder to p.accent
    return when (kindOf(it.name)) {
        "image" -> Icons.Outlined.Image to Color(0xFF3FB27F)
        "video" -> Icons.Outlined.Movie to Color(0xFFE0645C)
        "audio" -> Icons.Outlined.MusicNote to Color(0xFFB07CF0)
        "archive" -> Icons.Outlined.FolderZip to Color(0xFFE0A030)
        "doc" -> Icons.Outlined.Description to Color(0xFF4F8DF0)
        "text" -> Icons.Outlined.Article to p.sub
        "code" -> Icons.Outlined.Code to Color(0xFF2EB8B0)
        "apk" -> Icons.Outlined.Android to Color(0xFF7CB342)
        else -> Icons.Outlined.InsertDriveFile to p.sub
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun BrowserScreen(b: Browser) {
    val p = LocalPal.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val perms = rememberTransferPermissions()
    var sortMenu by remember { mutableStateOf(false) }
    var addMenu by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf<Triple<String, String, (String) -> Unit>?>(null) }   // (제목, 처음 값, 확인)
    var confirmDelete by remember { mutableStateOf<List<RItem>?>(null) }
    var downloadAsk by remember { mutableStateOf<List<RItem>?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var openJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var itemMenu by remember { mutableStateOf<RItem?>(null) }
    val selecting = b.selected.isNotEmpty()
    // 이 폴더에 올리기가 끝나면 목록을 새로 (고르는 중이면 그대로 둠)
    val uploaded = Transfers.jobs.count { it.up && it.state == JState.DONE && it.site.id == b.site.id && RPath.parent(it.remote) == b.path }
    var seen by remember(b, b.path) { mutableIntStateOf(uploaded) }
    LaunchedEffect(uploaded) { if (uploaded > seen && b.selected.isEmpty() && !b.loading) b.refresh(); seen = uploaded }
    val list = b.sorted()

    fun act(label: String, f: (Remote) -> Unit) {
        busy = label
        scope.launch {
            try { b.use(f) } catch (e: Exception) { Ui.toast = Remotes.friendly(e) }
            busy = null; b.refresh()
        }
    }

    val upFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            uris.forEach { try { ctx.contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {} }
            val dir = b.path
            perms(false) { Transfers.uploadFiles(b.site, dir, uris.map { Src.of(ctx, it) }); Ui.toast = t("${uris.size}개를 전송 대기열에 넣었습니다.", "Queued ${uris.size} file(s).") }
        }
    }
    val upFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
            val d = DocumentFile.fromTreeUri(ctx, uri)
            val dir = b.path
            if (d != null) perms(false) { Transfers.uploadFolder(b.site, dir, d); Ui.toast = t("폴더 '${d.name}' 를 전송 대기열에 넣었습니다.", "Queued folder '${d.name}'.") }
        }
    }
    val pickTarget = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } catch (_: Exception) {}
            Store.saveDownloadTree(uri.toString())
        }
    }

    fun startDownload(sel: List<RItem>) {
        val dir = b.path
        perms(Store.downloadTree.isEmpty()) {
            Transfers.download(b.site, dir, sel, Locals.downloadRoot(ctx))
            b.selected.clear()
            Ui.toast = t("${sel.size}개를 받기 시작했습니다 → ", "Downloading ${sel.size} item(s) → ") + Locals.label(ctx)
        }
    }

    /** 캐시에 받아서 다른 앱으로 열기 · 공유 */
    fun openFile(it: RItem, share: Boolean) {
        busy = t("받는 중… ", "Downloading… ") + it.name
        openJob = scope.launch {
            try {
                val dir = File(ctx.cacheDir, "open").apply { deleteRecursively(); mkdirs() }
                val f = File(dir, it.name)
                val src = RPath.join(b.path, it.name)
                b.use { r -> f.outputStream().use { o -> r.download(src, o, 0) { true } } }
                val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
                val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(it.name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"
                val i = if (share) Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
                        else Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                ctx.startActivity(Intent.createChooser(i, if (share) t("공유", "Share") else t("열기", "Open with")).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { Ui.toast = Remotes.friendly(e) }
            finally { busy = null; openJob = null }
        }
    }

    BackHandler {
        when {
            selecting -> b.selected.clear()
            b.path != "/" && b.path != b.site.path.ifBlank { "/" } && b.path.trimEnd('/') != "" -> scope.launch { b.open(RPath.parent(b.path)) }
            else -> { Sessions.leave() }
        }
    }

    Column(Modifier.fillMaxSize()) {
        // ── 위 막대 ──
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (selecting) {
                IconButton({ b.selected.clear() }) { Icon(Icons.Outlined.Close, t("선택 해제", "Clear selection")) }
                Text(t("${b.selected.size}개 선택", "${b.selected.size} selected"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = p.text, modifier = Modifier.weight(1f))
                IconButton({ b.selected.clear(); b.selected.addAll(list.map { it.name }) }) { Icon(Icons.Outlined.SelectAll, t("모두 선택", "Select all")) }
                IconButton({ downloadAsk = list.filter { it.name in b.selected } }) { Icon(Icons.Outlined.Download, t("받기", "Download")) }
                if (b.selected.size == 1) IconButton({ val n = b.selected[0]; input = Triple(t("이름 바꾸기", "Rename"), n) { nn -> act(t("이름 바꾸는 중…", "Renaming…")) { it.rename(RPath.join(b.path, n), RPath.join(b.path, nn)) } } }) {
                    Icon(Icons.Outlined.DriveFileRenameOutline, t("이름 바꾸기", "Rename"))
                }
                IconButton({ confirmDelete = list.filter { it.name in b.selected } }) { Icon(Icons.Outlined.Delete, t("삭제", "Delete"), tint = p.bad) }
            } else {
                IconButton({ Sessions.leave() }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, t("연결 끊기", "Disconnect")) }
                Column(Modifier.weight(1f)) {
                    Text(b.site.title(), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (b.site.local) t("이 휴대폰이 공유 중인 폴더", "The folder this phone shares") else Site.short(b.site.proto) + " · " + b.site.host, fontSize = 12.sp, color = p.sub, maxLines = 1)
                }
                Box {
                    IconButton({ sortMenu = true }) { Icon(Icons.AutoMirrored.Outlined.Sort, t("정렬", "Sort")) }
                    DropdownMenu(sortMenu, { sortMenu = false }) {
                        listOf("name" to t("이름", "Name"), "date" to t("날짜", "Date"), "size" to t("크기", "Size")).forEach { (k, l) ->
                            DropdownMenuItem(text = { Text(l + if (b.sort == k) (if (b.desc) "  ↓" else "  ↑") else "") }, onClick = {
                                if (b.sort == k) b.desc = !b.desc else { b.sort = k; b.desc = k != "name" }
                                Store.put("sort", b.sort); Store.put("desc", if (b.desc) "1" else "0"); sortMenu = false
                            })
                        }
                    }
                }
                Box {
                    IconButton({ addMenu = true }) { Icon(Icons.Outlined.AddCircleOutline, t("추가", "Add")) }
                    DropdownMenu(addMenu, { addMenu = false }) {
                        DropdownMenuItem(text = { Text(t("파일 올리기", "Upload files")) }, leadingIcon = { Icon(Icons.Outlined.UploadFile, null) }, onClick = { addMenu = false; upFiles.launch(arrayOf("*/*")) })
                        DropdownMenuItem(text = { Text(t("폴더 올리기", "Upload folder")) }, leadingIcon = { Icon(Icons.Outlined.DriveFolderUpload, null) }, onClick = { addMenu = false; upFolder.launch(null) })
                        DropdownMenuItem(text = { Text(t("새 폴더", "New folder")) }, leadingIcon = { Icon(Icons.Outlined.CreateNewFolder, null) }, onClick = {
                            addMenu = false
                            input = Triple(t("새 폴더", "New folder"), "") { n -> act(t("만드는 중…", "Creating…")) { it.mkdir(RPath.join(b.path, n)) } }
                        })
                    }
                }
            }
        }
        // ── 경로 ──
        val segs = b.path.trim('/').split('/').filter { it.isNotEmpty() }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState(), reverseScrolling = true).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            AssistChip({ scope.launch { b.open("/") } }, label = { Text("/") }, leadingIcon = { Icon(Icons.Outlined.Home, null, Modifier.size(16.dp)) })
            segs.forEachIndexed { i, s ->
                Icon(Icons.Outlined.ChevronRight, null, tint = p.sub, modifier = Modifier.size(18.dp))
                val target = "/" + segs.take(i + 1).joinToString("/")
                AssistChip({ scope.launch { b.open(target) } }, label = { Text(s, maxLines = 1) }, border = if (i == segs.size - 1) AssistChipDefaults.assistChipBorder(true, borderColor = p.accent) else AssistChipDefaults.assistChipBorder(true))
            }
        }
        if (busy != null) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            LinearProgressIndicator(Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Text(busy!!, fontSize = 12.sp, color = p.sub, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp))
            openJob?.let { j -> TextButton({ j.cancel(); b.close() }) { Text(t("취소", "Cancel")) } }
        }
        b.error?.let { e -> Text(e, color = p.bad, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }

        PullToRefreshBox(b.loading, { scope.launch { b.refresh() } }, Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                if (list.isEmpty() && !b.loading) item {
                    Text(t("빈 폴더입니다. 오른쪽 위 ⊕ 로 파일을 올릴 수 있습니다.", "Empty folder. Use ⊕ at the top right to upload."), color = p.sub, modifier = Modifier.padding(24.dp))
                }
                items(list, key = { it.name }) { it ->
                    val sel = it.name in b.selected
                    val (ic, tint) = itemIcon(it)
                    Row(
                        Modifier.fillMaxWidth().background(if (sel) p.accent.copy(alpha = 0.14f) else Color.Transparent)
                            .combinedClickable(
                                onClick = {
                                    when {
                                        selecting -> if (sel) b.selected.remove(it.name) else b.selected.add(it.name)
                                        it.isDir -> scope.launch { b.open(RPath.join(b.path, it.name)) }
                                        else -> itemMenu = it
                                    }
                                },
                                onLongClick = { if (sel) b.selected.remove(it.name) else b.selected.add(it.name) })
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        if (selecting) Checkbox(sel, { c -> if (c) b.selected.add(it.name) else b.selected.remove(it.name) }, Modifier.size(24.dp))
                        Icon(ic, null, tint = tint, modifier = Modifier.size(30.dp))
                        Column(Modifier.weight(1f)) {
                            Text(it.name, color = p.text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val meta = listOfNotNull(if (it.isDir) null else fmtSize(it.size), if (it.mtime > 0) DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it.mtime)) else null)
                            if (meta.isNotEmpty()) Text(meta.joinToString(" · "), color = p.sub, fontSize = 12.sp)
                        }
                        if (!selecting) Box {
                            IconButton({ itemMenu = it }, Modifier.size(36.dp)) { Icon(Icons.Outlined.MoreVert, null, tint = p.sub) }
                            DropdownMenu(itemMenu == it, { itemMenu = null }) {
                                if (!it.isDir) {
                                    DropdownMenuItem(text = { Text(t("열기", "Open")) }, leadingIcon = { Icon(Icons.Outlined.OpenInNew, null) }, onClick = { itemMenu = null; openFile(it, false) })
                                    DropdownMenuItem(text = { Text(t("공유", "Share")) }, leadingIcon = { Icon(Icons.Outlined.Share, null) }, onClick = { itemMenu = null; openFile(it, true) })
                                }
                                DropdownMenuItem(text = { Text(t("받기", "Download")) }, leadingIcon = { Icon(Icons.Outlined.Download, null) }, onClick = { itemMenu = null; downloadAsk = listOf(it) })
                                DropdownMenuItem(text = { Text(t("이름 바꾸기", "Rename")) }, leadingIcon = { Icon(Icons.Outlined.DriveFileRenameOutline, null) }, onClick = {
                                    itemMenu = null
                                    input = Triple(t("이름 바꾸기", "Rename"), it.name) { nn -> act(t("이름 바꾸는 중…", "Renaming…")) { r -> r.rename(RPath.join(b.path, it.name), RPath.join(b.path, nn)) } }
                                })
                                DropdownMenuItem(text = { Text(t("선택", "Select")) }, leadingIcon = { Icon(Icons.Outlined.CheckCircleOutline, null) }, onClick = { itemMenu = null; b.selected.add(it.name) })
                                DropdownMenuItem(text = { Text(t("삭제", "Delete"), color = p.bad) }, leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = p.bad) }, onClick = { itemMenu = null; confirmDelete = listOf(it) })
                            }
                        }
                    }
                }
            }
        }
    }

    input?.let { (title, init, ok) ->
        var v by remember(input) { mutableStateOf(init) }
        val bad = v.isBlank() || v.contains('/') || v == "." || v == ".."
        AlertDialog(onDismissRequest = { input = null }, title = { Text(title) },
            text = { OutlinedTextField(v, { v = it }, singleLine = true, isError = v.isNotEmpty() && bad) },
            confirmButton = { TextButton({ val n = v.trim(); input = null; if (n != init) ok(n) }, enabled = !bad) { Text(t("확인", "OK")) } },
            dismissButton = { TextButton({ input = null }) { Text(t("취소", "Cancel")) } })
    }
    confirmDelete?.let { del ->
        AlertDialog(onDismissRequest = { confirmDelete = null },
            title = { Text(t("삭제할까요?", "Delete?")) },
            text = {
                Text((if (del.size == 1) "'${del[0].name}'" else t("${del.size}개 항목", "${del.size} items")) +
                    t(" 을(를) 서버에서 지웁니다. 되돌릴 수 없습니다.", " will be deleted from the server. This cannot be undone.") +
                    (if (del.any { it.isDir }) t("\n폴더는 안의 내용까지 모두 지웁니다.", "\nFolders are deleted with everything inside.") else ""))
            },
            confirmButton = { TextButton({
                confirmDelete = null; b.selected.clear()
                act(t("지우는 중…", "Deleting…")) { r -> del.forEach { r.delete(RPath.join(b.path, it.name), it.isDir) } }
            }) { Text(t("삭제", "Delete"), color = p.bad) } },
            dismissButton = { TextButton({ confirmDelete = null }) { Text(t("취소", "Cancel")) } })
    }
    downloadAsk?.let { sel ->
        AlertDialog(onDismissRequest = { downloadAsk = null },
            title = { Text(t("받기", "Download")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text((if (sel.size == 1) sel[0].name else t("${sel.size}개 항목", "${sel.size} items")), fontWeight = FontWeight.Bold)
                    Text(t("받을 곳: ", "Save to: ") + Locals.label(ctx), color = p.sub)
                    TextButton({ pickTarget.launch(null) }, contentPadding = PaddingValues(0.dp)) { Text(t("다른 폴더 고르기 (기억함)", "Choose another folder (remembered)")) }
                }
            },
            confirmButton = { TextButton({ downloadAsk = null; startDownload(sel) }) { Text(t("받기", "Download")) } },
            dismissButton = { TextButton({ downloadAsk = null }) { Text(t("취소", "Cancel")) } })
    }
}

// ═══════════ 전송 ═══════════
@Composable
fun TransfersScreen() {
    val p = LocalPal.current
    val jobs = Transfers.jobs
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t("동시 ${Store.parallel}개 · 앱을 닫아도 계속됩니다", "${Store.parallel} at a time · continues in the background"), color = p.sub, fontSize = 13.sp, modifier = Modifier.weight(1f))
                if (jobs.any { it.finished && it.state != JState.FAILED }) TextButton({ Transfers.clearFinished() }) { Text(t("끝난 것 지우기", "Clear done")) }
                if (Transfers.activeCount > 0) TextButton({ Transfers.cancelAll() }) { Text(t("모두 취소", "Cancel all"), color = p.bad) }
            }
        }
        if (jobs.isEmpty()) item {
            Card {
                Text(t("전송이 없습니다", "No transfers"), fontWeight = FontWeight.Bold, color = p.text)
                Text(t("서버 폴더에서 파일을 길게 눌러 고른 뒤 받거나, ⊕ 로 올리세요.", "In a server folder, long-press to select and download, or upload with ⊕."), color = p.sub, fontSize = 14.sp)
            }
        }
        items(jobs.toList().asReversed(), key = { it.id }) { j -> JobRow(j) }
    }
}

@Composable
private fun JobRow(j: Job) {
    val p = LocalPal.current
    Card {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(if (j.folder) Icons.Outlined.Folder else if (j.up) Icons.Outlined.Upload else Icons.Outlined.Download, null,
                tint = when (j.state) { JState.FAILED -> p.bad; JState.DONE -> p.good; else -> p.accent }, modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f)) {
                Text(j.name, color = p.text, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text((if (j.up) "→ " else "← ") + j.site.title() + " " + j.remote, color = p.sub, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            when (j.state) {
                JState.QUEUED, JState.RUNNING -> IconButton({ Transfers.cancel(j) }, Modifier.size(36.dp)) { Icon(Icons.Outlined.Close, t("취소", "Cancel"), tint = p.sub) }
                JState.FAILED, JState.CANCELLED -> IconButton({ Transfers.retry(j) }, Modifier.size(36.dp)) { Icon(Icons.Outlined.Refresh, t("다시 시도", "Retry"), tint = p.accent) }
                else -> {}
            }
        }
        if (j.state == JState.RUNNING && !j.folder) {
            if (j.size > 0) LinearProgressIndicator(progress = { (j.done.toFloat() / j.size).coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
            else LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        val status = when (j.state) {
            JState.QUEUED -> t("기다리는 중", "Queued")
            JState.RUNNING -> j.note ?: if (j.folder) t("폴더 살펴보는 중…", "Scanning…") else
                fmtSize(j.done) + " / " + fmtSize(j.size) + (if (j.speed > 0) " · " + fmtSize(j.speed) + "/s · " + t("남은 시간 ", "") + fmtTime(j.eta) + t("", " left") else "")
            JState.DONE -> t("완료", "Done") + (if (j.folder) j.note?.let { " · $it" } ?: "" else " · " + fmtSize(j.size))
            JState.SKIPPED -> t("건너뜀", "Skipped") + (j.note?.let { " · $it" } ?: "")
            JState.CANCELLED -> t("취소됨", "Cancelled")
            JState.FAILED -> t("실패: ", "Failed: ") + (j.error ?: "?")
        }
        Text(status, fontSize = 13.sp, color = if (j.state == JState.FAILED) p.bad else p.sub)
    }
}
