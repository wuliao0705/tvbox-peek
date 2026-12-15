package dev.yingzhou.app.python

// 作者：无聊
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files

class SourceImportFilesTest {
    @Test fun chineseMiddotNamePreserved() {
        val name = "短剧·正经·红果短剧有弹幕.py"
        assertEquals(name, SourceImportFiles.safeName(name))
    }
    @Test fun pathComponentsRemoved() {
        assertEquals("source.py", SourceImportFiles.safeName("../../source.py"))
        assertEquals("source.py", SourceImportFiles.safeName("folder\\source.py"))
    }
    @Test fun controlAndReservedCharactersRemoved() {
        assertEquals("a_b_.py", SourceImportFiles.safeName("a\u0000b?.py"))
    }
    @Test fun missingAndUppercaseExtensionHandled() {
        assertEquals("example.py", SourceImportFiles.safeName("example"))
        assertEquals("EXAMPLE.py", SourceImportFiles.safeName("EXAMPLE.PY"))
    }
    @Test fun copyKeepsEveryByteIncludingLateClass() {
        val dir=Files.createTempDirectory("yz-import").toFile()
        try {
            val bytes=("# padding\n".repeat(5000)+"class Spider: pass\n").toByteArray()
            val dest=File(dir,"input.tmp")
            assertEquals(bytes.size.toLong(),SourceImportFiles.copyBounded(ByteArrayInputStream(bytes),dest))
            assertArrayEquals(bytes,dest.readBytes())
        } finally { dir.deleteRecursively() }
    }
    @Test fun atomicCommitReplacesExistingFileExactly() {
        val dir=Files.createTempDirectory("yz-import").toFile()
        try {
            val dest=File(dir,"source.py").apply { writeText("old") }
            val staged=File(dir,".staged").apply { writeBytes(byteArrayOf(0,1,-1,2)) }
            SourceImportFiles.commit(staged,dest)
            assertArrayEquals(byteArrayOf(0,1,-1,2),dest.readBytes())
            assertFalse(staged.exists())
        } finally { dir.deleteRecursively() }
    }
    @Test fun emptyCopyRejected() {
        val dir=Files.createTempDirectory("yz-import").toFile()
        try {
            try { SourceImportFiles.copyBounded(ByteArrayInputStream(byteArrayOf()),File(dir,"staged")); fail("empty accepted") }
            catch (expected: IllegalArgumentException) { assertTrue(expected.message!!.isNotBlank()) }
        } finally { dir.deleteRecursively() }
    }
    @Test fun oversizedCopyKeepsExistingDestination() {
        val dir=Files.createTempDirectory("yz-import").toFile()
        try {
            val dest=File(dir,"source.py").apply { writeText("existing source") }
            val staged=File(dir,".staged")
            try {
                SourceImportFiles.copyBounded(ByteArrayInputStream(ByteArray(SourceImportFiles.MAX_BYTES.toInt()+1)),staged)
                fail("oversized accepted")
            } catch (expected: IllegalArgumentException) { assertEquals("existing source",dest.readText()) }
        } finally { dir.deleteRecursively() }
    }
}
