package dev.yingzhou.app.reader

import dev.yingzhou.app.reader.legado.DiscoveryAction
import dev.yingzhou.app.reader.legado.DiscoveryCode
import dev.yingzhou.app.reader.legado.DiscoveryFacts
import dev.yingzhou.app.reader.legado.DiscoveryVisibilityRules
import dev.yingzhou.app.reader.legado.MediaDispatchRules
import dev.yingzhou.app.reader.legado.MediaKind
import dev.yingzhou.app.reader.legado.MediaTarget
import dev.yingzhou.app.reader.legado.account.LoginFormKind
import dev.yingzhou.app.reader.legado.account.LoginFormRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LegadoCompatRulesTest {
    @Test fun mediaDispatchFourKinds() {
        assertEquals(MediaKind.TEXT, MediaDispatchRules.classifyChapter("novel://正文"))
        assertEquals(MediaKind.IMAGES, MediaDispatchRules.classifyChapter("pics://[]"))
        assertEquals(MediaKind.IMAGES, MediaDispatchRules.classifyChapter("https://x.example/p1.webp?sign=1"))
        assertEquals(MediaKind.AUDIO, MediaDispatchRules.classifyChapter("https://x.example/a.mp3"))
        assertEquals(MediaKind.VIDEO, MediaDispatchRules.classifyChapter("https://x.example/a.mp4"))
        assertEquals(MediaKind.VIDEO, MediaDispatchRules.classifyChapter("https://x.example/a.m3u8"))
        assertEquals(MediaKind.AUDIO, MediaDispatchRules.classifyChapter("https://x.example/a.m3u8", "audio"))
        assertEquals(MediaKind.AUDIO, MediaDispatchRules.classifyChapter("https://x.example/stream", "audio/mpeg"))
        assertEquals(MediaKind.DOWNLOAD, MediaDispatchRules.classifyChapter("https://x.example/book.epub"))
        assertEquals(MediaKind.UNKNOWN, MediaDispatchRules.classifyChapter("https://x.example/chapter?id=1"))
        assertEquals(MediaTarget.AUDIO_PLAYER, MediaDispatchRules.target(MediaKind.AUDIO))
        assertFalse(MediaDispatchRules.playable(MediaKind.DOWNLOAD))
    }

    @Test fun detailFormatByEpisodesThenDeclarationThenSourceType() {
        assertEquals("音频", MediaDispatchRules.detailFormat("", listOf("https://x.example/1.m4a")).label)
        assertEquals("收听", MediaDispatchRules.detailFormat("audio", emptyList()).verb)
        assertEquals("多媒体", MediaDispatchRules.detailFormat("",
            listOf("https://x.example/1.mp4", "https://x.example/2.jpg")).label)
        assertEquals("漫画", MediaDispatchRules.detailFormat("", emptyList(), sourceType = "2").label)
        assertEquals("项", MediaDispatchRules.detailFormat("", emptyList()).unit)
    }

    @Test fun discoveryDiagnosisShapes() {
        assertEquals(DiscoveryCode.EXPLORE_DISABLED,
            DiscoveryVisibilityRules.diagnose(DiscoveryFacts(exploreEnabled = false, searchable = true)).code)
        assertEquals(DiscoveryCode.NO_EXPLORE_URL,
            DiscoveryVisibilityRules.diagnose(DiscoveryFacts(exploreDeclared = false, searchable = true)).code)
        assertEquals(DiscoveryCode.CONTROLS_ONLY,
            DiscoveryVisibilityRules.diagnose(DiscoveryFacts(menuCount = 3, menuControlCount = 3)).code)
        assertEquals(DiscoveryCode.NO_RULE_EXPLORE,
            DiscoveryVisibilityRules.diagnose(DiscoveryFacts(
                ruleExploreDeclared = false, menuCount = 5, menuUrlCount = 5)).code)
        val auth = DiscoveryVisibilityRules.diagnose(DiscoveryFacts(
            menuError = "请登录后查看", hasLogin = true, menuCount = 5, menuUrlCount = 5))
        assertEquals(DiscoveryCode.LOGIN_REQUIRED, auth.code)
        assertEquals(DiscoveryAction.LOGIN, auth.actions.first())
        assertEquals(DiscoveryCode.OK,
            DiscoveryVisibilityRules.diagnose(DiscoveryFacts(bookCount = 10)).code)
        assertEquals(DiscoveryCode.MENU_EMPTY,
            DiscoveryVisibilityRules.diagnose(DiscoveryFacts(hasLogin = true)).code)
    }

    @Test fun loginFiveForms() {
        val web = LoginFormRules.classify(loginUrl = "https://x.example/login", loginUi = "")
        assertTrue(LoginFormKind.WEB in web.forms)
        val form = LoginFormRules.classify(loginUrl = "",
            loginUi = """[{"name":"账号","type":"text"},{"name":"密码","type":"password"},{"name":"登录","type":"button"}]""")
        assertEquals(LoginFormKind.FORM, form.primary)
        val token = LoginFormRules.classify(loginUrl = "",
            loginUi = """[{"name":"Token","type":"text"}]""")
        assertTrue(LoginFormKind.TOKEN in token.forms)
        val storage = LoginFormRules.classify(loginUrl = "@js:java.startBrowserAwait(url)",
            loginUi = "", jsLib = "localStorage.getItem('token')")
        assertTrue(LoginFormKind.LOCAL_STORAGE in storage.forms)
        val cookie = LoginFormRules.classify(loginUrl = "", loginUi = "",
            enabledCookieJar = true, loginCheckJs = "check()")
        assertTrue(LoginFormKind.COOKIE in cookie.forms)
        assertTrue(cookie.hasLoginCheck)
        val none = LoginFormRules.classify(loginUrl = "", loginUi = "")
        assertFalse(none.hasLogin)
        assertNull(none.primary)
        assertTrue(LoginFormRules.authExpired("token已过期"))
        assertFalse(LoginFormRules.authExpired("源站暂时异常", 503))
    }

    @Test fun anchorAndChineseNumbers() {
        assertEquals(105, LegadoLoadRules.chapterNumber("第一百零五章"))
        assertEquals(20, LegadoLoadRules.chapterNumber("第二十章"))
        val anchor = ChapterAnchor(1, 42, 1200, 0.5f)
        assertEquals(anchor, ChapterAnchor.decode(anchor.encode()))
        assertEquals(ChapterAnchor(0, 9, 500, 0.5f),
            ChapterAnchor.resolve(ChapterAnchor(5, 99, 0, 0.5f), listOf(10), 1000))
    }
}
