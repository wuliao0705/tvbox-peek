package dev.yingzhou.app.reader.sync

import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** All responses are synthetic; this suite never opens a socket or uses an account. */
class ReadingWebDavCompatibilityTest {
    private fun response(request: Request, code: Int, body: String = "") = Response.Builder()
        .request(request).protocol(Protocol.HTTP_1_1).code(code).message("mock")
        .body(body.toResponseBody(null)).build()

    private fun listing(href: String = "/dav/Yingzhou/Reading/") = """
        <?xml version="1.0"?><d:multistatus xmlns:d="DAV:">
        <d:response><d:href>$href</d:href><d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
        </d:multistatus>
    """.trimIndent()

    @Test fun missingConfiguredCollectionProbesRootAndReportsFirstConnect() {
        val seen = mutableListOf<Request>()
        val dav = ReadingWebDav(ReadingDavConfig("https://dav.invalid/dav/", "synthetic", "not-a-secret")) { req ->
            seen += req
            if (seen.size == 1) response(req, 404) else response(req, 207, listing("/dav/"))
        }
        assertTrue(kotlinx.coroutines.runBlocking { dav.verify() })
        assertEquals(2, seen.size)
        assertTrue(seen.all { it.method == "PROPFIND" })
        assertEquals("1", seen[0].header("Depth"))
        assertEquals("0", seen[1].header("Depth"))
        assertEquals("https://dav.invalid/dav/", seen[1].url.toString())
        assertEquals(null, seen[0].header("Cookie"))
    }

    @Test fun listReturnsEmptyWithoutCreatingCollection() {
        val seen = mutableListOf<Request>()
        val dav = ReadingWebDav(ReadingDavConfig("https://dav.invalid/dav/", "synthetic", "x")) { req ->
            seen += req
            if (seen.size == 1) response(req, 404) else response(req, 207, listing("/dav/"))
        }
        assertTrue(kotlinx.coroutines.runBlocking { dav.list() }.isEmpty())
        assertTrue(seen.none { it.method == "MKCOL" || it.method == "PUT" })
    }

    @Test fun existingListingFiltersCollectionsAndKeepsDirectNamedBackups() {
        val body = """<d:multistatus xmlns:d="DAV:">
            <d:response><d:href>/dav/Yingzhou/Reading/</d:href><d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
            <d:response><d:href>/dav/Yingzhou/Reading/reading-1700000000-12345678-1234-1234-1234-123456789abc.json</d:href><d:propstat><d:prop><d:resourcetype/><d:getcontentlength>12</d:getcontentlength></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
            <d:response><d:href>https://evil.invalid/reading-1700000000-12345678-1234-1234-1234-123456789abd.json</d:href><d:propstat><d:prop><d:resourcetype/><d:getcontentlength>12</d:getcontentlength></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
        </d:multistatus>"""
        val dav = ReadingWebDav(ReadingDavConfig("https://dav.invalid/dav/", "synthetic", "x")) { req -> response(req, 207, body) }
        val result = kotlinx.coroutines.runBlocking { dav.list() }
        assertEquals(1, result.size)
        assertEquals(12L, result.single().size)
        assertTrue(result.single().name.startsWith("reading-"))
    }

    @Test fun authenticationFailureDoesNotRetryOrLeakToCookie() {
        val seen = mutableListOf<Request>()
        val dav = ReadingWebDav(ReadingDavConfig("https://dav.invalid/dav/", "synthetic", "x")) { req ->
            seen += req
            response(req, 401)
        }
        val failure = runCatching { kotlinx.coroutines.runBlocking { dav.list() } }.exceptionOrNull()
        assertTrue(failure is ReadingSyncException)
        assertEquals(1, seen.size)
        assertFalse(seen.single().header("Cookie")?.contains("synthetic") == true)
    }

    @Test fun missingCollectionDoesNotHideRootAuthenticationFailure() {
        val seen = mutableListOf<Request>()
        val dav = ReadingWebDav(ReadingDavConfig("https://dav.invalid/dav/", "synthetic", "x")) { req ->
            seen += req
            if (seen.size == 1) response(req, 404) else response(req, 401)
        }
        val failure = runCatching { kotlinx.coroutines.runBlocking { dav.verify() } }.exceptionOrNull()
        assertTrue(failure is ReadingSyncException)
        assertEquals(2, seen.size)
        assertEquals("WebDAV认证失败，请检查账号及目录权限", failure?.message)
        assertTrue(seen.none { it.method == "MKCOL" || it.method == "PUT" })
    }

    @Test fun malformed207HtmlAndExternalEntityAreRejected() {
        val html = ReadingWebDav(ReadingDavConfig("https://dav.invalid/dav/", "synthetic", "x")) { req -> response(req, 207, "<html>login</html>") }
        assertTrue(runCatching { kotlinx.coroutines.runBlocking { html.list() } }.isFailure)
        val xml = "<!DOCTYPE x [<!ENTITY e SYSTEM 'file:///etc/passwd'>]><d:multistatus xmlns:d=\"DAV:\">&e;</d:multistatus>"
        val entity = ReadingWebDav(ReadingDavConfig("https://dav.invalid/dav/", "synthetic", "x")) { req -> response(req, 207, xml) }
        assertTrue(runCatching { kotlinx.coroutines.runBlocking { entity.list() } }.isFailure)
    }

    @Test fun listingTooLargeFailsWithoutReturningPartialResults() {
        val huge = "<d:multistatus xmlns:d=\"DAV:\">" + " ".repeat(1024 * 1024 + 1) + "</d:multistatus>"
        val dav = ReadingWebDav(ReadingDavConfig("https://dav.invalid/dav/", "synthetic", "x")) { req -> response(req, 207, huge) }
        assertTrue(runCatching { kotlinx.coroutines.runBlocking { dav.list() } }.isFailure)
    }
}
