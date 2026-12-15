package dev.yingzhou.app.cloudpan

import dev.yingzhou.app.player.DownloadCachePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudPanGuideTest {

    @Test fun `转存引导按配置状态分步`() {
        val share = CloudPanLinkParser.parse("https://pan.quark.cn/s/q123 提取码: xy12")!!
        val unconfigured = CloudPanTransferGuide.steps(share, false, false)
        assertTrue(unconfigured.first().contains("不能免登录直连"))
        assertTrue(unconfigured.any { it.contains("一键配置") })
        val alist = CloudPanTransferGuide.steps(share, false, true)
        assertTrue(alist.any { it.contains("AList") && it.contains("文件路径") })
        assertTrue(alist.first().contains("xy12"))
    }

    @Test fun `直连诊断区分登录页与真直链`() {
        val html = CloudPanTransferGuide.diagnoseDirect(200, "text/html; charset=utf-8", false)
        assertFalse(html.playable)
        assertEquals(CloudPanDiagnosis.UNSUPPORTED_DIRECT, html.diagnosis)

        val seekable = CloudPanTransferGuide.diagnoseDirect(206, "video/mp4", true)
        assertTrue(seekable.playable); assertTrue(seekable.seekable)

        val noRange = CloudPanTransferGuide.diagnoseDirect(200, "video/x-matroska", false)
        assertTrue(noRange.playable); assertFalse(noRange.seekable)
        assertTrue(noRange.advice.contains("Range"))
    }

    @Test fun `直连诊断状态码映射不误判付费`() {
        assertEquals(CloudPanDiagnosis.CONFIG_INVALID,
            CloudPanTransferGuide.diagnoseDirect(403, "text/html", false).diagnosis)
        assertTrue(CloudPanTransferGuide.diagnoseDirect(403, "", false).advice.contains("签名过期"))
        assertEquals(CloudPanDiagnosis.SHARE_EXPIRED,
            CloudPanTransferGuide.diagnoseDirect(404, "", false).diagnosis)
        assertEquals(CloudPanDiagnosis.RATE_LIMITED,
            CloudPanTransferGuide.diagnoseDirect(429, "", false).diagnosis)
    }

    @Test fun `画中画比例夹在系统允许范围`() {
        assertEquals(1920 to 1080, DownloadCachePolicy.pipAspect(1920, 1080))
        assertEquals(239 to 100, DownloadCachePolicy.pipAspect(4000, 1000))
        assertEquals(100 to 239, DownloadCachePolicy.pipAspect(1000, 4000))
        assertEquals(16 to 9, DownloadCachePolicy.pipAspect(0, 0))
    }
}
