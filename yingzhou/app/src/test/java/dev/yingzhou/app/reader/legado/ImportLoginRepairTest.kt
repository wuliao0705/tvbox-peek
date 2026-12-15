package dev.yingzhou.app.reader.legado

import dev.yingzhou.app.reader.legado.account.*
import dev.yingzhou.app.ui.reader.ReadingImportNetwork
import dev.yingzhou.app.ui.reader.importText
import dev.yingzhou.app.ui.reader.readImportBytes
import kotlinx.coroutines.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress
import java.nio.file.Files

/** Offline-only regression coverage for the production import and account-safety primitives. */
class ImportLoginRepairTest {
    private fun row(name: String = "Fixture", url: String = "https://fixture.example/") =
        parseReadingJson("""{"bookSourceName":"$name","bookSourceUrl":"$url","bookSourceType":0,"searchUrl":"/search","customUnknown":{"preserved":true}}""").rows.single()

    private fun expectFailure(block: () -> Unit) {
        assertTrue("expected rejection", runCatching(block).isFailure)
    }

    @Test fun validObjectAndUnknownRuleFieldsArePreserved() {
        val row = row()
        assertEquals("Fixture", row.source.name)
        assertTrue(row.json.contains("customUnknown"))
    }

    @Test fun duplicateOriginsUseLastEntryAndReportCount() {
        val batch = parseReadingJson("[${row("Old").json},${row("New").json}]")
        assertEquals(1, batch.rows.size)
        assertEquals("New", batch.rows.single().source.name)
        assertEquals(1, batch.duplicates)
    }

    @Test fun invalidTypesMalformedJsonDuplicateKeysAndTrailingDataAreRejected() {
        expectFailure { parseReadingJson(row().json.replace("\"bookSourceType\":0", "\"bookSourceType\":9")) }
        expectFailure { parseReadingJson("[{\"bookSourceName\":") }
        expectFailure { parseReadingJson("{\"a\":1,\"a\":2}") }
        expectFailure { parseReadingJson("${row().json} ${row().json}") }
        expectFailure { parseReadingJson("[]") }
    }

    @Test fun itemAndByteLimitsAreRejectedBeforeCommit() {
        expectFailure { parseReadingJson(" ".repeat(IMPORT_BYTES + 1)) }
        expectFailure { parseReadingJson(List(IMPORT_COUNT + 1) { row().json }.joinToString(",", "[", "]")) }
    }

    @Test fun archiveCanImportAgainEditAndDelete() = runBlocking {
        val dir = Files.createTempDirectory("reading-archive-fixture").toFile()
        try {
            val archive = ImportArchive(dir)
            val first = row()
            val old = mapOf(first.source.id to first)
            archive.replace(emptyMap(), old)
            assertEquals(first.json, archive.load().values.single().json)
            val edited = row("Edited")
            val next = mapOf(edited.source.id to edited)
            archive.replace(old, next)
            assertEquals("Edited", archive.load().values.single().source.name)
            archive.replace(next, emptyMap())
            assertTrue(archive.load().isEmpty())
        } finally { dir.deleteRecursively() }
    }

    @Test fun staleOrCorruptedArchiveNeverOverwritesCurrentData() = runBlocking {
        val dir = Files.createTempDirectory("reading-archive-integrity").toFile()
        try {
            val archive = ImportArchive(dir)
            val first = row()
            val original = mapOf(first.source.id to first)
            archive.replace(emptyMap(), original)
            val before = dir.resolve("sources.dat").readBytes()
            expectFailure { runBlocking { archive.replace(emptyMap(), emptyMap()) } }
            assertArrayEquals(before, dir.resolve("sources.dat").readBytes())
            val corrupt = before.copyOf().also { it[8] = (it[8].toInt() xor 1).toByte() }
            dir.resolve("sources.dat").writeBytes(corrupt)
            expectFailure { archive.load() }
            assertArrayEquals(corrupt, dir.resolve("sources.dat").readBytes())
        } finally { dir.deleteRecursively() }
    }

    @Test fun importUrlValidationRejectsPrivateAddressesCredentialsAndCrossHostRedirects() {
        expectFailure { ReadingImportNetwork.checked("http://127.0.0.1/book.json") }
        expectFailure { ReadingImportNetwork.checked("http://10.0.0.8/book.json") }
        expectFailure { ReadingImportNetwork.checked("https://user:pass@fixture.example/book.json") }
        val public = ReadingImportNetwork.checked("https://fixture.example/book.json")
        expectFailure { ReadingImportNetwork.redirect(public, "https://other.fixture.example/book.json") }
        assertTrue(ReadingImportNetwork.publicAddress(InetAddress.getByName("192.0.2.1")).not())
    }

    @Test fun fileBytesAreBoundedAndUtf8IsStrict() {
        assertEquals("ok", byteArrayOf(111, 107).importText())
        expectFailure { byteArrayOf(0xc3.toByte(), 0x28).importText() }
        expectFailure { readImportBytes(ByteArray(IMPORT_BYTES + 1).inputStream(), false) }
    }

    @Test fun loginUrlResolutionRejectsEmbeddedCredentials() {
        assertEquals("https://fixture.example/login", SourceLoginRules.url("/login", "https://fixture.example/base/"))
        assertNull(SourceLoginRules.url("https://user:pass@fixture.example/", "https://fixture.example/"))
    }

    @Test fun loginPagesAreScopedToTheSameSourceAndRevision() {
        assertFalse(SourceLoginRules.canOpen("source-a", ReadingPage(1, "source-b", "https://fixture.example", "fixture")))
        assertTrue(SourceLoginRules.canOpen("source-a", null))
        val version = SourceLoginRules.ReadVersion(3, 5, 7)
        assertTrue(version.current(3, 5, 7, false))
        assertFalse(version.current(4, 5, 7, false))
        assertFalse(version.current(3, 5, 7, true))
    }

    @Test fun cookiesAreScopedToTheirHost() {
        val root = JSONObject()
        SourceCookiePolicy.set(root, "https://a.fixture.example/".toHttpUrl(), "sid=synthetic; Path=/; Secure")
        assertEquals("sid=synthetic", SourceCookiePolicy.header(root, "https://a.fixture.example/".toHttpUrl()))
        assertEquals("", SourceCookiePolicy.header(root, "https://b.fixture.example/".toHttpUrl()))
    }

    @Test fun clearingFormCredentialsPreservesCookieAndHeaderState() {
        val root = JSONObject().put("values", JSONObject()
            .put("__loginInfo", "{\"user\":\"synthetic\"}")
            .put("__loginHeader", "{\"X-Test\":\"ok\"}"))
        assertTrue(SourceLoginInfo.hasSaved(root.getJSONObject("values").getString("__loginInfo")))
        SourceLoginInfo.clear(root)
        val values = root.getJSONObject("values")
        assertFalse(values.has("__loginInfo"))
        assertTrue(values.has("__loginHeader"))
        assertFalse(SourceLoginInfo.hasSaved("{}"))
    }
}
