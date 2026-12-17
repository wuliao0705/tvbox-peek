package dev.yingzhou.app.jar

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpiderHostServicesTest {

    private fun element(json: String) = JsonParser.parseString(json)

    @Test fun parseRequestGetWithObjectHeaders() {
        val spec = SpiderHostServices.parseRequest(element(
            """{"url":"https://example.com/a","headers":{"User-Agent":"UA","Referer":"https://example.com/"}}"""))
        assertEquals("GET", spec?.method)
        assertEquals("UA", spec?.headers?.get("User-Agent"))
        assertNull(spec?.body)
    }

    @Test fun parseRequestPostDataObjectAndStringHeaders() {
        val spec = SpiderHostServices.parseRequest(element(
            """{"url":"https://example.com/api","headers":"{\"Content-Type\":\"application/json\"}","data":{"id":1}}"""))
        assertEquals("POST", spec?.method)
        assertEquals("""{"id":1}""", spec?.body)
        assertEquals("application/json", spec?.contentType)
    }

    @Test fun parseRequestFormData() {
        val spec = SpiderHostServices.parseRequest(element(
            """{"url":"https://example.com/api","method":"POST","headers":{"Content-Type":"application/x-www-form-urlencoded"},"data":{"a":"b c"}}"""))
        assertEquals("a=b+c", spec?.body)
    }

    @Test fun parseRequestRejectsNonHttp() {
        assertNull(SpiderHostServices.parseRequest(element("""{"url":"file:///etc/passwd"}""")))
        assertNull(SpiderHostServices.parseRequest(element("""{"method":"GET"}""")))
        assertNull(SpiderHostServices.parseRequest(element(""" "file:///etc/passwd" """)))
        assertEquals("https://example.com", SpiderHostServices.parseRequest(element(""" "https://example.com" """))?.url)
    }

    @Test fun responseElementHasRedundantFields() {
        val obj = SpiderHostServices.responseElement(200, "hello", mapOf("X-A" to "1"),
            "https://example.com/")
        assertEquals(200, obj.get("code").asInt)
        assertEquals(200, obj.get("status").asInt)
        assertEquals("hello", obj.get("content").asString)
        assertEquals("hello", obj.get("body").asString)
        assertEquals("1", obj.getAsJsonObject("headers").get("X-A").asString)
    }

    @Test fun webParseResultDualHeaderKeys() {
        val obj = JsonParser.parseString(SpiderHostServices.webParseResult(
            "https://cdn.example.com/a.m3u8", mapOf("Referer" to "https://example.com/"))).asJsonObject
        assertEquals("https://cdn.example.com/a.m3u8", obj.get("url").asString)
        assertEquals(0, obj.get("parse").asInt)
        assertTrue(obj.has("header") && obj.has("headers"))
    }

    @Test fun parseHeadersJsonTolerant() {
        assertEquals(mapOf("Referer" to "https://example.com/"),
            SpiderHostServices.parseHeadersJson("""{"Referer":"https://example.com/"}"""))
        assertTrue(SpiderHostServices.parseHeadersJson("").isEmpty())
        assertTrue(SpiderHostServices.parseHeadersJson("not json").isEmpty())
    }
}
