package dev.yingzhou.app.ui.drama

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DramaBuiltinTest {
    @Test fun noBuiltinDramaSourceAnymore() {
        // 内置短剧已删除：只有旧精选标记、无通用方法定义的脚本不再准入。
        val file = File.createTempFile("builtin_drama", ".py")
        try {
            file.writeText("# 映舟内置短剧 · 精选\nclass Spider: pass\n")
            assertNull(DramaRules.inspect(file))
            assertTrue(DramaRules.isLegacyBundledKey("builtin_drama_v1"))
            assertTrue(DramaRules.isLegacyBundledKey("huangguo_drama_v1"))
            assertTrue(!DramaRules.isLegacyBundledKey("local_abc123"))
        } finally {
            file.delete()
        }
    }

    @Test fun importedHuangguoMarkerRecognized() {
        val file = File.createTempFile("huangguo_drama", ".py")
        try {
            file.writeText("# 黄果短剧 · 映舟内置\nclass Spider: pass\n")
            val found = DramaRules.inspect(file)
            assertEquals(DramaRules.YELLOW, found?.first)
            assertTrue(DramaRules.isMarked(found!!.first))
        } finally {
            file.delete()
        }
    }

    @Test fun genericScriptWithHomeAndDetailAdmitted() {
        val file = File.createTempFile("generic_drama", ".py")
        try {
            file.writeText("class Spider:\n    def homeContent(self, filter): pass\n    def detailContent(self, ids): pass\n")
            assertEquals(DramaRules.GENERIC, DramaRules.inspect(file)?.first)
        } finally { file.delete() }
    }

    @Test fun genericScriptWithHomeAndPlayerAdmittedDeepInFile() {
        val file = File.createTempFile("generic_deep", ".py")
        try {
            // 搜索窗放宽：方法定义在文件深处（>4KB 填充之后）也要认。
            file.writeText("# padding\n".repeat(2000) +
                "class Spider:\n    def homeContent(self, filter): pass\n    def playerContent(self, flag, id, vipFlags): pass\n")
            assertEquals(DramaRules.GENERIC, DramaRules.inspect(file)?.first)
        } finally { file.delete() }
    }

    @Test fun homeOnlyOrMentionOnlyStillRejected() {
        val file = File.createTempFile("home_only", ".py")
        try {
            file.writeText("# homeContent detailContent 只是注释提及\nclass Spider:\n    def homeContent(self, filter): pass\n")
            assertNull(DramaRules.inspect(file))
        } finally { file.delete() }
    }

    @Test fun gb18030ScriptDecodedForMarkerAndGeneric() {
        val file = File.createTempFile("gb18030_drama", ".py")
        try {
            val text = "# 黄果短剧\nclass Spider:\n    def homeContent(self, filter): pass\n    def detailContent(self, ids): pass\n"
            file.writeBytes(text.toByteArray(java.nio.charset.Charset.forName("GB18030")))
            assertEquals(DramaRules.YELLOW, DramaRules.inspect(file)?.first)
            assertTrue(DramaRules.decodeScript(file.readBytes()).contains("黄果短剧"))
        } finally { file.delete() }
    }

    @Test fun markedSourcesOutrankGeneric() {
        assertTrue(DramaRules.priority(DramaRules.RED) < DramaRules.priority(DramaRules.GENERIC))
        assertTrue(DramaRules.priority(DramaRules.YELLOW) < DramaRules.priority(DramaRules.GENERIC))
        assertTrue(DramaRules.isMarked(DramaRules.RED))
        assertTrue(!DramaRules.isMarked(DramaRules.GENERIC))
    }

    @Test fun unrelatedScriptStillRejected() {
        val file = File.createTempFile("other", ".py")
        try {
            file.writeText("# 普通影视源\nclass Spider: pass\n")
            assertNull(DramaRules.inspect(file))
        } finally {
            file.delete()
        }
    }
}
