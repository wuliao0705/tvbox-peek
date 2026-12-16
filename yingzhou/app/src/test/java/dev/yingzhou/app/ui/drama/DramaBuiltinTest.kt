package dev.yingzhou.app.ui.drama

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DramaBuiltinTest {
    @Test fun builtinMarkerRecognizedWithoutHongguo() {
        val file = File.createTempFile("builtin_drama", ".py")
        try {
            file.writeText("# 映舟内置短剧 · 精选\nclass Spider: pass\n")
            val found = DramaRules.inspect(file)
            assertEquals(DramaRules.BUILTIN, found?.first)
            assertTrue(DramaRules.isBuiltin(found!!.first))
        } finally {
            file.delete()
        }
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
