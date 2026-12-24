package dev.yingzhou.app.themes

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import dev.yingzhou.app.ui.home.HomeLayoutSpec
import dev.yingzhou.app.ui.home.HomeThemeStore
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import dev.yingzhou.app.data.getStringSafe

/** Files are private immutable packages; importing never applies a theme. */
data class LibraryTheme(val key: String, val manifest: ThemeManifest, val folder: File)
data class ThemeLibraryState(val themes: List<LibraryTheme> = emptyList(), val active: String = "",
    val loaded: Boolean = false, val corruptCount: Int = 0)
class ThemeLibrary private constructor(context: Context) {
    private val retiredBuiltinIds = setOf("studio.mist", "studio.film", "studio.paper", "studio.tide",
        "studio.neon", "studio.grove", "studio.orbit", "studio.vinyl")
    // 内置只留这 7 套；八号放映厅及之后那批（橘园午后/环星漫游/纸鹤来信/逐浪蓝潮等）
    // 资产已删，但旧版已装进 filesDir/themes 的副本还在、会冒充"我的主题"，
    // 必须按名/id 清理落盘副本，用户自制主题（非 yingzhou.* 内置命名空间）不动。
    private val keptBuiltinIds = setOf("yingzhou.mist-white", "yingzhou.disc-shelf",
        "yingzhou.midnight", "yingzhou.celadon-study", "yingzhou.neon-market",
        "yingzhou.paper-cinema", "yingzhou.deepsea-radio",
        "yingzhou.crimson-premiere", "yingzhou.peach-mist")
    private val retiredBuiltinNames = setOf("八号放映厅", "橘园午后", "环星漫游", "纸鹤来信", "逐浪蓝潮")
    private fun isRetiredBuiltin(theme: LibraryTheme): Boolean =
        theme.manifest.id in retiredBuiltinIds || theme.manifest.name in retiredBuiltinNames ||
            (theme.manifest.id.startsWith("yingzhou.") && theme.manifest.id !in keptBuiltinIds)
    private val app = context.applicationContext
    private val folder = File(app.filesDir, "themes").apply { mkdirs() }
    private val prefs = app.getSharedPreferences("yingzhou_theme_library", Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutable = MutableStateFlow(ThemeLibraryState())
    val state: StateFlow<ThemeLibraryState> = mutable.asStateFlow()
    private val pending = File(folder, "pending.json")
    private val undo = File(folder, "undo.json")
    @Volatile private var initialized = CompletableDeferred<Unit>()
    init { scope.launch {
        try { mutex.withLock { recover() }; initialized.complete(Unit) }
        catch (e: CancellationException) { initialized.completeExceptionally(e); throw e }
        // Error（如损坏主题文件触发 OOM）也必须让启动门拿到失败并显示恢复页，
        // 否则 deferred 永不完成、启动页无限转圈，或异常直接崩掉进程。
        catch (e: Throwable) { initialized.completeExceptionally(e) }
    } }
    private fun snapshot(file: File): JSONObject? = if (file.isFile || File(file.path + ".bak").isFile)
        AtomicFile(file).openRead().bufferedReader(Charsets.UTF_8).use {
            val text = it.readText()
            check(text.length <= MAX_SNAPSHOT_CHARS) { "主题事务日志过大" }
            JSONObject(text)
        } else null
    private fun clear(file: File) { AtomicFile(file).delete(); check(!file.exists() && !File(file.path + ".bak").exists()) { "主题事务日志删除失败" } }
    private fun ready() { check(snapshot(pending) == null) { "上次主题恢复未完成，请重启后重试" } }
    private fun atomic(file: File, text: String) {
        val target = AtomicFile(file); var stream: FileOutputStream? = null
        try { stream = target.startWrite(); stream.write(text.toByteArray(Charsets.UTF_8)); target.finishWrite(stream) }
        catch (e: Exception) { stream?.let(target::failWrite); throw e }
        // Some Android versions only log rename failures from finishWrite.
        check(target.openRead().bufferedReader(Charsets.UTF_8).use { it.readText() } == text) { "主题文件保存失败" }
    }
    @Volatile private var corruptInstalled = 0
    private fun installed(): List<LibraryTheme> {
        var corrupt = 0
        val items = checkNotNull(folder.listFiles()) { "主题目录读取失败" }
            .filter { it.isDirectory && it.name.startsWith("theme-") }.mapNotNull { dir ->
                runCatching {
                    check(dir.canonicalFile == File(folder.canonicalFile, dir.name))
                    val manifestFile = File(dir, "theme.json")
                    check(manifestFile.length() in 1..MAX_MANIFEST_BYTES) { "主题清单大小异常" }
                    LibraryTheme(dir.name, ThemeManifest.parse(manifestFile.readBytes()), dir)
                }.onFailure { corrupt++ }.getOrNull()
            }.sortedBy { it.manifest.name }
        // 损坏的落盘主题不再静默消失：计数进状态，界面明说跳过了几个。
        corruptInstalled = corrupt
        return items
    }

    private fun active() = runCatching { prefs.getStringSafe("active", "") }.getOrNull().orEmpty()
    private fun publish(items: List<LibraryTheme>) {
        mutable.value = ThemeLibraryState(items, active().takeIf { key -> items.any { it.key == key } }.orEmpty(),
            true, corruptInstalled)
    }
    suspend fun awaitLoaded() { initialized.await() }
    suspend fun retryRecovery() = withContext(Dispatchers.IO) { mutex.withLock {
        recover(); initialized = CompletableDeferred<Unit>().apply { complete(Unit) }
    } }
    suspend fun importUri(uri: Uri): LibraryTheme = withContext(Dispatchers.IO) {
        awaitLoaded()
        val bytes = app.contentResolver.openInputStream(uri)?.use { ThemeArchive.bounded(it, ThemeArchive.MAX_PACKAGE) }
            ?: error("主题文件读取失败")
        importContents(ThemeArchive.read(bytes))
    }
    suspend fun importText(text: String): LibraryTheme = withContext(Dispatchers.IO) {
        awaitLoaded()
        val trimmed = text.trim()
        require(trimmed.isNotEmpty()) { "剪贴板是空的，先复制主题 JSON 再粘贴导入" }
        require(trimmed.length <= ThemeManifest.MAX_MANIFEST) { "粘贴内容超过 256 KiB，不像单个主题 JSON" }
        importContents(ThemeArchive.read(trimmed.toByteArray(Charsets.UTF_8)))
    }
    suspend fun importContents(contents: ThemeArchive.Contents): LibraryTheme = withContext(Dispatchers.IO) {
        awaitLoaded(); install(ThemeArchive.validate(contents), builtin = false)
    }
    private suspend fun install(checked: ThemeArchive.Contents, builtin: Boolean): LibraryTheme = mutex.withLock {
        ready(); currentCoroutineContext().ensureActive()
        // Check and publish under the same lock; explicit imports may share an ID.
        if (builtin) state.value.themes.firstOrNull { it.manifest.id == checked.manifest.id }?.let { existing ->
            // 内置主题升级原地刷新（key/active 不变）：旧逻辑同 id 直接返回落盘旧版，
            // 新版内置配色永远进不了已装机，改了资产等于没改。版本没变新才跳过，
            // 避免每次启动重写；用户自制主题走非 builtin 路径，不受影响。
            if (!isNewerThemeVersion(checked.manifest.version, existing.manifest.version))
                return@withLock existing
            checked.resources.forEach { (name, bytes) ->
                val file = File(existing.folder, name)
                check(file.parentFile == null || file.parentFile!!.isDirectory || file.parentFile!!.mkdirs())
                FileOutputStream(file).use { it.write(bytes); it.fd.sync() }
            }
            existing.folder.walkBottomUp().filter { it.isFile }.forEach { file ->
                val rel = file.relativeTo(existing.folder).path
                if (rel != "theme.json" && rel !in checked.resources.keys) file.delete()
            }
            atomic(File(existing.folder, "theme.json"), checked.manifest.original)
            val updated = existing.copy(manifest = checked.manifest)
            publish(state.value.themes.map { if (it.key == existing.key) updated else it }
                .sortedBy { it.manifest.name })
            return@withLock updated
        }
        val dir = File(folder, "import-${UUID.randomUUID()}"); check(dir.mkdirs()) { "主题目录创建失败" }
        try {
            checked.resources.forEach { (name, bytes) ->
                currentCoroutineContext().ensureActive()
                val file = File(dir, name); check(file.parentFile!!.isDirectory || file.parentFile!!.mkdirs())
                FileOutputStream(file).use { it.write(bytes); it.fd.sync() }
            }
            atomic(File(dir, "theme.json"), checked.manifest.original)
            currentCoroutineContext().ensureActive()
            val installed = File(folder, "theme-${UUID.randomUUID()}")
            check(dir.renameTo(installed)) { "主题安装失败" }
            val item = LibraryTheme(installed.name, checked.manifest, installed)
            publish((state.value.themes + item).sortedBy { it.manifest.name })
            item
        } catch (e: Exception) { dir.deleteRecursively(); throw e }
    }
    /** 返回未能载入的内置主题数（0=全部就绪），界面据此提示重试而非装作无事。 */
    suspend fun installBuiltins(): Int = withContext(Dispatchers.IO) {
        awaitLoaded()
        // Retired builtins: purge already-installed copies (assets 已删不等于
        // 手机上落盘副本消失）。当前套用的若是被删主题，一并恢复默认布局。
        mutex.withLock {
            val retired = state.value.themes.filter(::isRetiredBuiltin)
            if (retired.isNotEmpty()) {
                val activeRetired = retired.any { it.key == state.value.active || it.key == active() }
                retired.forEach { it.folder.deleteRecursively() }
                if (activeRetired) {
                    prefs.edit().putString("active", "").commit()
                    runCatching { HomeThemeStore.get(app).applyThemeDurably(HomeLayoutSpec()) }
                }
                publish(state.value.themes.filterNot { it in retired })
            }
        }
        // CI 解码后是 .yzpack；本地/未解码包里是 .yzpack.b64，两种都认，
        // 否则本地构建的主题库会空无一物。单个内置损坏不拖垮其余内置。
        var failed = 0
        for (name in app.assets.list("themes").orEmpty()
            .filter { it.endsWith(".yztheme") || it.endsWith(".yzpack") || it.endsWith(".yzpack.b64") }) {
            currentCoroutineContext().ensureActive()
            runCatching {
                val raw = app.assets.open("themes/$name").use {
                    ThemeArchive.bounded(it, ThemeArchive.MAX_PACKAGE * 2)
                }
                val bytes = if (name.endsWith(".b64"))
                    android.util.Base64.decode(raw, android.util.Base64.DEFAULT) else raw
                val contents = ThemeArchive.read(bytes)
                if (contents.manifest.id in keptBuiltinIds) install(contents, builtin = true)
            }.onFailure { if (it is CancellationException) throw it; failed++ }
        }
        failed
    }

    // v2 deliberately contains no appearance data or paths to personal files.
    private data class Selection(val key: String, val home: HomeLayoutSpec) {
        fun json(): JSONObject = JSONObject().put("schema", 2).put("active", key).put("home", home.toJson())
    }
    private fun selection(j: JSONObject, items: List<LibraryTheme>): Selection {
        check(j.optInt("schema", 2) == 2) { "不支持的主题恢复版本" }
        val key = j.getString("active")
        val home = checkNotNull(HomeLayoutSpec.parseOrNull(j.getString("home"))) { "首页布局记录损坏" }
        // 0.7 allowed deleting a package referenced by undo. Keep the layout, not a dangling key.
        return Selection(key.takeIf { items.any { item -> item.key == key } }.orEmpty(), home)
    }
    private fun save(next: Selection) {
        check(HomeThemeStore.get(app).applyThemeDurably(next.home)) { "首页布局保存失败" }
        check(prefs.edit().putString("active", next.key).commit()) { "首页主题记录保存失败" }
    }
    // An unreadable optional undo must not trap everyone behind the startup gate. Keep the
    // file intact for diagnosis; a real pending transaction, in contrast, must be recovered.
    private fun undoPoint(items: List<LibraryTheme>): Pair<JSONObject, Selection>? = try {
        snapshot(undo)?.let { it to selection(it, items) }
    } catch (_: org.json.JSONException) { null } catch (_: IllegalStateException) { null }

    private fun saveUndo(point: Selection?) {
        if (point == null) clear(undo) else atomic(undo, point.json().toString())
    }
    private fun rollback(before: Selection, previousUndo: Selection?) {
        save(before)
        saveUndo(previousUndo)
        clear(pending)
    }
    private fun recover() {
        val items = installed()
        val journal = snapshot(pending)
        if (journal != null && journal.has("schema")) {
            rollback(selection(journal, items), journal.optJSONObject("previousUndo")?.let { selection(it, items) })
        } else {
            val legacy = undoPoint(items)?.takeUnless { it.first.has("schema") }
            if (journal != null || legacy != null) {
                // An old pending record takes priority. Never replay legacy appearance from undoApply.
                val before = journal?.let { selection(it, items) }
                LegacyThemeMigration(app, items).migrate(active(), journal, legacy?.first)
                if (before != null) save(before)
                if (legacy != null) saveUndo(legacy.second.takeUnless { it == before })
                if (journal != null) clear(pending)
            }
        }
        publish(items)
    }

    private fun entry(key: String) = state.value.themes.firstOrNull { it.key == key } ?: error("主题文件已移除")

    suspend fun apply(key: String) = change { Selection(key, entry(key).manifest.home) }
    suspend fun deactivate() = change { Selection("", HomeLayoutSpec()) }
    suspend fun undoApply() = change(consumeUndo = true) { it ?: error("暂无可恢复的首页主题") }

    private suspend fun change(consumeUndo: Boolean = false, target: (Selection?) -> Selection) = withContext(Dispatchers.IO) {
        awaitLoaded(); mutex.withLock {
            ready()
            val items = state.value.themes
            val previous = undoPoint(items)?.second
            val next = target(previous)
            if (next.key.isNotEmpty()) {
                val item = entry(next.key)
                item.manifest.wallpaper?.let { check(File(item.folder, it).isFile) { "主题背景已丢失，请重新导入" } }
            }
            val before = Selection(state.value.active, HomeThemeStore.get(app).state.value)
            if (!consumeUndo && next == before) return@withLock
            currentCoroutineContext().ensureActive()
            withContext(NonCancellable) {
                // Deleting pending is the commit point, including for undo itself. A crash after
                // replacing undo must still be able to restore the *old* one-step undo slot.
                val journal = before.json()
                if (previous != null) journal.put("previousUndo", previous.json())
                atomic(pending, journal.toString())
                try {
                    save(next)
                    saveUndo(if (consumeUndo) null else before)
                    clear(pending)
                } catch (e: Exception) {
                    runCatching { rollback(before, previous) }.onFailure { e.addSuppressed(it) }
                    throw e
                }
                publish(items)
            }
        }
    }
    suspend fun remove(key: String) = withContext(Dispatchers.IO) { awaitLoaded(); mutex.withLock {
        ready()
        val item = state.value.themes.firstOrNull { it.key == key } ?: return@withLock
        check(state.value.active != key && active() != key) { "请先停用或切换首页主题，再删除该主题" }
        check(item.folder.canonicalFile == File(folder.canonicalFile, key))
        val discardUndo = undoPoint(state.value.themes)?.second?.key == key
        check(item.folder.deleteRecursively()) { "主题文件删除失败" }
        publish(state.value.themes - item)
        // 主题已删掉：撤销点清理失败只留一个失效撤销（selection 会丢弃悬空 key），
        // 不该反过来报「删除失败」让用户以为还在。
        if (discardUndo) runCatching { clear(undo) }
    } }

    private fun writePackage(target: Uri, manifest: ThemeManifest, item: LibraryTheme?) {
        val resources = manifest.wallpaper?.let { name ->
            val input = File(checkNotNull(item).folder, name)
            mapOf(name to input.inputStream().use { ThemeArchive.bounded(it, ThemeArchive.MAX_ASSET) })
        }.orEmpty()
        val bytes = ThemeArchive.write(manifest, resources)
        app.contentResolver.openOutputStream(target, "wt")?.use { it.write(bytes) } ?: error("主题导出失败")
    }
    suspend fun export(key: String, target: Uri) = withContext(Dispatchers.IO) { awaitLoaded(); mutex.withLock {
        val item = entry(key)
        writePackage(target, item.manifest, item)
    } }
    /** 当前配置清单（套用主题+当前布局，或外观设置拼装），文件/剪贴板导出共用。 */
    suspend fun currentManifest(): ThemeManifest = withContext(Dispatchers.IO) { awaitLoaded(); mutex.withLock {
        ready()
        // Only package assets are shareable. With no selection export the layout, not a personal photo.
        val item = state.value.themes.firstOrNull { it.key == state.value.active }
        val j = item?.manifest?.json() ?: JSONObject().put("format", ThemeManifest.FORMAT).put("schemaVersion", 1)
            .put("id", "my.yingzhou.theme").put("name", "我的映舟主题").put("version", "1.0.0").put("minAppVersion", "0.6.1")
        val home = JSONObject(HomeThemeStore.get(app).state.value.toJson())
        // Float.toDouble can put .9f/1.1f just outside the manifest's inclusive bounds.
        home.put("fontScale", home.getDouble("fontScale").coerceIn(.9, 1.1))
        j.put("home", home).put("minAppVersion",
            // 带非默认首页形态字段时旧版本不认该字段，抬最低版本
            // 明示需要新版，而不是让旧版报「未支持字段」摸不着头脑。
            if (home.has("homeForm") || home.has("homeShowHistory") ||
                home.has("homeShowCategories"))
                dev.yingzhou.app.BuildConfig.VERSION_NAME else "0.11.0")
        if (item == null) {
            // 无套用主题时当前配置住在外观设置里：模式/基础配色/字号/底栏/自定义
            // 配色一并导出，别人导入后才能复现，而不是只剩一个首页布局。
            val appearance = dev.yingzhou.app.ui.appearance.AppearanceStore.get(app).state.value
            fun scale(v: Float) = kotlin.math.round(v.toDouble() * 10000) / 10000.0
            // 主题协议只认 system/light/dark 与字号 .85–1.15：定时模式导出为跟随系统，
            // 超限字号钳制，否则导出的主题自己都导入不回来。
            j.put("appearance", JSONObject()
                .put("mode", appearance.themeMode.takeIf { it in setOf("system", "light", "dark") } ?: "system")
                .put("palette", appearance.palette)
                .put("fontScale", scale(appearance.fontScale.coerceIn(.85f, 1.15f)))
                .put("navigation", appearance.bottomBarStyle))
            val light = ThemeColors.decode(appearance.customLight)
            val dark = ThemeColors.decode(appearance.customDark)
            if (light.isNotEmpty() || dark.isNotEmpty()) j.put("colors", JSONObject()
                .put("light", JSONObject(ThemeColors.encode(light).ifBlank { "{}" }))
                .put("dark", JSONObject(ThemeColors.encode(dark).ifBlank { "{}" })))
            // 个人壁纸图片不随主题分享（隐私与体积），只带显示参数供对方参考。
            j.put("wallpaper", JSONObject().put("opacity", scale(appearance.wallpaperOpacity))
                .put("blurDp", scale(appearance.wallpaperBlur)).put("scrim", scale(appearance.wallpaperScrim)))
        }
        ThemeManifest.parse(j.toString().toByteArray())
    } }
    suspend fun exportCurrent(target: Uri) = withContext(Dispatchers.IO) {
        val manifest = currentManifest()
        mutex.withLock {
            val item = state.value.themes.firstOrNull { it.key == state.value.active }
            writePackage(target, manifest, item)
        }
    }
    /** 当前配置 JSON 文本（剪贴板分享）；带壁纸图片的主题仍需导出 .yzpack 文件。 */
    suspend fun exportCurrentJson(): String = currentManifest().original
    companion object {
        private const val MAX_SNAPSHOT_CHARS = 2 * 1024 * 1024
        private const val MAX_MANIFEST_BYTES = 2L * 1024 * 1024
        @Volatile private var instance: ThemeLibrary?=null
        fun get(context: Context): ThemeLibrary = instance ?: synchronized(this) {
            instance ?: ThemeLibrary(context.applicationContext).also { instance=it }
        }
    }
}

/** x.y.z 版本比较（清单校验已保证格式）：新版内置才刷新落盘副本。 */
internal fun isNewerThemeVersion(candidate: String, installed: String): Boolean {
    fun parts(v: String) = v.split('.').map { it.toIntOrNull() ?: 0 }
    val a = parts(candidate); val b = parts(installed)
    for (i in 0 until maxOf(a.size, b.size)) {
        val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
        if (x != y) return x > y
    }
    return false
}
