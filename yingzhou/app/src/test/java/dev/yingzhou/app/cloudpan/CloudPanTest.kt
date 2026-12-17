package dev.yingzhou.app.cloudpan

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudPanTest {

@Test
fun `识别阿里分享带提取码文案`() {
val share = CloudPanLinkParser.parse("链接: https://www.alipan.com/s/abc123XYZ 提取码: a1b2")
assertNotNull(share)
assertEquals(CloudPanProvider.ALIYUN, share!!.provider)
assertEquals("abc123XYZ", share.shareId)
assertEquals("a1b2", share.extractCode)
}

@Test
fun `识别夸克百度115天翼123分享`() {
assertEquals(CloudPanProvider.QUARK,
CloudPanLinkParser.parse("https://pan.quark.cn/s/q123?pwd=xy12")!!.provider)
assertEquals("xy12",
CloudPanLinkParser.parse("https://pan.quark.cn/s/q123?pwd=xy12")!!.extractCode)
val baidu = CloudPanLinkParser.parse("https://pan.baidu.com/s/1AbCdEf?pwd=1234")!!
assertEquals(CloudPanProvider.BAIDU, baidu.provider)
assertEquals("1AbCdEf", baidu.shareId)
assertEquals(CloudPanProvider.PAN115,
CloudPanLinkParser.parse("https://115.com/s/swxyz?password=9999")!!.provider)
assertEquals(CloudPanProvider.TIANYI,
CloudPanLinkParser.parse("https://cloud.189.cn/t/AbC123 访问码: 88aa")!!.provider)
assertEquals(CloudPanProvider.PAN123,
CloudPanLinkParser.parse("https://www.123pan.com/s/p12345")!!.provider)
assertEquals(CloudPanProvider.UC,
CloudPanLinkParser.parse("https://drive.uc.cn/s/u123?pwd=zz99")!!.provider)
}

@Test
fun `非网盘链接不识别`() {
assertNull(CloudPanLinkParser.parse("https://example.com/video.mp4"))
assertNull(CloudPanLinkParser.parse("随便一段文字"))
assertNull(CloudPanLinkParser.parse(""))
}

@Test
fun `提取码补进链接`() {
val share = CloudPanLinkParser.parse("https://pan.quark.cn/s/q123 提取码: xy12")!!
assertEquals("https://pan.quark.cn/s/q123?pwd=xy12", CloudPanLinkParser.urlWithExtractCode(share))
}

@Test
fun `一键配置JSON含别名与未知键`() {
val result = CloudPanConfigImport.parse(
"""{"alist_url":"http://192.168.1.2:5244","alist_token":"t1","quark_cookie":"c1","unknown_key":"x"}""")
assertEquals("http://192.168.1.2:5244", result.values["alist_server"])
assertEquals("t1", result.values["alist_token"])
assertEquals("c1", result.values["quark_cookie"])
assertEquals(listOf("unknown_key"), result.unknownKeys)
}

@Test
fun `一键配置键值行与嵌套`() {
val lines = CloudPanConfigImport.parse("aliyun_refresh_token=rt1\n# 注释\nwebdav_server: https://dav.example.com")
assertEquals("rt1", lines.values["aliyun_refresh_token"])
assertEquals("https://dav.example.com", lines.values["webdav_server"])
val nested = CloudPanConfigImport.parse("""{"pan":{"115_cookie":"c115"}}""")
assertEquals("c115", nested.values["pan115_cookie"])
}

@Test
fun `AList路径归一与列表直链解析`() {
assertEquals("/夸克/电影.mkv", AListClient.normalizePath("夸克/电影.mkv"))
assertEquals("/夸克/电影.mkv",
AListClient.normalizePath("http://192.168.1.2:5244/d/%E5%A4%B8%E5%85%8B/%E7%94%B5%E5%BD%B1.mkv"))
val data = JSONObject("""{"content":[{"name":"电影.mkv","size":123,"is_dir":false},
{"name":"字幕.srt","size":10,"is_dir":false},{"name":"子目录","size":0,"is_dir":true}]}""")
val files = AListClient.parseList(data, "/夸克")
assertEquals(3, files.size)
assertTrue(files[0].isVideo)
assertTrue(files[1].isSubtitle)
assertTrue(files[2].isDir)
val (url, headers) = AListClient.parseLink(
JSONObject("""{"raw_url":"https://cdn.example.com/a.mkv","header":{"Referer":["https://pan.example.com"]}}"""))
assertEquals("https://cdn.example.com/a.mkv", url)
assertEquals("https://pan.example.com", headers["Referer"])
}

@Test
fun `WebDAV直链带鉴权头`() {
val (url, headers) = WebDavLink.build("https://dav.example.com/", "user", "pass", "/电影/第 1 集.mkv")
assertTrue(url.startsWith("https://dav.example.com/"))
assertTrue(url.endsWith(".mkv"))
assertTrue(headers["Authorization"]!!.startsWith("Basic "))
}

@Test
fun `字幕按集数与同名匹配`() {
val files = listOf(
CloudPanFile("Show.S01E02.mkv", "/Show.S01E02.mkv"),
CloudPanFile("Show.S01E01.chs.srt", "/Show.S01E01.chs.srt"),
CloudPanFile("Show.S01E02.chs.ass", "/Show.S01E02.chs.ass"),
CloudPanFile("Other.srt", "/Other.srt"),
)
assertEquals("Show.S01E02.chs.ass", SubtitleMatcher.match("Show.S01E02.mkv", files)!!.name)
assertNull(SubtitleMatcher.match("Movie.2024.mkv", listOf(CloudPanFile("Other.srt", "/Other.srt"))))
}

@Test
fun `AList错误诊断分类`() {
assertEquals(CloudPanDiagnosis.CONFIG_INVALID, AListClient.diagnose("token is invalid").diagnosis)
assertEquals(CloudPanDiagnosis.SHARE_EXPIRED, AListClient.diagnose("object not found").diagnosis)
assertEquals(CloudPanDiagnosis.NEED_EXTRACT_CODE, AListClient.diagnose("password required").diagnosis)
}

@Test
fun `提取码补链fragment与尾标点与媒体扩展`() {
val share = CloudPanLinkParser.parse("【电影】https://pan.quark.cn/s/q123#frag 提取码: ab12")!!
assertEquals("ab12", share.extractCode)
val url = CloudPanLinkParser.urlWithExtractCode(share)
assertTrue(url.indexOf("pwd=ab12") in 1 until url.indexOf("#frag"))
// 链接后提取码优先于标题里的密码字样
val share2 = CloudPanLinkParser.parse("密码:zzzz 剧情 https://pan.quark.cn/s/q9 提取码: wxyz")!!
assertEquals("wxyz", share2.extractCode)
assertTrue(CloudPanFile("a.iso", "/a.iso").isVideo)
assertTrue(CloudPanFile("a.opus", "/a.opus").isAudio)
assertTrue(CloudPanFile("a.sup", "/a.sup").isSubtitle)
assertEquals(CloudPanProvider.QUARK, CloudPanProvider.fromHost("pan.quark.cn."))
}

@Test
fun `夸克分享列表解析与选文件路径往返`() {
val list = org.json.JSONArray(
"""[{"fid":"f1","file_name":"蜘蛛侠.mkv","size":123,"dir":false,"share_fid_token":"tok|en="},
{"fid":"d1","file_name":"合集","size":0,"dir":true,"share_fid_token":"dt"},
{"fid":"","file_name":"坏条目"}]""")
val files = QuarkShareClient.parseShareList(list, "0")
assertEquals(2, files.size)
assertEquals("蜘蛛侠.mkv", files[0].name)
assertTrue(files[1].isDir)
val picked = QuarkShareClient.decodePath(files[0].toCloudPanFile().path)!!
assertEquals("f1", picked.fid)
assertEquals("tok|en=", picked.shareFidToken)
assertEquals("0", picked.pdirFid)
assertEquals(false, picked.isDir)
assertEquals(null, QuarkShareClient.decodePath("/夸克/蜘蛛侠.mkv"))
}

@Test
fun `夸克错误诊断分类`() {
assertEquals(CloudPanDiagnosis.NEED_EXTRACT_CODE,
QuarkShareClient.diagnose(31001, "passcode error").diagnosis)
assertEquals(CloudPanDiagnosis.SHARE_EXPIRED,
QuarkShareClient.diagnose(41006, "分享已失效").diagnosis)
assertEquals(CloudPanDiagnosis.CONFIG_INVALID,
QuarkShareClient.diagnose(11001, "请先登录").diagnosis)
}
}
