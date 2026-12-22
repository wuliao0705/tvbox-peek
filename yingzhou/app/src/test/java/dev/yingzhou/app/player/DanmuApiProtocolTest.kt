package dev.yingzhou.app.player

import org.junit.Assert.assertEquals
import org.junit.Test

/** 弹幕自定义接口协议自动识别：服务基址走匹配链，直链文件原样保留。 */
class DanmuApiProtocolTest {

    @Test fun serviceBaseStaysDanmuApi() {
        assertEquals(DanmuApi.Protocol.DANMU_API,
            DanmuApi.detectProtocol("http://127.0.0.1:9321"))
        assertEquals(DanmuApi.Protocol.DANMU_API,
            DanmuApi.detectProtocol("https://danmu.example.com/token"))
        // 分享的完整 fongmi 接口链接仍是服务基址，归一截到部署前缀。
        assertEquals(DanmuApi.Protocol.DANMU_API,
            DanmuApi.detectProtocol("https://danmu.example.com/api/v2/fongmi/danmaku?name=x&episode=1"))
        assertEquals("https://danmu.example.com",
            DanmuApi.normalizeServiceInput("https://danmu.example.com/api/v2/fongmi/danmaku?name=x"))
        assertEquals("http://127.0.0.1:9321",
            DanmuApi.normalizeServiceInput("127.0.0.1:9321/"))
    }

    @Test fun directFilesDetectedAndPreserved() {
        assertEquals(DanmuApi.Protocol.DIRECT_XML,
            DanmuApi.detectProtocol("https://comment.bilibili.com/123456.xml"))
        assertEquals(DanmuApi.Protocol.DIRECT_XML,
            DanmuApi.detectProtocol("https://api.bilibili.com/x/v1/dm/list.so?oid=123"))
        assertEquals(DanmuApi.Protocol.DIRECT_JSON,
            DanmuApi.detectProtocol("https://example.com/danmaku/ep1.json"))
        assertEquals(DanmuApi.Protocol.DIRECT_XML,
            DanmuApi.detectProtocol("https://danmu.example.com/api/v2/comment/987?format=xml"))
        assertEquals(DanmuApi.Protocol.DIRECT_JSON,
            DanmuApi.detectProtocol("https://danmu.example.com/api/v2/comment/987?format=json"))
        // 直链保存不得剥查询串与 comment 路径（旧 normalizeBase 会剥成废址）。
        assertEquals("https://danmu.example.com/api/v2/comment/987?format=json",
            DanmuApi.normalizeServiceInput("https://danmu.example.com/api/v2/comment/987?format=json"))
        assertEquals("https://comment.bilibili.com/123456.xml",
            DanmuApi.normalizeServiceInput("comment.bilibili.com/123456.xml"))
        assertEquals("http://127.0.0.1:9321/ep1.json",
            DanmuApi.normalizeServiceInput("127.0.0.1:9321/ep1.json"))
    }

    @Test fun tokenPrefixPreservedInProbeAndMatchUrls() {
        // 公网实例带 token 路径段：探活/匹配 URL 必须保留前缀再拼 api，
        // 真机实证该形态服务端可达（search 返回 success）。
        assertEquals(
            "https://dm.example.xyz/6996/api/v2/search/anime?keyword=test",
            DanmuApi.searchAnimeUrl("https://dm.example.xyz/6996", "test"))
        assertEquals(
            "https://dm.example.xyz/6996/api/v2/fongmi/danmaku?name=%E4%B8%87%E5%A6%96%E5%9B%BE%E5%BD%95%E4%BC%A0&episode=%E7%AC%AC1%E9%9B%86",
            DanmuApi.fongmiUrl("https://dm.example.xyz/6996/", "万妖图录传", "第1集"))
    }

    @Test fun failureMessagesDistinguishLocalAndPublic() {
        val refused = java.net.ConnectException("refused")
        org.junit.Assert.assertTrue(
            DanmuApi.describeFailure(refused, DanmuApi.LOCAL_BASE).contains("danmu-api-android"))
        org.junit.Assert.assertTrue(
            DanmuApi.describeFailure(refused, "https://dm.example.xyz/6996").contains("检查地址"))
        org.junit.Assert.assertTrue(
            DanmuApi.describeFailure(Exception("弹幕接口 HTTP 403"), "https://dm.example.xyz/6996")
                .contains("403"))
    }

    @Test fun invalidInputRejected() {
        assertEquals("", DanmuApi.normalizeServiceInput(""))
        assertEquals("", DanmuApi.normalizeServiceInput("notahost"))
    }
}
