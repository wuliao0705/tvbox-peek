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
data class ThemeLibraryState(
    val themes: List<LibraryTheme> = emptyList(),
    val active: String = "",
    val loaded: Boolean = false,
    val corruptCount: Int = 0,
)
class ThemeLibrary private constructor(context: Context) {
    // 旧内置主题已全部删除（哥哥 2026-12-25 定），2026-12-26 重新设计
    // 一批新内置主题（BuiltinThemes，新 id/新名字）：代码生成清单种子
    // 落盘，预览/套用/导出走既有真链路，内置不可删。旧版落盘副本仍按
    // 精确 id/名清理；用户导入的主题即使 id 在 yingzhou.* 命名空间
    // （如蓝天白云）也不动。默认外观（active=""）仍不可删。
    private fun isRetiredBuiltin(theme: LibraryTheme): Boolean =
        BuiltinThemeRetirement.isRetired(theme.manifest.id, theme.manifest.name)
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
        awaitLoaded(); install(ThemeArchive.validate(contents))
    }
    private suspend fun install(checked: ThemeArchive.Contents): LibraryTheme = mutex.withLock {
        ready(); currentCoroutineContext().ensureActive()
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
    /**
     * 新内置主题种子落盘：确定性目录 theme-builtin-*，清单与代码不一致
     * 就原子覆盖（升级主题配色随版本走）；用户主题目录永不触碰。
     * 种子失败不挡启动（主题库少几张卡好过启动门卡死），下次启动再补。
     */
    private fun ensureBuiltinThemes() {
        BuiltinThemes.specs.forEach { spec ->
            runCatching {
                val dir = File(folder, "theme-${spec.key}").apply { mkdirs() }
                val json = BuiltinThemes.manifestJson(spec)
                // 先自校验再落盘：坏清单绝不写进主题库。
                ThemeManifest.parse(json.toByteArray(Charsets.UTF_8))
                val file = File(dir, "theme.json")
                val current = runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
                if (current != json) atomic(file, json)
            }
        }
    }

    /**
     * 清理旧版落盘的内置主题副本（资产已删不等于手机上副本消失）。
     * 当前套用的若是被删内置主题，回退默认外观（active="" + 默认布局），不崩。
     * 用户导入/自制主题不清理。
     */
    suspend fun purgeRetiredBuiltins() = withContext(Dispatchers.IO) {
        awaitLoaded()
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
        // 新内置主题种子 + 旧内置副本清理都在启动恢复时做，不等进主题库；
        // 套用中的是旧内置主题则回退默认外观。我的主题不动。
        ensureBuiltinThemes()
        val seeded = installed()
        val retired = seeded.filter(::isRetiredBuiltin)
        if (retired.isEmpty()) {
            publish(seeded)
        } else {
            val activeRetired = retired.any { it.key == active() }
            retired.forEach { it.folder.deleteRecursively() }
            if (activeRetired) {
                prefs.edit().putString("active", "").commit()
                runCatching { HomeThemeStore.get(app).applyThemeDurably(HomeLayoutSpec()) }
            }
            publish(seeded.filterNot { it in retired })
        }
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
        check(!BuiltinThemes.isBuiltin(item.manifest.id)) { "内置主题不能删除，可停用或切换其他主题" }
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
