package dev.yingzhou.app.jar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import java.io.File

class JarLoaderRegistryTest {
    @Test
    fun keyIsContentAddressedFileName() {
        assertEquals("abc123.jar", JarLoaderRegistry.key(File("/x/y/abc123.jar")))
    }

    @Test
    fun contextClassLoaderInstalledAndRestored() {
        val thread = Thread.currentThread()
        val previous = thread.contextClassLoader
        val marker = object : ClassLoader(previous) {}
        val seen = JarLoaderRegistry.withContextClassLoader(marker) {
            thread.contextClassLoader
        }
        assertSame(marker, seen)
        assertSame(previous, thread.contextClassLoader)
    }

    @Test
    fun contextClassLoaderRestoredOnFailure() {
        val thread = Thread.currentThread()
        val previous = thread.contextClassLoader
        val marker = object : ClassLoader(previous) {}
        runCatching {
            JarLoaderRegistry.withContextClassLoader(marker) { error("boom") }
        }
        assertSame(previous, thread.contextClassLoader)
    }
}
