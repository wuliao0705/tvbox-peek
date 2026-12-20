package io.legado.app.help

import android.graphics.Bitmap
import android.webkit.JavascriptInterface
import androidx.annotation.Keep
import androidx.collection.LruCache
import io.legado.app.data.appDb
import io.legado.app.data.entities.Cache
import io.legado.app.model.analyzeRule.QueryTTF
import io.legado.app.utils.ACache
import io.legado.app.utils.memorySize

private val queryTTFMap = LruCache<String, QueryTTF>(4)

/**
 * 最多只缓存50M的数据,防止OOM；小堆设备按堆的 1/8 收紧（下限16M），
 * 避免固定50M在低内存机上占堆比例过高。淘汰只影响源变量/缓存回源。
 */
private val memoryLruCache = object : LruCache<String, Any>(
    minOf(1024 * 1024 * 50, maxOf(1024 * 1024 * 16, (Runtime.getRuntime().maxMemory() / 8).toInt()))
) {

    override fun sizeOf(key: String, value: Any): Int {
        return value.estimatedMemorySize().coerceAtLeast(1)
    }

}

private fun Any?.estimatedMemorySize(): Int {
    val size = when (this) {
        null -> 0L
        is String -> memorySize().toLong()
        is CharSequence -> toString().memorySize().toLong()
        is ByteArray -> size.toLong()
        is Bitmap -> runCatching { allocationByteCount }.getOrElse { rowBytes * height }.toLong()
        is Int, is Float -> 4L
        is Long, is Double -> 8L
        is Boolean, is Byte -> 1L
        is Short, is Char -> 2L
        is Pair<*, *> -> 16L + first.estimatedMemorySize() + second.estimatedMemorySize()
        is Collection<*> -> fold(16L) { acc, item -> acc + item.estimatedMemorySize() }
        is Map<*, *> -> entries.fold(32L) { acc, entry ->
            acc + entry.key.estimatedMemorySize() + entry.value.estimatedMemorySize()
        }
        else -> toString().memorySize().toLong()
    }
    return size.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
}

object AppCacheManager {

    fun put(key: String, queryTTF: QueryTTF) {
        queryTTFMap.put(key, queryTTF)
    }

    fun getQueryTTF(key: String): QueryTTF? {
        return queryTTFMap[key]
    }

    fun clearSourceVariables() {
        memoryLruCache.snapshot().keys.forEach {
            if (it.startsWith("v_")
                || it.startsWith("userInfo_")
                || it.startsWith("loginHeader_")
                || it.startsWith("sourceVariable_")
            ) {
                memoryLruCache.remove(it)
            }
        }
    }

}


@Keep
@Suppress("unused")
object CacheManager {

    /**
     * saveTime 单位为秒
     */
    @JvmOverloads
    fun put(key: String, value: Any, saveTime: Int = 0) {
        val deadline =
            if (saveTime == 0) 0 else System.currentTimeMillis() + saveTime * 1000
        when (value) {
            is ByteArray -> ACache.get().put(key, value, saveTime)
            else -> {
                val valueStr = value.toString()
                putMemory(key, valueStr)
                val cache = Cache(key, valueStr, deadline)
                runCatching { appDb.cacheDao.insert(cache) }
            }
        }
    }

    fun putMemory(key: String, value: Any) {
        memoryLruCache.put(key, value)
    }

    //从内存中获取数据 使用lruCache
    fun getFromMemory(key: String): Any? {
        return memoryLruCache[key]
    }

    fun deleteMemory(key: String) {
        memoryLruCache.remove(key)
    }

    fun get(key: String): String? {
        getFromMemory(key)?.let {
            if (it is String) return it
            // 内存里是数字/布尔等标量时按字符串读，不因类型错位丢缓存
            if (it is Number || it is Boolean) return it.toString()
        }
        // 缓存只是优化：DB 行损坏/过大等任何异常都降级为未命中，绝不崩
        val cache = runCatching { appDb.cacheDao.get(key) }.getOrNull()
        if (cache != null && (cache.deadline == 0L || cache.deadline > System.currentTimeMillis())) {
            return cache.value?.also {
                putMemory(key, it)
            }
        }
        if (cache != null) {
            // 已过期条目顺手清掉，避免每次读都命中死行
            runCatching { appDb.cacheDao.delete(key) }
        }
        return null
    }

    fun get(key: String, onlyDisk: Boolean): String? {
        if (!onlyDisk) {
            return get(key)
        }
        val cache = runCatching { appDb.cacheDao.get(key) }.getOrNull()
        if (cache != null && (cache.deadline == 0L || cache.deadline > System.currentTimeMillis())) {
            return cache.value
        }
        if (cache != null) {
            runCatching { appDb.cacheDao.delete(key) }
        }
        return null
    }

    fun getInt(key: String): Int? {
        getFromMemory(key)?.let {
            if (it is Int) return it
            if (it is Number) return it.toInt()
            if (it is String) return it.toIntOrNull()
        }
        return get(key, true)?.toIntOrNull()
    }

    fun getLong(key: String): Long? {
        getFromMemory(key)?.let {
            if (it is Long) return it
            if (it is Number) return it.toLong()
            if (it is String) return it.toLongOrNull()
        }
        return get(key, true)?.toLongOrNull()
    }

    fun getDouble(key: String): Double? {
        getFromMemory(key)?.let {
            if (it is Double) return it
            if (it is Number) return it.toDouble()
            if (it is String) return it.toDoubleOrNull()
        }
        return get(key, true)?.toDoubleOrNull()
    }

    fun getFloat(key: String): Float? {
        getFromMemory(key)?.let {
            if (it is Float) return it
            if (it is Number) return it.toFloat()
            if (it is String) return it.toFloatOrNull()
        }
        return get(key, true)?.toFloatOrNull()
    }

    fun getByteArray(key: String): ByteArray? {
        return ACache.get().getAsBinary(key)
    }

    fun putFile(key: String, value: String, saveTime: Int = 0) {
        ACache.get().put(key, value, saveTime)
    }

    fun getFile(key: String): String? {
        return ACache.get().getAsString(key)
    }

    fun delete(key: String) {
        runCatching { appDb.cacheDao.delete(key) }
        deleteMemory(key)
        runCatching { ACache.get().remove(key) }
    }
}

@Keep
@Suppress("unused")
object WebCacheManager {
    @JvmOverloads
    @JavascriptInterface
    fun put(key: String, value: String, saveTime: Int = 0) {
        CacheManager.put(key, value, saveTime)
    }
    @JavascriptInterface
    fun putMemory(key: String, value: String) {
        memoryLruCache.put(key, value)
    }
    @JavascriptInterface
    fun getFromMemory(key: String): String? {
        return memoryLruCache[key]?.toString()
    }
    @JavascriptInterface
    fun deleteMemory(key: String) {
        memoryLruCache.remove(key)
    }
    @JavascriptInterface
    fun get(key: String): String? {
        return CacheManager.get(key)
    }
    @JavascriptInterface
    fun get(key: String, onlyDisk: Boolean): String? {
        return CacheManager.get(key, onlyDisk)
    }
    @JavascriptInterface
    fun putFile(key: String, value: String, saveTime: Int = 0) {
        CacheManager.putFile(key, value, saveTime)
    }
    @JavascriptInterface
    fun getFile(key: String): String? {
        return CacheManager.getFile(key)
    }
    @JavascriptInterface
    fun delete(key: String) {
        CacheManager.delete(key)
    }
}
