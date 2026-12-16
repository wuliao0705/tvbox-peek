package dev.yingzhou.app.reader.legado

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 按源能力判定：只认定义结构与详情明确信号，备注里提评论不算，视频/下载源不套书评。 */
class SourceCapabilityTest {

    private val fullTextSource = """
        {
          "bookSourceName": "示例小说源",
          "bookSourceUrl": "https://example.com",
          "bookSourceType": 0,
          "bookSourceComment": "本站支持书评和段评，登录后看",
          "enabledExplore": true,
          "exploreUrl": "分类::https://example.com/list",
          "searchUrl": "https://example.com/search?q={{key}}",
          "loginUrl": "https://example.com/login",
          "loginUi": "[{\"name\":\"账号\",\"type\":\"text\"},{\"name\":\"密码\",\"type\":\"password\"}]",
          "enabledCookieJar": true,
          "ruleExplore": {"bookList": ".item", "name": ".t@text"},
          "ruleSearch": {"bookList": ".item", "name": ".t@text", "author": ".a@text"},
          "ruleBookInfo": {"name": "h1@text", "author": ".author@text", "intro": ".intro@text",
                           "kind": ".kind@text", "wordCount": ".wc@text", "lastChapter": ".last@text",
                           "coverUrl": "img@src", "tocUrl": "a.toc@href"},
          "ruleToc": {"chapterList": ".ch a", "chapterName": "text", "chapterUrl": "href", "isVip": ".vip"},
          "ruleContent": {"content": "#content@html", "nextContentUrl": "a.next@href"}
        }
    """.trimIndent()

    @Test fun fullTextSourceCapabilities() {
        val caps = SourceCapability.parse(fullTextSource)
        assertTrue(caps.parseOk)
        assertEquals(SourceMediaType.TEXT, caps.mediaType)
        assertTrue(caps.exploreDeclared); assertTrue(caps.exploreEnabled); assertTrue(caps.explore)
        assertTrue(caps.search)
        assertTrue(caps.login)
        assertTrue(caps.bookInfo); assertTrue(caps.toc); assertTrue(caps.content)
        assertFalse(caps.download)
        assertFalse(caps.detailFromList)
        assertEquals(
            setOf(SourceDetailField.NAME, SourceDetailField.AUTHOR, SourceDetailField.INTRO,
                SourceDetailField.KIND, SourceDetailField.WORD_COUNT, SourceDetailField.LAST_CHAPTER,
                SourceDetailField.COVER, SourceDetailField.TOC_URL),
            caps.detailFields)
        // 备注里写了书评/段评不算能力信号。
        assertFalse(caps.anyReview)
    }

    @Test fun exploreDisabledVersusNotDeclared() {
        val disabled = SourceCapability.parse(
            """{"exploreUrl":"https://x/list","enabledExplore":false,"searchUrl":"https://x/s"}""")
        assertTrue(disabled.exploreDeclared)
        assertFalse(disabled.exploreEnabled)
        assertFalse(disabled.explore)
        assertTrue(disabled.search)

        val searchOnly = SourceCapability.parse("""{"searchUrl":"https://x/s?q={{key}}"}""")
        assertFalse(searchOnly.exploreDeclared)
        assertFalse(searchOnly.explore)
        assertTrue(searchOnly.search)
        // 缺失 bookSourceType 按旧源惯例为文字。
        assertEquals(SourceMediaType.TEXT, searchOnly.mediaType)
    }

    @Test fun exploreBorrowsSearchRuleAndTocShapes() {
        val caps = SourceCapability.parse("""
            {"exploreUrl":"https://x/list","searchUrl":"https://x/s",
             "ruleBookInfo":{"name":"h1@text"},
             "ruleToc":{"chapterList":".ch"},
             "ruleContent":{"content":"#c@text"}}
        """.trimIndent())
        assertTrue(caps.exploreBorrowsSearchRule)
        assertTrue(caps.tocIsDetailPage)
        assertTrue(caps.singleChapterToc)
        assertEquals(setOf(SourceDetailField.NAME), caps.detailFields)
    }

    @Test fun detailFieldsFallBackToListRule() {
        val caps = SourceCapability.parse("""
            {"searchUrl":"https://x/s",
             "ruleSearch":{"bookList":".i","name":".t@text","author":".a@text","updateTime":".u@text"},
             "ruleToc":{"chapterList":".ch a","chapterUrl":"href"},
             "ruleContent":{"content":"#c@text"}}
        """.trimIndent())
        assertFalse(caps.bookInfo)
        assertTrue(caps.detailFromList)
        assertEquals(setOf(SourceDetailField.NAME, SourceDetailField.AUTHOR, SourceDetailField.UPDATE_TIME),
            caps.detailFields)
    }

    @Test fun loginForms() {
        val uiOnly = SourceCapability.parse("""{"loginUi":"[{\"name\":\"账号\",\"type\":\"text\"}]"}""")
        assertTrue(uiOnly.login)
        assertEquals(LoginForm.LOGIN_UI, uiOnly.loginForm)

        val cookieOnly = SourceCapability.parse(
            """{"enabledCookieJar":true,"loginCheckJs":"java.getCookie()"}""")
        assertTrue(cookieOnly.login)
        assertEquals(LoginForm.COOKIE, cookieOnly.loginForm)

        val none = SourceCapability.parse("""{"searchUrl":"https://x/s"}""")
        assertFalse(none.login)
        assertEquals(LoginForm.NONE, none.loginForm)
    }

    @Test fun definitionReviewSignalsOnlyFromExplicitPlaces() {
        val button = SourceCapability.parse("""
            {"bookSourceType":0,
             "customButton":[{"name":"书评","click":"java.longToast('comment')"}],
             "ruleContent":{"content":"#c@text","paragraphComment":"@js:getComments()"}}
        """.trimIndent())
        assertTrue(button.bookReview)
        assertTrue(button.paragraphReview)
        assertTrue(button.chapterReview)

        // customButton 的 click 脚本里有 comment 字样、按钮名无关时不算。
        val scriptOnly = SourceCapability.parse("""
            {"bookSourceType":0,
             "customButton":[{"name":"刷新","click":"loadBookReview()"}],
             "jsLib":"function paragraphComment(){}"}
        """.trimIndent())
        assertFalse(scriptOnly.anyReview)

        // 顶层扩展规则键算明确信号；空值不算。
        val ruleKey = SourceCapability.parse(
            """{"bookSourceType":0,"ruleReview":{"list":".r"},"chapterComment":""}""")
        assertTrue(ruleKey.bookReview)
        assertFalse(ruleKey.paragraphReview)
    }

    @Test fun videoAndDownloadSourcesNeverGetReviews() {
        val detail = SourceDetailSignals(
            actions = """[{"id":"段评"},{"id":"书评"}]""", detailHtml = "书评 短评")
        val video = SourceCapability.parse(
            """{"bookSourceType":4,"searchUrl":"https://x/s",
                "ruleToc":{"chapterList":".ep a","chapterUrl":"href"}}""", detail)
        assertEquals(SourceMediaType.VIDEO, video.mediaType)
        assertFalse(video.anyReview)
        assertFalse(video.content)
        assertTrue(video.contentViaChapterUrl)

        val download = SourceCapability.parse(
            """{"bookSourceType":3,"customButton":[{"name":"书评"}]}""", detail)
        assertEquals(SourceMediaType.DOWNLOAD, download.mediaType)
        assertTrue(download.download)
        assertFalse(download.anyReview)

        // 文字源声明 downloadUrls 也算下载能力。
        val withDownloads = SourceCapability.parse(
            """{"bookSourceType":0,"ruleBookInfo":{"name":"h1@text","downloadUrls":"a.dl@href"}}""")
        assertTrue(withDownloads.download)
        assertTrue(SourceDetailField.DOWNLOAD_URLS in withDownloads.detailFields)
    }

    @Test fun audioSourceContentViaChapterUrl() {
        val caps = SourceCapability.parse(
            """{"bookSourceType":1,"ruleToc":{"chapterList":".ep a","chapterUrl":"href"}}""")
        assertEquals(SourceMediaType.AUDIO, caps.mediaType)
        assertFalse(caps.content)
        assertTrue(caps.contentViaChapterUrl)
    }

    @Test fun detailSignalsWithoutDefinitionKeepLegacyBehavior() {
        val fanqie = SourceCapability.parse(null, SourceDetailSignals(
            actions = """[{"id":"段评"},{"id":"章评"}]""", detailHtml = "书评如潮的好书"))
        assertFalse(fanqie.parseOk)
        assertEquals(SourceMediaType.UNKNOWN, fanqie.mediaType)
        assertTrue(fanqie.paragraphReview)
        assertFalse(fanqie.bookReview) // 散文提书评不是入口
        assertTrue(fanqie.chapterReview)

        val none = SourceCapability.parse(null, SourceDetailSignals(actions = "[]"))
        assertFalse(none.anyReview)
    }

    @Test fun fanqieDiscussionSignalsClassifyBookChapterParagraph() {
        // Detail intro button is the BOOK discussion entry, not chapter review.
        val detail = SourceCapability.parse(null, SourceDetailSignals(
            actions = """[{"title":"💬 书籍讨论　评论与回复 ›","script":"fq3Tap(\"eyJtb2RlIjogImJvb2siLCAiYmlkIjogIjEyMyIsICJ0aXRsZSI6ICJ4In0\",java)"}]""",
            detailHtml = "<button>💬 书籍讨论　评论与回复 ›@onclick:fq3Tap(\"eyJtb2RlIjogImJvb2siLCAiYmlkIjogIjEyMyIsICJ0aXRsZSI6ICJ4In0\",java)</button>"))
        assertTrue(detail.bookReview)
        assertFalse(detail.paragraphReview)

        val chapter = SourceCapability.parse(null, SourceDetailSignals(
            actions = """[{"title":"","script":"fq3Tap(\"eyJtb2RlIjogImNoYXB0ZXIiLCAiYmlkIjogIjEyMyIsICJjaWQiOiAiNDU2In0\",java)"}]"""))
        assertTrue(chapter.chapterReview)
        assertFalse(chapter.bookReview)

        val paragraph = SourceCapability.parse(null, SourceDetailSignals(
            actions = """[{"title":"","script":"fq3Tap(\"eyJtb2RlIjogInBhcmFncmFwaCIsICJiaWQiOiAiMTIzIiwgImNpZCI6ICI0NTYiLCAicGlkIjogNH0\",java)"}]"""))
        assertTrue(paragraph.paragraphReview)
        assertTrue(paragraph.chapterReview)

        // Plain prose mentioning discussion without an action is not a signal.
        val prose = SourceCapability.parse(null, SourceDetailSignals(
            actions = "[]", detailHtml = "这是一个关于讨论与回复的故事简介"))
        assertFalse(prose.anyReview)
    }

    @Test fun malformedDefinitionDoesNotThrow() {
        val caps = SourceCapability.parse("{not json", SourceDetailSignals(detailHtml = "<button>短评@onclick:openReview()</button>"))
        assertFalse(caps.parseOk)
        assertFalse(caps.explore)
        assertFalse(caps.search)
        assertFalse(caps.login)
        // 定义坏了，详情明确信号仍生效。
        assertTrue(caps.bookReview)

        val badType = SourceCapability.parse("""{"bookSourceType":9}""")
        assertEquals(SourceMediaType.UNKNOWN, badType.mediaType)
    }

    @Test fun proseAndScriptMentionsAreNotReviewSignals() {
        val prose = SourceCapability.parse(null, SourceDetailSignals(
            actions = """[{"title":"刷新","script":"loadBookReview();getComments()"}]""",
            detailHtml = "本书书评如潮，短评无数，章评热闹"))
        assertFalse(prose.anyReview)
        val button = SourceCapability.parse(null, SourceDetailSignals(
            detailHtml = "<p>简介</p><button>书籍讨论 评论与回复@onclick:open()</button>"))
        assertTrue(button.bookReview)
        assertFalse(button.paragraphReview)
    }

    @Test fun detailFieldsUnionListRuleAndUpdateTime() {
        val caps = SourceCapability.parse("""
            {"searchUrl":"https://x/s",
             "ruleSearch":{"bookList":".i","name":".t@text","author":".a@text",
                           "coverUrl":"img@src","updateTime":".u@text"},
             "ruleBookInfo":{"tocUrl":"a.toc@href","updateTime":".upd@text"},
             "ruleToc":{"chapterList":".ch a","chapterUrl":"href"}}
        """.trimIndent())
        assertTrue(caps.bookInfo)
        assertFalse(caps.detailFromList)
        assertEquals(setOf(SourceDetailField.NAME, SourceDetailField.AUTHOR,
            SourceDetailField.COVER, SourceDetailField.UPDATE_TIME,
            SourceDetailField.TOC_URL), caps.detailFields)
    }

    @Test fun customButtonsParsedForDetailEntries() {
        val buttons = SourceCapability.customButtons("""
            {"customButton":[{"name":"书评","click":"openReview()"},
                             {"title":"签到","click":"sign()"},
                             {"name":"无脚本"},
                             {"name":"书评","click":"openReview()"}]}
        """.trimIndent())
        assertEquals(listOf("书评" to "openReview()", "签到" to "sign()"), buttons)
        assertTrue(SourceCapability.customButtons(null).isEmpty())
        assertTrue(SourceCapability.customButtons("{oops").isEmpty())
    }
}
