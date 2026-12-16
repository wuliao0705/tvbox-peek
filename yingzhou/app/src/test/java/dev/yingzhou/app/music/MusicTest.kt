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

    @Test fun parseObfuscatedLxServerConfigShape() {
        // 独家音源 v7/v8 形态：全混淆无 lx 字面量，只有文件头洛雪字样
        // 与服务端下发配置标记；此前被判 UNKNOWN 导入失败。
        val script = """
            /*!
             * @name 独家音源
             * @description 后续更新，请关注微信公众号: 洛雪科技
             * @version 8
             * @author w
             */
            globalThis['SERVER_SCRIPT_CONFIG'] = {"apiUrl":"https://example.com"};
            ;(function(){ /* obfuscated body */ })();
        """.trimIndent()
        val meta = MusicPluginParser.parse(script)
        assertEquals(MusicPluginKind.LX_SCRIPT, meta.kind)
        assertEquals("独家音源", meta.name)
        assertEquals("8", meta.version)
        assertTrue(meta.usable)
    }

    @Test fun archiveImportExtractsJsEntries() {
        // 用户实收 zip 形态：多条 .js（文件名 #U 转义）+ 一个 rar 条目。
        val out = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(out).use { zip ->
            fun add(name: String, body: String) {
                zip.putNextEntry(java.util.zip.ZipEntry(name))
                zip.write(body.toByteArray(Charsets.UTF_8)); zip.closeEntry()
            }
            add("#U5c0f#U7199#U6d1b#U96ea#U97f3#U6e90.js", "/** @name 小熙 */")
            add("plain.js", "/** @name 测试 */")
            add("洛雪音源19个.rar", "Rar!fake")
            add("__MACOSX/._plain.js", "junk")
        }
        val bytes = out.toByteArray()
        assertTrue(MusicArchiveImport.isZip(bytes))
        val entries = MusicArchiveImport.extractJsScripts(bytes)
        assertEquals(2, entries.size)
        assertEquals("小熙洛雪音源.js", entries[0].fileName)
        assertEquals("plain.js", entries[1].fileName)
        assertTrue(MusicArchiveImport.isRar(
            byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00)))
        assertEquals(emptyList<MusicArchiveImport.ScriptEntry>(),
            MusicArchiveImport.extractJsScripts("not zip".toByteArray()))
    }

    @Test fun parseNeverThrowsOnGarbage() {
        assertEquals(MusicPluginKind.UNKNOWN,
            MusicPluginParser.parse("@name x sources:{kg:{").kind)
        assertEquals(MusicPluginKind.UNKNOWN, MusicPluginParser.parse("").kind)
        assertEquals(MusicPluginKind.UNKNOWN,
            MusicPluginParser.parse("module.exports={platform:").kind)
    }
}
