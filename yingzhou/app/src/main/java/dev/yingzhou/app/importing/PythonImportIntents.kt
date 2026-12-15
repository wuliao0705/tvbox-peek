package dev.yingzhou.app.importing

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns

/** MainActivity consumes temporary grants while the external Intent is alive. */
internal object PythonImportIntents {
    private const val CONSUMED = "dev.yingzhou.app.extra.PYTHON_IMPORT_CONSUMED"

    fun isDelivery(intent: Intent): Boolean = intent.action in setOf(
        Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE, Intent.ACTION_VIEW,
    )

    fun wasConsumed(intent: Intent): Boolean = intent.getBooleanExtra(CONSUMED, false)
    fun markConsumed(intent: Intent) { intent.putExtra(CONSUMED, true) }

    fun attachments(context: Context, delivery: Intent): List<PythonImportSession.Attachment> {
        if (!isDelivery(delivery)) return emptyList()
        val resolver = context.contentResolver
        val uris = linkedSetOf<Uri>()
        when (delivery.action) {
            Intent.ACTION_VIEW -> delivery.data?.let(uris::add)
            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                (delivery.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri)?.let(uris::add)
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                @Suppress("DEPRECATION")
                delivery.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.forEach(uris::add)
            }
        }
        if (uris.isEmpty() && delivery.action != Intent.ACTION_VIEW) {
            delivery.clipData?.let { clip ->
                (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }.forEach(uris::add)
            }
        }
        return uris.map { uri ->
            PythonImportSession.Attachment(
                name = {
                    require(uri.scheme.equals("content", true)) { "仅支持 content:// 文件授权" }
                    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                        val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (index >= 0 && cursor.moveToFirst()) cursor.getString(index).orEmpty()
                        else error("文件名不可用，请从文件管理器重新分享")
                    } ?: error("文件名不可用，请从文件管理器重新分享")
                },
                open = { resolver.openInputStream(uri) ?: error("读取文件失败，请重新分享") },
            )
        }
    }
}
