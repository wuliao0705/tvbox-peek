package dev.yingzhou.app.plugin

import org.junit.Assert.*
import org.junit.Test

// 路6 Koreplay 对照吸收：按需模块清单地基单测（未本地运行，随打包跑全量）。
class ModuleCatalogTest {
    private val sha = "a".repeat(64)
    private val sha2 = "b".repeat(64)

    private fun indexJson(sequence: Long = 5, expiresAt: Long = 0) = """
        {"schema":1,"sequence":$sequence,"generatedAt":1000,"expiresAt":$expiresAt,
         "modules":[
          {"id":"dev.yingzhou.runtime.python","name":"Python 运行时","kind":"runtime",
           "version":"3.12.0","versionCode":312,"required":false,"dependsOn":[],
           "variants":[
             {"abi":"arm64-v8a","url":"https://example.com/py-arm64.zip","sizeBytes":1000,"sha256":"$sha"},
             {"abi":"universal","url":"https://example.com/py-uni.zip","sizeBytes":2000,"sha256":"$sha2"}]},
          {"id":"dev.yingzhou.player.mpv","name":"MPV 内核","kind":"player",
           "version":"1.0.0","versionCode":10,"minAppVersionCode":70,
           "dependsOn":["dev.yingzhou.runtime.python"],
           "variants":[
             {"abi":"arm64-v8a","url":"https://example.com/mpv.zip","sizeBytes":3000,"sha256":"$sha"}]}
         ]}
    """.trimIndent()

    @Test fun parseOkAndVariantSelection() {
        val result = ModuleCatalog.parse(indexJson())
        assertTrue(result.errors.toString(), result.ok)
        val python = result.index!!.modules.first { it.id.endsWith("python") }
        // 精确 ABI 优先于 universal
        assertEquals("arm64-v8a",
            ModuleCatalog.selectVariant(python, listOf("arm64-v8a"))!!.abi)
        // 无精确匹配回落 universal
        assertEquals("universal",
            ModuleCatalog.selectVariant(python, listOf("x86_64"))!!.abi)
        // 只有 arm64 变体的模块在 x86 设备不可用，不硬装
        val mpv = result.index.modules.first { it.id.endsWith("mpv") }
        assertNull(ModuleCatalog.selectVariant(mpv, listOf("x86_64")))
    }

    @Test fun parseRejectsBadIndex() {
        assertFalse(ModuleCatalog.parse("""{"schema":2,"sequence":1,"modules":[]}""").ok)
        assertFalse(ModuleCatalog.parse("not json").ok)
        // http 明文地址拒绝
        val http = indexJson().replace("https://example.com/py-arm64.zip", "http://example.com/py.zip")
        assertFalse(ModuleCatalog.parse(http).ok)
        // sha256 形状无效拒绝
        val badSha = indexJson().replace(sha, "xyz")
        assertFalse(ModuleCatalog.parse(badSha).ok)
        // 依赖不存在的模块拒绝
        val badDep = indexJson().replace("dev.yingzhou.runtime.python\"]", "dev.yingzhou.nope\"]")
        assertFalse(ModuleCatalog.parse(badDep).ok)
    }

    @Test fun planInstallUpdateAndOrder() {
        val index = ModuleCatalog.parse(indexJson()).index!!
        // 全新安装：依赖（python）在前，体积按选中变体算
        val fresh = ModuleCatalog.plan(index, emptyMap(), listOf("arm64-v8a"),
            appVersionCode = 72, acceptedSequence = 5, nowMs = 2000)
        assertTrue(fresh.indexUsable)
        assertEquals(listOf("dev.yingzhou.runtime.python", "dev.yingzhou.player.mpv"),
            fresh.downloadOrder)
        assertEquals(4000L, fresh.totalDownloadBytes)
        // 已装最新：无下载
        val current = ModuleCatalog.plan(index,
            mapOf("dev.yingzhou.runtime.python" to 312, "dev.yingzhou.player.mpv" to 10),
            listOf("arm64-v8a"), appVersionCode = 72, acceptedSequence = 5, nowMs = 2000)
        assertTrue(current.downloadOrder.isEmpty())
        assertTrue(current.items.all { it.action == ModuleCatalog.Action.UP_TO_DATE })
        // 旧版：UPDATE
        val old = ModuleCatalog.plan(index,
            mapOf("dev.yingzhou.runtime.python" to 300, "dev.yingzhou.player.mpv" to 10),
            listOf("arm64-v8a"), appVersionCode = 72, acceptedSequence = 5, nowMs = 2000)
        assertEquals(listOf("dev.yingzhou.runtime.python"), old.downloadOrder)
        assertEquals(ModuleCatalog.Action.UPDATE,
            old.items.first { it.entry.id.endsWith("python") }.action)
    }

    @Test fun planRejectsRollbackExpiredAndOldApp() {
        val index = ModuleCatalog.parse(indexJson(sequence = 5)).index!!
        val rollback = ModuleCatalog.plan(index, emptyMap(), listOf("arm64-v8a"),
            appVersionCode = 72, acceptedSequence = 6, nowMs = 2000)
        assertFalse(rollback.indexUsable)
        val expired = ModuleCatalog.parse(indexJson(expiresAt = 1500)).index!!
        assertFalse(ModuleCatalog.plan(expired, emptyMap(), listOf("arm64-v8a"),
            appVersionCode = 72, acceptedSequence = 0, nowMs = 2000).indexUsable)
        // 宿主太旧：mpv 需要 versionCode 70，宿主 60 时标 NEEDS_NEWER_APP 且不下载
        val oldApp = ModuleCatalog.plan(index, emptyMap(), listOf("arm64-v8a"),
            appVersionCode = 60, acceptedSequence = 0, nowMs = 2000)
        assertEquals(ModuleCatalog.Action.NEEDS_NEWER_APP,
            oldApp.items.first { it.entry.id.endsWith("mpv") }.action)
        assertEquals(listOf("dev.yingzhou.runtime.python"), oldApp.downloadOrder)
    }

    @Test fun verifyDownloadChecksSizeAndHash() {
        val variant = ModuleVariant("arm64-v8a", "https://example.com/x.zip", 1000, sha)
        assertNull(ModuleCatalog.verifyDownload(variant, 1000, sha.uppercase()))
        assertNotNull(ModuleCatalog.verifyDownload(variant, 999, sha))
        assertNotNull(ModuleCatalog.verifyDownload(variant, 1000, sha2))
    }
}
