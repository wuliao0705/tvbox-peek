package dev.yingzhou.app.telegram

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TgChannelTest {

    @Test fun linkParserChannelForms() {
        assertEquals(TgLink.Channel("telegram"), TgLinkParser.parse("t.me/telegram"))
        assertEquals(TgLink.Channel("telegram"), TgLinkParser.parse("https://t.me/s/telegram"))
        assertEquals(TgLink.Channel("telegram"), TgLinkParser.parse("@telegram"))
        assertEquals(TgLink.Channel("telegram"), TgLinkParser.parse("telegram"))
        assertEquals(TgLink.Channel("some_channel"),
            TgLinkParser.parse("分享 https://telegram.me/some_channel 快看"))
    }

    @Test fun linkParserPostAndInvite() {
        assertEquals(TgLink.Post("telegram", 441L), TgLinkParser.parse("https://t.me/telegram/441"))
        assertTrue(TgLinkParser.parse("https://t.me/+AbCdEf123") is TgLink.Invite)
        assertTrue(TgLinkParser.parse("https://t.me/joinchat/AbCdEf") is TgLink.Invite)
        assertTrue(TgLinkParser.parse("") is TgLink.Invalid)
        assertTrue(TgLinkParser.parse("https://example.com/foo") is TgLink.Invalid)
        assertTrue(TgLinkParser.parse("t.me/s") is TgLink.Invalid)
    }

    private val pageHtml = """
        <html><head>
        <meta property="og:title" content="Telegram News">
        <meta property="og:description" content="The official &amp; channel">
        <meta property="og:image" content="https://cdn1.telesco.pe/file/avatar.jpg">
        </head><body>
        <div class="tgme_channel_info_counter"><span class="counter_value">8.95M</span><span class="counter_type">subscribers</span></div>
        <a href="/s/telegram?before=441">older</a>
        <div class="tgme_widget_message_wrap js-widget_message_wrap">
        <div class="tgme_widget_message text_not_supported_wrap js-widget_message" data-post="telegram/441">
        <a class="tgme_widget_message_video_player js-message_video_player" href="https://t.me/telegram/441">
        <i class="tgme_widget_message_video_thumb" style="background-image:url('https://cdn1.telesco.pe/file/thumb1.jpg')"></i>
        <div class="tgme_widget_message_video_wrap" style="width:1920px;padding-top:100%">
        <video src="https://cdn1.telesco.pe/file/abc.mp4?token=fake1" class="tgme_widget_message_video js-message_video"></video>
        </div><time class="message_video_duration js-message_video_duration">0:06</time></a>
        <div class="tgme_widget_message_text js-message_text" dir="auto"><b>Bot-to-Bot</b> Communication.<br/><br/>Second line &amp; more</div>
        <span class="tgme_widget_message_views">1.84M</span>
        <a class="tgme_widget_message_date" href="https://t.me/telegram/441"><time datetime="2026-05-14T16:08:31+00:00" class="time">16:08</time></a>
        </div></div>
        <div class="tgme_widget_message_wrap js-widget_message_wrap">
        <div class="tgme_widget_message js-widget_message" data-post="telegram/442">
        <a class="tgme_widget_message_photo_wrap 123_456" href="https://t.me/telegram/442" style="width:800px;background-image:url('https://cdn1.telesco.pe/file/photo1.jpg')"></a>
        <div class="tgme_widget_message_text js-message_text" dir="auto">Photo post</div>
        <span class="tgme_widget_message_views">900K</span>
        <time datetime="2026-05-15T10:00:00+00:00" class="time">10:00</time>
        </div></div>
        </body></html>
    """.trimIndent()

    @Test fun parsePageChannelAndMessages() {
        val page = TgParser.parsePage(pageHtml, "telegram")
        assertEquals("Telegram News", page.channel?.title)
        assertEquals("The official & channel", page.channel?.description)
        assertEquals("8.95M", page.channel?.subscribers)
        assertEquals(2, page.messages.size)
        // 最新在前
        assertEquals(442L, page.messages[0].postId)
        assertEquals(TgMediaKind.PHOTO, page.messages[0].kind)
        val video = page.messages[1]
        assertEquals(TgMediaKind.VIDEO, video.kind)
        assertTrue(video.playable)
        assertEquals("https://cdn1.telesco.pe/file/abc.mp4?token=fake1", video.mediaUrl)
        assertEquals("https://cdn1.telesco.pe/file/thumb1.jpg", video.thumb)
        assertEquals("0:06", video.duration)
        assertEquals("1.84M", video.views)
        assertEquals("Bot-to-Bot Communication.", video.title)
        assertTrue(video.text.contains("Second line & more"))
        assertEquals("telegram/441", video.token)
        assertEquals(441L, page.beforeCursor)
    }

    @Test fun linkParserPrivateForms() {
        assertEquals(TgLink.PrivatePost("1234567890", 42L),
            TgLinkParser.parse("https://t.me/c/1234567890/42"))
        assertEquals(TgLink.Channel("telegram"),
            TgLinkParser.parse("tg://resolve?domain=telegram"))
        assertEquals(TgLink.Post("telegram", 7L),
            TgLinkParser.parse("tg://resolve?domain=telegram&post=7"))
        val invite = TgLinkParser.parse("tg://join?invite=AbCdEf")
        assertTrue(invite is TgLink.Invite && invite.raw == "https://t.me/+AbCdEf")
        val bare = TgLinkParser.parse("t.me/+AbCdEf123")
        assertTrue(bare is TgLink.Invite && bare.raw.startsWith("https://"))
    }

    @Test fun parseInvitePreviewMeta() {
        val html = """
            <meta property="og:title" content="私密影院">
            <meta property="og:description" content="每日更新 &amp; 精选">
            <meta property="og:image" content="https://cdn1.telesco.pe/file/a.jpg">
            <div>12.3K subscribers</div>
        """.trimIndent()
        val pv = TgParser.parseInvitePreview(html, "https://t.me/+AbCdEf")
        assertEquals("私密影院", pv.title)
        assertEquals("每日更新 & 精选", pv.description)
        assertEquals("12.3K", pv.members)
    }

    @Test fun parseEmbedFreshMedia() {
        val html = """<video src="https://cdn1.telesco.pe/file/new.mp4?token=fake2" class="tgme_widget_message_video"></video>"""
        val (media, _) = TgParser.parseEmbedMedia(html)
        assertEquals("https://cdn1.telesco.pe/file/new.mp4?token=fake2", media)
        assertEquals("", TgParser.parseEmbedMedia("<html>gone</html>").first)
    }

    @Test fun classifyPages() {
        assertEquals(TgParser.PageKind.OK, TgParser.classify(pageHtml, 200))
        assertEquals(TgParser.PageKind.NOT_FOUND, TgParser.classify("", 404))
        // 不存在的频道：302 到联系页（实测），判不存在而非预览关闭。
        assertEquals(TgParser.PageKind.NOT_FOUND, TgParser.classify(
            """<meta property="og:title" content="Telegram: Contact @nope123">
            <div class="tgme_page_wrap"><a>Send Message</a></div>""", 200))
        // 频道存在但预览关：有频道信息、无消息块。
        assertEquals(TgParser.PageKind.PREVIEW_OFF, TgParser.classify(
            """<meta property="og:title" content="X">
            <div class="tgme_channel_info"><span class="counter_value">1K</span></div>""", 200))
        assertEquals(TgParser.PageKind.UNKNOWN, TgParser.classify("<html>busy</html>", 429))
    }

    @Test fun textOnlyAndDedupe() {
        val html = """
            <div data-post="chan/10"><div class="tgme_widget_message_text">hello</div></div>
            <div data-post="chan/10"><div class="tgme_widget_message_text">dup</div></div>
        """.trimIndent()
        val msgs = TgParser.parseMessages(html, "chan")
        assertEquals(1, msgs.size)
        assertEquals(TgMediaKind.TEXT, msgs[0].kind)
        assertEquals("hello", msgs[0].title)
    }
}

class TgCursorCaseTest {
    @org.junit.Test fun cursorCaseInsensitiveUsername() {
        val html = """<a href="/s/telegram?before=441">older</a>
            <div data-post="telegram/441"><div class="tgme_widget_message_text">x</div></div>"""
        assertEquals(441L, TgParser.parsePage(html, "Telegram").beforeCursor)
    }
}
