package dev.yingzhou.app.reader

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.player.PlaybackItem
import java.io.File
import kotlinx.coroutines.*

/** App-wide image tiers survive recomposition and repository recreation, never recycle live Bitmaps. */
internal object ReaderImageCache {
    private val cacheDelegate = lazy {
        ReaderImageCacheStore<Bitmap>(File(AppGraph.cacheDir, "reader_images_v1"),
            weight = { it.allocationByteCount.toLong() })
    }
    private val cache by cacheDelegate

    /** Does not initialize AppGraph or the lazy cache just to clear an unused memory tier. */
    fun clear(directory: File? = null): ReaderImageCacheStore.ClearResult =
        if (cacheDelegate.isInitialized()) cacheDelegate.value.clear()
        else if (directory != null) ReaderImageCacheStore<Bitmap>(directory,
            weight = { it.allocationByteCount.toLong() }).clear()
        else ReaderImageCacheStore.ClearResult(0, 0, 0)
    fun key(item: PlaybackItem, rawUrl: String): String {
        val headers = readerImageKey(*item.data.header.toSortedMap().flatMap { listOf(it.key, it.value) }.toTypedArray())
        val site = item.subscriptionSite
        val source = readerImageKey(item.sourceId, item.sourceKind, item.pythonPath, item.sourceExtend,
            site?.groupId.orEmpty(), site?.id.orEmpty(), site?.key.orEmpty(), site?.api.orEmpty(),
            site?.spider.orEmpty(), site?.extend.orEmpty())
        return readerImageKey("reader-image-v1", source, item.sourceKey, headers, rawUrl)
    }
    suspend fun get(item: PlaybackItem, url: String, foreground: Boolean,
        load: suspend () -> ByteArray): Bitmap {
        // One lease per caller; detached shared work independently holds a lease through completion.
        return ReaderLeaseRegistry.request(item.sourceKey) {
            cache.get(key(item, url), foreground, load = {
                ReaderLeaseRegistry.request(item.sourceKey) { load() }
            }, decode = ::decode)
        }
    }
    fun invalidate(item: PlaybackItem, url: String) = cache.invalidate(key(item, url))

    /** 优化56-路D：内存紧张回收内存层；未建过缓存不为回收而新建。 */
    fun trimMemory() {
        if (cacheDelegate.isInitialized()) cacheDelegate.value.trimMemory()
    }
    private fun decode(bytes: ByteArray): Bitmap {
        if (!ReaderRepository.imageMagic(bytes)) throw ReaderException("返回内容不是可识别图片，请重试")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw ReaderException("图片头可识别，但系统无法解码此格式")
        if (bounds.outWidth.toLong() * bounds.outHeight > 200_000_000L)
            throw ReaderException("图片尺寸超过安全上限，请换源或跳过本张")
        var sample = 1
        while (bounds.outWidth / sample > 2048 || bounds.outHeight / sample > 16384 ||
            (bounds.outWidth.toLong() / sample) * (bounds.outHeight / sample) > 8_000_000L) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw ReaderException("图片解码失败，可能格式不受支持或内容损坏")
    }
}
