package dev.yingzhou.app.music

import dev.yingzhou.app.ui.music.normalizeScriptUrl
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 作者：无聊
// 洛雪整套环境单测：inited 能力识别、换源/降档顺序、musicInfo 组装、
// 导入诊断、酷我歌词兜底解析、链接归一。
class LxProtocolTest {

    @Test fun parseInitedSourcesFromLoadResult() {
        val json = """{"ok":true,"sources":{
            "kw":{"name":"酷我","type":"music","actions":["musicUrl","lyric"],
                  "qualitys":["128k","320k","flac"]},
            "tx":{"actions":["musicUrl"],"qualitys":["128k","24bit"]}}}"""
        val caps = LxProtocol.parseInitedSources(json)
        assertEquals(setOf("kw", "tx"), caps.keys)
        assertTrue(caps.getValue("kw").supports("lyric"))
        assertEquals(listOf("128k", "24bit"), caps.getValue("tx").qualitys)
        // 裸 sources 对象与垃圾输入
        assertEquals(1, LxProtocol.parseInitedSources(
            """{"wy":{"actions":["musicUrl"]}}""").size)
        assertTrue(LxProtocol.parseInitedSources("not json").isEmpty())
        assertTrue(LxProtocol.parseInitedSources("{}").isEmpty())
    }

    @Test fun qualityForDeclaredSpellingAndDowngrade() {
        val qdy = LxSourceCapability("kw", listOf("musicUrl"),
            listOf("24bit", "flac", "320k", "192k", "128k"))
        // 请求 flac24bit 映射成声明拼写 24bit
        assertEquals("24bit", LxProtocol.qualityFor(qdy, "flac24bit"))
        assertEquals("320k", LxProtocol.qualityFor(qdy, "320k"))
        val lowOnly = LxSourceCapability("kw", listOf("musicUrl"), listOf("128k"))
        // 只声明 128k 的源请求 320k 直接降档，不白失败一轮
        assertEquals("128k", LxProtocol.qualityFor(lowOnly, "320k"))
        // 未知能力原样请求
        assertEquals("flac", LxProtocol.qualityFor(null, "flac"))
        assertEquals("flac", LxProtocol.qualityFor(
            LxSourceCapability("kw"), "flac"))
    }

    @Test fun downgradeChain() {
        assertEquals(listOf("flac", "320k", "128k"),
            MusicQuality.downgradeChain(listOf("128k", "320k", "flac"), "flac"))
        assertEquals(listOf("320k", "128k"),
            MusicQuality.downgradeChain(listOf("128k", "320k", "flac"), "320k"))
        // 歌曲没声明音质时用标准档
        assertEquals(listOf("320k", "192k", "128k"),
            MusicQuality.downgradeChain(emptyList(), "320k"))
        assertEquals("flac24bit", MusicQuality.normalize("24bit"))
        assertTrue(MusicQuality.rank("master") > MusicQuality.rank("hires"))
    }

    private fun plugin(id: String) = ImportedPlugin(
        id, MusicPluginMeta(MusicPluginKind.LX_SCRIPT, name = id), "$id.js")

    @Test fun orderPluginsByCapability() {
        val declared = plugin("a")   // 声明支持 kw musicUrl
        val unknown = plugin("b")    // 能力未知（异步 inited）
        val unsupported = plugin("c") // 声明了但不支持 kw
        val caps = mapOf(
            "a" to mapOf("kw" to LxSourceCapability("kw", listOf("musicUrl"))),
            "c" to mapOf("tx" to LxSourceCapability("tx", listOf("musicUrl"))),
        )
        val ordered = LxProtocol.orderPlugins(
            listOf(unsupported, unknown, declared), caps, "kw", "musicUrl")
        assertEquals(listOf("a", "b", "c"), ordered.map { it.id })
    }

    @Test fun musicInfoCarriesPlatformFields() {
        val song = MusicSong(
            id = "228908", title = "晴天", artist = "周杰伦", album = "叶惠美",
            cover = "https://img.example/1.jpg", durationSec = 269,
            source = "kw", qualities = listOf("128k", "320k"),
            pluginId = KuwoSearch.PLUGIN_ID,
            raw = """{"MUSICRID":"MUSIC_228908","ALBUMID":"1293","hash":"abc"}""")
        val info = LxProtocol.musicInfo(song, "kw")
        assertEquals("228908", info.optString("songmid"))
        assertEquals("04:29", info.optString("interval"))
        assertEquals("1293", info.optString("albumId"))
        assertEquals("abc", info.optString("hash"))
        assertEquals(2, info.optJSONArray("types")?.length())
        val arg = LxProtocol.requestArg(song, "kw", "musicUrl", "320k")
        assertEquals("musicUrl", arg.optString("action"))
        assertEquals("320k", arg.optJSONObject("info")?.optString("type"))
        val lyricArg = LxProtocol.requestArg(song, "kw", "lyric")
        assertTrue(lyricArg.optJSONObject("info")?.has("musicInfo") == true)
    }

    @Test fun importDiagnosis() {
        assertTrue(MusicImportCheck.diagnose("")!!.contains("为空"))
        assertTrue(MusicImportCheck.diagnose(
            "<!DOCTYPE html><html><head></head><body>x</body></html>" +
                "x".repeat(200))!!.contains("网页"))
        assertTrue(MusicImportCheck.diagnose(
            """{"version":"1.0","url":"https://example.com/x.js"}""")!!
            .contains("JSON"))
        assertTrue(MusicImportCheck.diagnose("PK\u0003\u0004" + "x".repeat(200))!!
            .contains("压缩包"))
        assertNull(MusicImportCheck.diagnose(
            "/** @name 测试 */ const {on}=globalThis.lx; on('request',()=>{})" +
                "//".repeat(60)))
        // Markdown 代码块围栏粘贴
        val fenced = "```js\n/** @name 测试 */\nconst x=1\n```"
        assertEquals("/** @name 测试 */\nconst x=1",
            MusicImportCheck.normalize(fenced))
    }

    @Test fun kuwoLyricParse() {
        val json = """{"data":{"lrclist":[
            {"lineLyric":"晴天 - 周杰伦","time":"0.0"},
            {"lineLyric":"故事的小黄花","time":"27.5"},
            {"lineLyric":"","time":"30.0"}]}}"""
        val lrc = KuwoSearch.parseLyric(json)
        assertEquals("[00:00.00]晴天 - 周杰伦\n[00:27.50]故事的小黄花", lrc)
        // 解析出的 LRC 能被播放器歌词同步直接用
        val lines = LrcParser.parse(lrc)
        assertEquals(2, lines.size)
        assertEquals(1, LrcParser.indexAt(lines, 28_000))
        assertEquals("", KuwoSearch.parseLyric("{}"))
        assertTrue(KuwoSearch.lyricUrl("228908").contains("musicId=228908"))
    }

    @Test fun normalizeScriptUrlVariants() {
        assertEquals(
            "https://raw.githubusercontent.com/a/b/main/x.js",
            normalizeScriptUrl("分享 https://github.com/a/b/blob/main/x.js 好用"))
        assertEquals(
            "https://gitee.com/a/b/raw/main/x.js",
            normalizeScriptUrl("https://gitee.com/a/b/blob/main/x.js"))
        assertEquals(
            "https://example.com/x.js",
            normalizeScriptUrl("（https://example.com/x.js）"))
        assertNull(normalizeScriptUrl("没有链接"))
    }

    @Test fun staticParseFindsQsPlatform() {
        val script = """
            /** @name 测试源 @version 1.0 */
            const { on, send, EVENT_NAMES } = globalThis.lx
            send(EVENT_NAMES.inited, { sources: {
              kw: { name: '酷我', actions: ['musicUrl'] },
              qs: { name: '汽水', actions: ['musicUrl', 'lyric'] },
            }})
            on(EVENT_NAMES.request, () => {})
        """.trimIndent() + "//".repeat(40)
        val meta = MusicPluginParser.parse(script)
        assertEquals(MusicPluginKind.LX_SCRIPT, meta.kind)
        assertEquals(listOf("kw", "qs"), meta.searchTypes)
        assertTrue(MusicPluginParser.lxSdkPlatformNote("qs").contains("汽水"))
        assertEquals("qs", MusicJsonParser.lxSourceFor("汽水音乐"))
    }
}
