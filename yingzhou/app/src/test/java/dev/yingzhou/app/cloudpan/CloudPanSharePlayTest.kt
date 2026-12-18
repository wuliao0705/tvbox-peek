package dev.yingzhou.app.cloudpan

import dev.yingzhou.app.ui.htmlzone.HtmlMagnetRules
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 盘链页网盘播放失败修复：容量/串台/百度转存/磁力直达的纯逻辑回归。 */
class CloudPanSharePlayTest {

    @Test
    fun `夸克capacity limit占位符诊断为空间不足人话`() {
        val e = QuarkShareClient.diagnose(400, "capacity limit[{0}]")
        assertEquals(CloudPanDiagnosis.STORAGE_FULL, e.diagnosis)
        assertTrue(e.message!!.contains("空间不足"))
        assertTrue(e.message!!.contains("映舟转存"))
        assertFalse(e.message!!.contains("{0}"))
        assertFalse(e.message!!.contains("capacity"))
        assertFalse(e.message!!.contains("网络连接失败"))
    }

    @Test
    fun `夸克容量字段容错解析`() {
        assertEquals(
            300L,
            QuarkShareClient.parseCapacityFree(
                JSONObject("""{"total_capacity":1000,"use_capacity":700}""")),
        )
        assertEquals(
            42L,
            QuarkShareClient.parseCapacityFree(
                JSONObject("""{"capacity":{"free_capacity":42}}""")),
        )
        assertNull(QuarkShareClient.parseCapacityFree(JSONObject("""{"member_type":1}""")))
    }

    @Test
    fun `夸克选文件路径绑定分享旧路径无绑定`() {
        val list = JSONArray(
            """[{"fid":"f1","file_name":"电影.mkv","size":10,"dir":false,"share_fid_token":"t1"}]""")
        val file = QuarkShareClient.parseShareList(list, "0", "shareA").first()
        val picked = QuarkShareClient.decodePath(file.toCloudPanFile().path)!!
        assertEquals("shareA", picked.shareId)
        assertEquals("f1", picked.fid)
        // 旧版 4 段路径没有分享绑定，resolver 必须拒绝（防串台）。
        val legacy = QuarkShareClient.decodePath("quark:0|f1|t1|f")!!
        assertEquals("", legacy.shareId)
        assertNotEquals("shareA", legacy.shareId)
    }

    @Test
    fun `分享隔离键按分享与提取码区分`() {
        val a = CloudPanShare(CloudPanProvider.QUARK, "https://pan.quark.cn/s/a", "a", "1111")
        val b = CloudPanShare(CloudPanProvider.QUARK, "https://pan.quark.cn/s/b", "b", "1111")
        val a2 = a.copy(extractCode = "2222")
        assertNotEquals(a.cacheKey(), b.cacheKey())
        assertNotEquals(a.cacheKey(), a2.cacheKey())
        assertFalse(a.cacheKey().contains("1111"))
    }

    @Test
    fun `百度夸克路由已登录直连未登录引导登录`() {
        val baidu = CloudPanLinkParser.parse("https://pan.baidu.com/s/1AbCd?pwd=1234")!!
        assertEquals(
            CloudPanResolver.ShareRoute.BAIDU_DIRECT,
            CloudPanResolver.shareRoute(baidu, quarkConfigured = false, baiduConfigured = true))
        assertEquals(
            CloudPanResolver.ShareRoute.NEED_LOGIN,
            CloudPanResolver.shareRoute(baidu, quarkConfigured = true, baiduConfigured = false))
        val quark = CloudPanLinkParser.parse("https://pan.quark.cn/s/q1?pwd=ab12")!!
        assertEquals(
            CloudPanResolver.ShareRoute.QUARK_DIRECT,
            CloudPanResolver.shareRoute(quark, quarkConfigured = true, baiduConfigured = false))
        assertEquals(
            CloudPanResolver.ShareRoute.NEED_LOGIN,
            CloudPanResolver.shareRoute(quark, quarkConfigured = false, baiduConfigured = true))
        val ali = CloudPanLinkParser.parse("https://www.alipan.com/s/abc")!!
        assertEquals(
            CloudPanResolver.ShareRoute.GUIDE,
            CloudPanResolver.shareRoute(ali, quarkConfigured = true, baiduConfigured = true))
    }

    @Test
    fun `百度surl与分享页id解析`() {
        assertEquals("AbCdEf", BaiduShareClient.surlOf("1AbCdEf"))
        assertEquals("AbCd", BaiduShareClient.surlOf("AbCd"))
        val html = """<script>yunData.setData({"shareid":123456,"uk":7890,"bdstoken":"x"});</script>"""
        assertEquals("123456" to "7890", BaiduShareClient.parseSharePageIds(html))
        val html2 = """{"share_id":"42","share_uk":"43"}"""
        assertEquals("42" to "43", BaiduShareClient.parseSharePageIds(html2))
        assertNull(BaiduShareClient.parseSharePageIds("<html>分享已失效</html>"))
    }

    @Test
    fun `百度分享列表与选文件路径绑定`() {
        val list = JSONArray(
            """[{"fs_id":111,"server_filename":"电影.mkv","size":999,"isdir":0,"path":"/合集/电影.mkv"},
                {"fs_id":"222","server_filename":"合集","size":0,"isdir":1,"path":"/合集"},
                {"fs_id":"","server_filename":"坏条目"}]""")
        val files = BaiduShareClient.parseShareList(list, "1ShareA")
        assertEquals(2, files.size)
        assertEquals("111", files[0].fsId)
        assertEquals("/合集", files[0].parentDir)
        assertTrue(files[1].isDir)
        val picked = BaiduShareClient.decodePath(files[0].toCloudPanFile().path)!!
        assertEquals("1ShareA", picked.shareId)
        assertEquals("111", picked.fsId)
        assertEquals("/合集/电影.mkv", picked.path)
        assertNull(BaiduShareClient.decodePath("quark:0|f1|t1|f"))
    }

    @Test
    fun `百度转存复用匹配同名与改名序号`() {
        val own = listOf(
            BaiduShareClient.OwnFile("1", "电影.mkv", 999, false, "/映舟转存/电影.mkv"),
            BaiduShareClient.OwnFile("2", "剧集(1).mkv", 555, false, "/映舟转存/剧集(1).mkv"),
            BaiduShareClient.OwnFile("3", "其它.mkv", 999, false, "/映舟转存/其它.mkv"),
        )
        assertEquals("1", BaiduShareClient.matchTransferred(own, "电影.mkv", 999)?.fsId)
        assertEquals("2", BaiduShareClient.matchTransferred(own, "剧集.mkv", 555)?.fsId)
        assertNull(BaiduShareClient.matchTransferred(own, "电影.mkv", 123))
        assertNull(BaiduShareClient.matchTransferred(own, "不存在.mkv", 999))
    }

    @Test
    fun `百度dlink多形状解析与错误诊断`() {
        assertEquals(
            "https://cdn.example.com/a.mkv",
            BaiduShareClient.parseDlink(
                JSONObject("""{"errno":0,"dlink":[{"fs_id":1,"dlink":"https://cdn.example.com/a.mkv"}]}""")))
        assertEquals(
            "https://cdn.example.com/b.mkv",
            BaiduShareClient.parseDlink(
                JSONObject("""{"errno":0,"list":[{"dlink":"https://cdn.example.com/b.mkv"}]}""")))
        assertNull(BaiduShareClient.parseDlink(JSONObject("""{"errno":0,"dlink":[]}""")))

        val full = BaiduShareClient.diagnose(-10, "容量不足")
        assertEquals(CloudPanDiagnosis.STORAGE_FULL, full.diagnosis)
        assertTrue(full.message!!.contains("映舟转存"))
        assertEquals(
            CloudPanDiagnosis.CONFIG_INVALID,
            BaiduShareClient.diagnose(-6, "").diagnosis)
        assertEquals(
            CloudPanDiagnosis.NEED_EXTRACT_CODE,
            BaiduShareClient.diagnose(-9, "").diagnosis)
    }

    @Test
    fun `磁力归一magnet与type声明`() {
        val magnet = "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567&dn=Movie"
        assertEquals(magnet, HtmlMagnetRules.normalize(magnet))
        assertEquals(magnet, HtmlMagnetRules.normalize("看看这个 $magnet 好", "magnet"))
        assertNull(HtmlMagnetRules.normalize("magnet:?xt=urn:btih:xyz"))
        assertNull(HtmlMagnetRules.normalize("https://example.com/a.mkv"))
        assertNull(HtmlMagnetRules.normalize("https://example.com/a.mkv", "quark"))
    }
}
