package dev.yingzhou.app.cloudpan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebDavBrowseTest {

    private val multistatus = """<?xml version="1.0" encoding="utf-8"?>
<d:multistatus xmlns:d="DAV:">
 <d:response><d:href>/dav/movies/</d:href><d:propstat><d:prop>
  <d:displayname>movies</d:displayname><d:resourcetype><d:collection/></d:resourcetype>
 </d:prop></d:propstat></d:response>
 <d:response><d:href>/dav/movies/%E7%94%B5%E5%BD%B1%20A.mkv</d:href><d:propstat><d:prop>
  <d:displayname>电影 A.mkv</d:displayname><d:getcontentlength>123456</d:getcontentlength>
  <d:getlastmodified>Wed, 17 Dec 2026 00:00:00 GMT</d:getlastmodified><d:resourcetype/>
 </d:prop></d:propstat></d:response>
 <d:response><d:href>https://nas.example.com/dav/movies/电影 A.srt</d:href><d:propstat><d:prop>
  <d:resourcetype/></d:prop></d:propstat></d:response>
 <d:response><d:href>/dav/movies/剧集/</d:href><d:propstat><d:prop>
  <d:resourcetype><d:collection/></d:resourcetype></d:prop></d:propstat></d:response>
</d:multistatus>"""

    @Test fun parseMultiStatusStripsPrefixAndSelf() {
        val files = WebDavClient.parseMultiStatus(multistatus, "/movies", "/dav")
        assertEquals(3, files.size)
        val movie = files.first { it.name == "电影 A.mkv" }
        assertEquals("/movies/电影 A.mkv", movie.path)
        assertEquals(123456L, movie.size)
        assertTrue(movie.isMedia)
        assertFalse(movie.isDir)
        assertTrue(files.first { it.name == "电影 A.srt" }.isSubtitle)
        assertTrue(files.first { it.name == "剧集" }.isDir)
    }

    @Test fun parseNoNamespaceAndRelativeHref() {
        val xml = """<multistatus><response><href>ep1.mp4</href>
            <propstat><prop><getcontentlength>10</getcontentlength></prop></propstat></response>
            </multistatus>"""
        val files = WebDavClient.parseMultiStatus(xml, "/shows")
        assertEquals(1, files.size)
        assertEquals("/shows/ep1.mp4", files[0].path)
    }

    @Test fun serverPathPrefix() {
        assertEquals("/dav", WebDavClient.serverPathPrefix("https://nas.example.com/dav/"))
        assertEquals("", WebDavClient.serverPathPrefix("https://nas.example.com"))
        assertEquals("", WebDavClient.serverPathPrefix("https://nas.example.com/"))
    }

    @Test fun subtitleMatchesWebDavListing() {
        val files = WebDavClient.parseMultiStatus(multistatus, "/movies", "/dav")
        val sub = SubtitleMatcher.match("电影 A.mkv", files)
        assertEquals("电影 A.srt", sub?.name)
    }
}
