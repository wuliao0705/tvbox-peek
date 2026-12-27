package dev.yingzhou.app.jar

import android.content.Context
import com.github.catvod.crawler.Spider
import dalvik.system.DexClassLoader
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Process-wide JAR loader registry (FongMi JarLoader semantics).
 *
 * Guard-native jars (aiwex/wexguard) load a native library in
 * DexNative.<clinit> and register JNI natives against that exact
 * DexNative class. Creating a second DexClassLoader for the same jar
 * (browse / playback / recommendation each had their own) produces a
 * second DexNative class whose native methods are never registered:
 * the .so is already opened by the first class loader, JNI_OnLoad does
 * not run again for the copy, and Init.getSpider fails inside native
 * code, surfacing as ClassNotFoundException for a spider class that
 * demonstrably exists in the jar. One loader + one Init per jar file
 * for the whole process is the only correct shape.
 */
object JarLoaderRegistry {
    private val loaders = ConcurrentHashMap<String, DexClassLoader>()

    /** Cache key: jar files are content-addressed (<digest>.jar). */
    fun key(file: File): String = file.name

    /**
     * Returns the shared loader for [file], creating it and running the
     * jar's Init.init(appContext) exactly once. A failing Init is not
     * cached, so a later retry can succeed.
     */
    fun loader(context: Context, file: File, appContext: Context): DexClassLoader {
        loaders[key(file)]?.let { return it }
        return synchronized(loaders) {
            loaders[key(file)] ?: run {
                val trusted = File(context.filesDir, "subscriptions/resources").canonicalFile
                require(file.canonicalFile.parentFile == trusted) { "JAR不在可信私有目录" }
                check(file.setReadOnly()) { "动态代码只读策略失败" }
                val optimized = File(context.codeCacheDir, "catvod").apply { mkdirs() }
                val dex = DexClassLoader(
                    file.absolutePath, optimized.absolutePath,
                    JarNativeAssets.extract(context, file), context.classLoader,
                )
                // Guard Init/DexNative resolve assets and inner classes
                // through the thread context class loader in places;
                // install the jar loader for Init exactly like FongMi.
                withContextClassLoader(dex) {
                    val init = try {
                        dex.loadClass("com.github.catvod.spider.Init")
                    } catch (_: ClassNotFoundException) {
                        null
                    }
                    init?.getMethod("init", Context::class.java)?.invoke(null, appContext)
                }
                Spider.mContext = appContext
                loaders[key(file)] = dex
                dex
            }
        }
    }

    /** Runs [block] with [loader] as thread context class loader, restoring after. */
    fun <T> withContextClassLoader(loader: ClassLoader?, block: () -> T): T {
        if (loader == null) return block()
        val thread = Thread.currentThread()
        val previous = thread.contextClassLoader
        thread.contextClassLoader = loader
        try {
            return block()
        } finally {
            thread.contextClassLoader = previous
        }
    }
}
