package dev.yingzhou.app

import dev.yingzhou.app.data.readTextBounded
import dev.yingzhou.app.data.stringBounded
import dev.yingzhou.app.diagnostics.RecordingHandler
import dev.yingzhou.app.player.SubtitleCues
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException

/** 稳定性线回归：不可信输入（字幕/响应体/文件）不得崩溃或 OOM，崩溃须走恢复页。 */
class StabilityGuardTest {

    @Test fun subtitleHugeTimestampDoesNotCrash() {
        val srt = "1\n99999999999999999999:00:00,000 --> 99999999999999999999:00:01,000\nhello\n"
        assertTrue(SubtitleCues.parse(srt).isEmpty())
        val vtt = "WEBVTT\n\n99999999999999999999:00:00.000 --> 99999999999999999999:00:01.000\nhello\n"
        assertTrue(SubtitleCues.parse(vtt).isEmpty())
    }

    @Test fun subtitleAssMissingColumnsDoesNotCrash() {
        val ass = """
            [Events]
            Format: Layer, Style, Text
            Dialogue: 0,Default,hello
        """.trimIndent()
        assertTrue(SubtitleCues.parse(ass).isEmpty())
    }

    @Test fun subtitleNormalStillParses() {
        val srt = "1\n00:00:01,000 --> 00:00:02,500\nhello\n"
        val cues = SubtitleCues.parse(srt)
        assertEquals(1, cues.size)
        assertEquals(1000L, cues[0].startMs)
        assertEquals("hello", cues[0].text)
    }

    @Test fun boundedBodyRejectsOversize() {
        val body = "x".repeat(4096).toResponseBody("text/plain".toMediaType())
        try {
            body.stringBounded(1024)
            fail("oversize body must throw")
        } catch (_: IOException) {
            // expected: caller network-failure path handles it
        }
        val ok = "hello".toResponseBody("text/plain".toMediaType())
        assertEquals("hello", ok.stringBounded(1024))
        assertEquals("", null.stringBounded(1024))
    }

    @Test fun boundedFileReadRejectsOversize() {
        assertNull(ByteArrayInputStream(ByteArray(4096)).readTextBounded(1024))
        assertEquals(
            "abc",
            ByteArrayInputStream("abc".toByteArray()).readTextBounded(1024),
        )
    }

    @Test fun recordingHandlerRecoveryTerminatesWithoutOriginal() {
        val steps = mutableListOf<String>()
        val handler = RecordingHandler(
            Thread.UncaughtExceptionHandler { _, _ -> steps += "original" },
            { _, _ -> steps += "write" },
            { steps += "terminate" },
            recover = { _, _ -> steps += "recover"; true },
        )
        handler.uncaughtException(Thread.currentThread(), Error("boom"))
        assertEquals(listOf("write", "recover", "terminate"), steps)
    }

    @Test fun recordingHandlerRecoveryFailureFallsBackToOriginal() {
        val steps = mutableListOf<String>()
        val handler = RecordingHandler(
            Thread.UncaughtExceptionHandler { _, _ -> steps += "original" },
            { _, _ -> steps += "write" },
            { steps += "terminate" },
            recover = { _, _ -> throw IllegalStateException("no activity") },
        )
        handler.uncaughtException(Thread.currentThread(), Error("boom"))
        assertEquals(listOf("write", "original"), steps)
    }
}
