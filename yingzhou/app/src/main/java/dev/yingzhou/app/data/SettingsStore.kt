package dev.yingzhou.app.data

import android.content.Context
import androidx.core.content.edit

/** 简单键值持久化：CMS 地址、当前源路径等。SharedPreferences 足够首版需求。 */
class SettingsStore(context: Context) {

    val applicationContext: Context = context.applicationContext

    var activeSubscriptionSiteId: String
        get() = prefs.getString("subscription_site_id", "") ?: ""
        set(value) = prefs.edit { putString("subscription_site_id", value) }

    var subscriptionRevision: Long
        get() = prefs.getLong("subscription_revision", 0)
        set(value) = prefs.edit { putLong("subscription_revision", value) }

    var activeInterfaceId: String
        get() = prefs.getString("active_interface_id", "local") ?: "local"
        set(value) = prefs.edit { putString("active_interface_id", value) }

    var activeSubscriptionSignature: String
        get() = prefs.getString("active_subscription_signature", "") ?: ""
        set(value) = prefs.edit { putString("active_subscription_signature", value) }

    var activeCustomSourceId: String
        get() = prefs.getString("custom_source_id", "") ?: ""
        set(value) = prefs.edit { putString("custom_source_id", value) }

    var customRevision: Long
        get() = prefs.getLong("custom_revision", 0)
        set(value) = prefs.edit { putLong("custom_revision", value) }

    private val prefs = context.applicationContext
        .getSharedPreferences("yingzhou_settings", Context.MODE_PRIVATE)

    var cmsApiUrl: String
        get() = prefs.getString(KEY_CMS_URL, "") ?: ""
        set(value) = prefs.edit { putString(KEY_CMS_URL, value.trim()) }

    /** 当前选中的 Python 源（私有目录内的绝对路径）。 */
    var activeSourcePath: String
        get() = prefs.getString(KEY_ACTIVE_SOURCE, "") ?: ""
        set(value) = prefs.edit { putString(KEY_ACTIVE_SOURCE, value) }

    /** 当前源的 extend 参数（活跃源的快捷读写，实际持久化到 per-path 映射）。 */
    var sourceExtend: String
        get() = extendFor(activeSourcePath)
        set(value) = setExtendFor(activeSourcePath, value.trim())

    /**
     * 每个源 path 独立保存 extend（历史/收藏跨源恢复时需要找回对应源的 extend）。
     * 用「path -> extend」的 JSON 映射持久化，避免换源后 extend 串用。
     */
    fun extendFor(path: String): String {
        if (path.isBlank()) return ""
        val map = readExtendMap()
        return map[path] ?: ""
    }

    @Synchronized
    fun setExtendFor(path: String, value: String) {
        if (path.isBlank()) return
        val map = readExtendMap().toMutableMap()
        if (value.isBlank()) map.remove(path) else map[path] = value
        prefs.edit { putString(KEY_EXTEND_MAP, org.json.JSONObject(map as Map<*, *>).toString()) }
    }

    /** 上次使用的播放线路名，切集时保持。 */
    var lastPlayLine: String
        get() = prefs.getString(KEY_LAST_LINE, "") ?: ""
        set(value) = prefs.edit { putString(KEY_LAST_LINE, value) }

    val hasCms: Boolean get() = cmsApiUrl.isNotBlank()
    val hasSource: Boolean get() = activeSourcePath.isNotBlank()

    /** 当前数据源指纹：源类型 + 关键标识，用于「设置返回首页」时判断源是否变化。 */
    fun sourceFingerprint(): String = when {
        activeSubscriptionSiteId.isNotBlank() -> "$activeSubscriptionSiteId:${activeSubscriptionSignature.ifBlank { subscriptionRevision.toString() }}"
        activeInterfaceId != "local" -> "interface:$activeInterfaceId:${activeSubscriptionSignature}"
        activeSourcePath.isNotBlank() -> {
            val file = java.io.File(activeSourcePath)
            "py:${file.absolutePath}:${file.lastModified()}:${file.length()}:${sourceExtend.hashCode()}:$customRevision"
        }
        activeCustomSourceId.isNotBlank() -> "$activeCustomSourceId:$customRevision"
        cmsApiUrl.isNotBlank() -> "cms:${cmsApiUrl}"
        else -> "none"
    }

    // ---------- 内部 ----------

    private fun readExtendMap(): Map<String, String> {
        val raw = prefs.getString(KEY_EXTEND_MAP, null) ?: return emptyMap()
        if (raw.startsWith("{")) {
            return try {
                val obj = org.json.JSONObject(raw)
                obj.keys().asSequence().associateWith { obj.optString(it) }
            } catch (_: Exception) {
                // 损坏隔离：extend 可能含源配置/凭据，下次写入前先保存原文防永久覆盖。
                val corruptKey = "$KEY_EXTEND_MAP.corrupt"
                if (prefs.getString(corruptKey, null) != raw) {
                    prefs.edit().putString(corruptKey, raw).commit()
                }
                emptyMap()
            }
        }
        return raw.split('\u0001').mapNotNull { pair ->
            val idx = pair.indexOf('\u0000')
            if (idx > 0) pair.substring(0, idx) to pair.substring(idx + 1) else null
        }.toMap()
    }

    companion object {
        private const val KEY_CMS_URL = "cms_api_url"
        private const val KEY_ACTIVE_SOURCE = "active_source_path"
        private const val KEY_SOURCE_EXTEND = "source_extend"
        private const val KEY_EXTEND_MAP = "source_extend_map"
        private const val KEY_LAST_LINE = "last_play_line"
    }
}
