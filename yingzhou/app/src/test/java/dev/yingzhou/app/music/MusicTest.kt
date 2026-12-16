package dev.yingzhou.app.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicTest {

    @Test fun qualityPick() {
        val available = listOf("128k", "320k", "flac")
        assertEquals("320k", MusicQuality.pick(available, "320k"))
        // 偏好 192k 不存在时取不超过偏好的最高档
        assertEquals("128k", MusicQuality.pick(available, "192k"))
        assertEquals("flac", MusicQuality.pick(available, "hires"))
        assertEquals("", MusicQuality.pick(emptyList(), "320k"))
    }

    @Test fun lrcParseAndIndex() {
        val lines = LrcParser.parse(
            "[ti:歌名]\n[offset:500]\n[00:01.00]第一句\n[00:05.50][00:10.00]副歌\n",
        )
        assertEquals(3, lines.size)
        assertEquals(1500L, lines[0].timeMs)
        assertEquals("副歌", lines[1].text)
        assertEquals(0, LrcParser.indexAt(lines, 2000))
        assertEquals(-1, LrcParser.indexAt(lines, 100))
        assertEquals(2, LrcParser.indexAt(lines, 99999))
    }

    @Test fun parseMusicFreeMeta() {
        val script = """
            module.exports = {
              platform: "酷我音乐", author: "Toskysun", version: "0.2.9",
              supportedQualities: ["128k","320k","flac"],
              supportedSearchType: ["music","album","artist"],
              userVariables: [{ key: "SESSDATA", name: "登录Cookie" }],
              async search(q,p,t) {}, getMediaSource, getLyric,
            };
        """.trimIndent()
        val meta = MusicPluginParser.parse(script)
        assertEquals(MusicPluginKind.MUSICFREE, meta.kind)
        assertEquals("酷我音乐", meta.name)
        assertEquals(listOf("128k", "320k", "flac"), meta.qualities)
        assertEquals(listOf("SESSDATA"), meta.userVariableKeys)
        assertTrue(meta.usable)
    }

    @Test fun parseLxMetaAndSdkNotes() {
        val script = """
            /**
             * @name 测试音源
             * @author 无聊
             * @version 1.0.0
             */
            const { EVENT_NAMES, on } = globalThis.lx
            on(EVENT_NAMES.request, () => {})
        """.trimIndent()
        val meta = MusicPluginParser.parse(script)
        assertEquals(MusicPluginKind.LX_SCRIPT, meta.kind)
        assertEquals("测试音源", meta.name)
        assertTrue(meta.usable)
        assertTrue(MusicPluginParser.lxSdkPlatformNote("xm").contains("停服"))
        assertEquals(
            MusicPluginKind.UNKNOWN,
            MusicPluginParser.parse("console.log(1)").kind,
        )
    }

    @Test fun parseObfuscatedLxChangqingShape() {
        // 长青 latest.js 形态：on 解构改名、sources 嵌套对象、@update_url。
        // 回归：sources 正则未转义 } 在 Android ICU 崩 PatternSyntaxException。
        val script = """
            /**
             * @name 长青SVIP音源
             * @version 1.3.0
             * @author SVIP
             * @update_url https://example.com/changqing.json
             */
            const{EVENT_NAMES:_e,request:_r,on:_o,send:_s}=globalThis.lx;
            const cfg={sources:{kg:{name:'x',type:'music'},tx:{name:'y'},wy:{name:'z'}}};
            _o(_e.request,()=>{});
        """.trimIndent()
        val meta = MusicPluginParser.parse(script)
        assertEquals(MusicPluginKind.LX_SCRIPT, meta.kind)
        assertEquals("长青SVIP音源", meta.name)
        assertEquals(listOf("kg", "tx", "wy"), meta.searchTypes)
        assertTrue(meta.usable)
    }

    @Test fun parseNeverThrowsOnGarbage() {
        assertEquals(MusicPluginKind.UNKNOWN,
            MusicPluginParser.parse("@name x sources:{kg:{").kind)
        assertEquals(MusicPluginKind.UNKNOWN, MusicPluginParser.parse("").kind)
        assertEquals(MusicPluginKind.UNKNOWN,
            MusicPluginParser.parse("module.exports={platform:").kind)
    }
}
