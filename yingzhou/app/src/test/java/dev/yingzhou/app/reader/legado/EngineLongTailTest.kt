package dev.yingzhou.app.reader.legado

import dev.yingzhou.app.data.PlayerData
import dev.yingzhou.app.data.YingzhouException
import dev.yingzhou.app.reader.ReaderProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** 引擎长尾：customButton 布尔形态、checkKeyWord 校验、下载源不误判、聚合逐条判型、内嵌图。 */
class EngineLongTailTest {

    @Test fun customButtonBooleanFormProducesButton() {
        // 纯布尔旗标不出幽灵按钮：288 源 9 个 customButton:true 全无名字/click/
        // 脚本定义（真按钮在 loginUi），旧逻辑造的「书源功能」点按必失败。
        assertTrue(SourceCapability.customButtons("""{"customButton":true}""").isEmpty())
        assertTrue(SourceCapability.customButtons(
            """{"customButton":true,"eventListener":true}""").isEmpty())
        // jsLib 定义了约定函数时布尔形态照常出按钮。
        val defined = SourceCapability.customButtons(
            """{"customButton":true,"jsLib":"function customButton(){java.toast('x')}"}""")
        assertEquals(listOf("书源功能" to "customButton()"), defined)
        // 命名与 click 可由定义字段给出。
        val named = SourceCapability.customButtons(
            """{"customButton":"true","customButtonName":"书评","customButtonClick":"openReview()"}""")
        assertEquals(listOf("书评" to "openReview()"), named)
        // false/0 不出按钮。
        assertTrue(SourceCapability.customButtons("""{"customButton":false}""").isEmpty())
        assertTrue(SourceCapability.customButtons("""{"customButton":0}""").isEmpty())
        // 布尔形态的按钮名参与书评能力判定。
        assertTrue(SourceCapability.parse(
            """{"bookSourceType":0,"customButton":true,"customButtonName":"书评"}""").bookReview)
    }

    @Test fun customButtonMapAndStringFormsProduceButtons() {
        val map = SourceCapability.customButtons(
            """{"customButton":{"书评":"openReview()","刷新":true,"关掉":false}}""")
        assertEquals(listOf("书评" to "openReview()", "刷新" to "customButton()"), map)
        val names = SourceCapability.customButtons("""{"customButton":["书评","刷新"]}""")
        assertEquals(2, names.size)
        // 条目级 click:true 走约定处理函数。
        val entry = SourceCapability.customButtons(
            """{"customButton":[{"name":"书评","click":true}]}""")
        assertEquals(listOf("书评" to "customButton()"), entry)
    }

    @Test fun checkKeyWordParsedAndVerdictJudgesResults() {
        assertEquals("斗破苍穹", SourceCapability.checkKeyWord(
            """{"checkKeyWord":" 斗破苍穹 "}"""))
        assertEquals("", SourceCapability.checkKeyWord("""{"bookSourceType":0}"""))
        assertEquals("", SourceCapability.checkKeyWord(null))
        assertTrue(SourceCapability.checkVerdict("斗破苍穹",
            listOf("斗破苍穹", "天蚕土豆")).ok)
        // 有结果但全不命中：推荐列表冒充搜索，判未通过。
        assertFalse(SourceCapability.checkVerdict("斗破苍穹",
            listOf("热门推荐一", "热门推荐二")).ok)
        assertFalse(SourceCapability.checkVerdict("斗破苍穹", emptyList()).ok)
    }

    @Test fun checkKeyWordDecoratedFormsJudgeByBareKey() {
        // 288 源长尾装饰形态：判定用裸词，搜索原串不变。
        assertEquals("我的", SourceCapability.checkMatchKey("我的@番茄"))
        assertEquals("我在精神病院学斩神",
            SourceCapability.checkMatchKey("我在精神病院学斩神@番茄小说"))
        assertEquals("测试页面", SourceCapability.checkMatchKey("#测试页面"))
        assertEquals("系统炸了", SourceCapability.checkMatchKey("+3系统炸了"))
        assertEquals("作者", SourceCapability.checkMatchKey("作者："))
        assertTrue(SourceCapability.checkVerdict("我在精神病院学斩神@番茄小说",
            listOf("我在精神病院学斩神")).ok)
        assertTrue(SourceCapability.checkVerdict("我的@番茄",
            listOf("我的26岁女房客")).ok)
        // 裸词也不命中仍判未通过，不放水。
        assertFalse(SourceCapability.checkVerdict("斗破苍穹@番茄",
            listOf("热门推荐")).ok)
    }

    @Test fun checkKeyWordDirectSpecNotTruncatedOrSearched() {
        val spec = "https://api.example.com/article/view?id=34980384," +
            """{"js":"book?result:'https://www.example.com/opus/123'"}"""
        assertEquals(spec, SourceCapability.directCheckSpec("--$spec"))
        assertEquals("https://51acgs.example/comic/11778",
            SourceCapability.directCheckSpec("++https://51acgs.example/comic/11778"))
        assertEquals(null, SourceCapability.directCheckSpec("斗破苍穹"))
        assertEquals(null, SourceCapability.directCheckSpec("++不是地址"))
        // 直达 spec 超 64 字不截断（哔哩哔哩 --spec 约 150 字）。
        val declared = SourceCapability.checkKeyWord(
            """{"ruleSearch":{"checkKeyWord":"--${spec.replace("\"", "\\\"")}"}}""")
        assertEquals("--$spec", declared)
    }

    @Test fun downloadDeclarationBeatsMediaExtension() {
        // 下载源的 .mp4 是待下载文件，不误判视频。
        assertEquals(MediaKind.DOWNLOAD,
            MediaDispatchRules.classifyChapter("https://x/f/movie.mp4", declared = "download"))
        assertEquals(MediaKind.DOWNLOAD,
            MediaDispatchRules.classifyChapter("https://x/f/song.mp3", format = "application/octet-stream"))
        // 无下载声明时扩展名照常判型。
        assertEquals(MediaKind.VIDEO,
            MediaDispatchRules.classifyChapter("https://x/f/movie.mp4"))
        // 聚合条目直达下载文件逐条判下载；.txt 不凭扩展名判下载。
        assertEquals(MediaKind.DOWNLOAD,
            AggregateSourceRules.itemKind("https://x/f/book.epub", sourceType = "0"))
        assertEquals(MediaKind.TEXT,
            AggregateSourceRules.itemKind("https://x/f/book.txt", sourceType = "0"))
    }

    @Test fun validateChapterRejectsDownloadDeclaredMp4() {
        try {
            ReadingMediaTypes.validateChapter(
                PlayerData(url = "https://x/f/movie.mp4", contentType = "file"))
            fail("下载声明的 mp4 应诚实报错而不是送播放器")
        } catch (e: YingzhouException) {
            assertTrue(e.message.orEmpty().contains("下载文件"))
        }
        // 无下载声明的 mp4 照常通过为视频。
        assertEquals("video", ReadingMediaTypes.validateChapter(
            PlayerData(url = "https://x/f/movie.mp4")).contentType)
    }

    @Test fun embeddedDecodedImagesPassProtocolBounded() {
        val png = "data:image/png;base64,iVBORw0KGgo="
        val pages = ReaderProtocol.images("""pics://["https://x/1.jpg","$png"]""")
        assertEquals(2, pages.size)
        assertTrue(ReaderProtocol.isEmbeddedImage(png))
        // svg 与超限内嵌图不放行。
        assertFalse(ReaderProtocol.isEmbeddedImage("data:image/svg+xml;base64,PHN2Zz4="))
        assertFalse(ReaderProtocol.isEmbeddedImage(
            "data:image/png;base64," + "A".repeat(1_500_001)))
    }
}
