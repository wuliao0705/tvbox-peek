package dev.yingzhou.app.subscription.drpy

import dev.yingzhou.app.data.HomeData
import dev.yingzhou.app.data.PageData
import dev.yingzhou.app.data.PlayerData
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.data.YingzhouException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

// drpy 源仓库：脚本文件（远程接口下载缓存 / 本地导入文件）→ DrpyEngine。
// 引擎按 路径+修改时间+extend 缓存，脚本更新自动失效；错误统一转
// YingzhouException 人话，不把 Rhino 堆栈摆到界面。
class DrpySourceRepository {
    private data class Cached(val key: String, val engine: DrpyEngine)
    @Volatile private var cached: Cached? = null

    private fun engine(scriptPath: String, extend: String): DrpyEngine {
        val file = File(scriptPath)
        if (!file.isFile) throw YingzhouException(
            "drpy 脚本文件不存在，请重新导入或更新接口")
        if (file.length() > MAX_SCRIPT_BYTES) throw YingzhouException(
            "drpy 脚本过大（超过 4 MiB），请确认文件正确")
        val key = "$scriptPath|${file.lastModified()}|${file.length()}|${extend.hashCode()}"
        cached?.takeIf { it.key == key }?.let { return it.engine }
        val script = file.readText(Charsets.UTF_8)
        DrpyRules.unsupportedFeature(script)?.let { throw YingzhouException(it) }
        val engine = DrpyEngine(script, extend)
        cached = Cached(key, engine)
        return engine
    }

    private suspend fun <T> run(scriptPath: String, extend: String, block: (DrpyEngine) -> T): T =
        withContext(Dispatchers.IO) {
            try {
                block(engine(scriptPath, extend))
            } catch (e: YingzhouException) {
                throw e
            } catch (e: DrpyException) {
                throw YingzhouException(e.message ?: "drpy 源执行失败")
            }
        }

    suspend fun home(scriptPath: String, extend: String): HomeData =
        run(scriptPath, extend) { it.home() }

    suspend fun category(scriptPath: String, extend: String, typeId: String, page: Int): PageData =
        run(scriptPath, extend) { it.category(typeId, page) }

    suspend fun search(scriptPath: String, extend: String, keyword: String, page: Int): PageData =
        run(scriptPath, extend) { it.search(keyword, page) }

    suspend fun detail(scriptPath: String, extend: String, vodId: String): Vod? =
        run(scriptPath, extend) { it.detail(vodId) }

    suspend fun player(scriptPath: String, extend: String, flag: String, id: String): PlayerData =
        run(scriptPath, extend) { it.play(flag, id) }

    private companion object { const val MAX_SCRIPT_BYTES = 4 * 1024 * 1024 }
}
