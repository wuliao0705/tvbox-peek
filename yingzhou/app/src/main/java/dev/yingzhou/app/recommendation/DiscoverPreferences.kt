package dev.yingzhou.app.recommendation

import android.content.Context
import java.io.File
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import dev.yingzhou.app.data.getBooleanSafe
import dev.yingzhou.app.data.getStringSafe
import dev.yingzhou.app.data.getStringSetSafe

/**
 * 推荐/TMDB 配置存储。
 * - 普通开关与代理地址存 app 私有 SharedPreferences；
 * - Access Token 经 AndroidKeyStore AES-256-GCM 加密存 noBackup 目录
 *   （与网盘凭据同方案、独立别名），不进备份、不回显明文、不进日志；
 * - 旧版明文 token（prefs 里的 "token"）首次读取时自动迁移加密并删除明文。
 */
class DiscoverPreferences(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("discover_preferences_v1", Context.MODE_PRIVATE)
    private val tokenFile = File(appContext.noBackupFilesDir, "tmdb/token.bin")

    fun read(): DiscoverConfig {
        // 进程内缓存：read() 在主线程多处调用（进推荐页/点卡/详情），
        // 每次都读文件+AndroidKeyStore 解密 Token；write/clearToken 时失效。
        cachedConfig?.let { return it }
        val storedApi = prefs.getStringSafe("apiBase", TmdbEndpoints.OFFICIAL_API).orEmpty()
        val storedImage = prefs.getStringSafe("imageBase", TmdbEndpoints.OFFICIAL_IMAGE).orEmpty()
        // 旧版没有代理字段：apiBase 是非官方地址时视为自定义代理，配置不丢。
        val proxy = if (prefs.contains("proxy")) TmdbEndpoints.proxyOf(prefs.getStringSafe("proxy", null))
        else when (storedApi.trimEnd('/')) {
            "", TmdbEndpoints.OFFICIAL_API -> TmdbProxy.OFFICIAL
            TmdbEndpoints.PROXY1_API -> TmdbProxy.PROXY1
            else -> TmdbProxy.CUSTOM
        }
        return DiscoverConfig(
            enabled = prefs.getBooleanSafe("enabled", true),
            token = readToken(),
            apiBase = storedApi.ifBlank { TmdbEndpoints.OFFICIAL_API },
            imageBase = storedImage.ifBlank { TmdbEndpoints.OFFICIAL_IMAGE },
            region = prefs.getStringSafe("region", "CN").orEmpty().ifBlank { "CN" },
            inlinePlayer = prefs.getBooleanSafe("inlinePlayer", true),
            detailInlinePlay = prefs.getBooleanSafe("detailInlinePlay", true),
            tmdbEnabled = prefs.getBooleanSafe("tmdbEnabled", true),
            style = TmdbEndpoints.styleOf(prefs.getStringSafe("style", null)),
            detailStyle = TmdbEndpoints.detailStyleOf(
                prefs.getStringSafe("detailStyle", null)),
            sourceMatch = prefs.getBooleanSafe("sourceMatch", true),
            proxy = proxy,
            proxy2ApiBase = prefs.getStringSafe("proxy2ApiBase", "").orEmpty(),
            proxy2ImageBase = prefs.getStringSafe("proxy2ImageBase", "").orEmpty(),
            customApiBase = prefs.getStringSafe("customApiBase", "").orEmpty()
                .ifBlank { if (proxy == TmdbProxy.CUSTOM) storedApi else "" },
            ratingSource = RatingSource.of(prefs.getStringSafe("ratingSource", null)),
            language = TmdbLanguage.of(prefs.getStringSafe("language", null)),
            enhance = TmdbEnhanceToggles(
                poster = prefs.getBooleanSafe("enhPoster", true),
                backdrop = prefs.getBooleanSafe("enhBackdrop", true),
                stills = prefs.getBooleanSafe("enhStills", true),
                trailer = prefs.getBooleanSafe("enhTrailer", true),
                cast = prefs.getBooleanSafe("enhCast", true),
            ),
            customImageBase = prefs.getStringSafe("customImageBase", "").orEmpty()
                .ifBlank {
                    if (proxy == TmdbProxy.CUSTOM &&
                        storedImage.trimEnd('/') != TmdbEndpoints.OFFICIAL_IMAGE
                    ) storedImage else ""
                },
        ).also { cachedConfig = it }
    }

    fun write(config: DiscoverConfig) {
        val proxy2Api = TmdbEndpoints.normalizeBase(config.proxy2ApiBase).orEmpty()
        val customApi = TmdbEndpoints.normalizeBase(config.customApiBase).orEmpty()
        val proxy2Image = TmdbEndpoints.normalizeImageBase(config.proxy2ImageBase).orEmpty()
        val customImage = TmdbEndpoints.normalizeImageBase(config.customImageBase).orEmpty()
        // apiBase/imageBase 同步为当前代理生效地址，旧调用方与缓存指纹保持一致。
        val synced = config.copy(
            proxy2ApiBase = proxy2Api, proxy2ImageBase = proxy2Image,
            customApiBase = customApi, customImageBase = customImage,
            apiBase = when (config.proxy) {
                TmdbProxy.OFFICIAL -> TmdbEndpoints.OFFICIAL_API
                TmdbProxy.PROXY1 -> TmdbEndpoints.PROXY1_API
                TmdbProxy.PROXY2 -> proxy2Api.ifBlank { TmdbEndpoints.OFFICIAL_API }
                TmdbProxy.CUSTOM -> customApi.ifBlank { TmdbEndpoints.OFFICIAL_API }
            },
            imageBase = when (config.proxy) {
                TmdbProxy.OFFICIAL, TmdbProxy.PROXY1 -> TmdbEndpoints.OFFICIAL_IMAGE
                TmdbProxy.PROXY2 -> proxy2Image.ifBlank { TmdbEndpoints.OFFICIAL_IMAGE }
                TmdbProxy.CUSTOM -> customImage.ifBlank { TmdbEndpoints.OFFICIAL_IMAGE }
            },
        )
        writeToken(config.token.trim())
        prefs.edit()
            .putBoolean("enabled", synced.enabled)
            .remove("token") // 明文旧键永不保留
            .putString("apiBase", synced.apiBase)
            .putString("imageBase", synced.imageBase)
            .putString("region", synced.region.trim().uppercase().ifBlank { "CN" })
            .putBoolean("inlinePlayer", synced.inlinePlayer)
            .putBoolean("detailInlinePlay", synced.detailInlinePlay)
            .putBoolean("tmdbEnabled", synced.tmdbEnabled)
            .putString("style", synced.style.name)
            .putString("detailStyle", synced.detailStyle.name)
            .putBoolean("sourceMatch", synced.sourceMatch)
            .putString("proxy", synced.proxy.name)
            .putString("proxy2ApiBase", synced.proxy2ApiBase)
            .putString("proxy2ImageBase", synced.proxy2ImageBase)
            .putString("customApiBase", synced.customApiBase)
            .putString("customImageBase", synced.customImageBase)
            .putString("ratingSource", synced.ratingSource.name)
            .putString("language", synced.language.name)
            .putBoolean("enhPoster", synced.enhance.poster)
            .putBoolean("enhBackdrop", synced.enhance.backdrop)
            .putBoolean("enhStills", synced.enhance.stills)
            .putBoolean("enhTrailer", synced.enhance.trailer)
            .putBoolean("enhCast", synced.enhance.cast)
            .apply()
        cachedConfig = synced.copy(token = config.token.trim())
    }

    /**
     * 优化03：详情页内快捷切换形式时单独落盘，不走整表 write
     * （避免顺带重写 Token/代理）；进程内缓存同步更新，下次进详情沿用。
     */
    fun writeDetailStyle(style: DetailStyle) {
        prefs.edit().putString("detailStyle", style.name).apply()
        cachedConfig = cachedConfig?.copy(detailStyle = style)
    }

    /**
     * 开关/样式即时落盘（与 writeDetailStyle 同口径）：设置页点选即生效，
     * 不等整表「保存设置」——旧版只改草稿，状态舱显示已开、实际没落盘，
     * 退出页面即丢。单字段写不顺带重写 Token/代理/地区草稿。
     */
    fun writeTmdbEnabled(value: Boolean) {
        prefs.edit().putBoolean("tmdbEnabled", value).apply()
        cachedConfig = cachedConfig?.copy(tmdbEnabled = value)
    }

    fun writeDetailInlinePlay(value: Boolean) {
        prefs.edit().putBoolean("detailInlinePlay", value).apply()
        cachedConfig = cachedConfig?.copy(detailInlinePlay = value)
    }

    fun writeInlinePlayer(value: Boolean) {
        prefs.edit().putBoolean("inlinePlayer", value).apply()
        cachedConfig = cachedConfig?.copy(inlinePlayer = value)
    }

    fun writeEnabled(value: Boolean) {
        prefs.edit().putBoolean("enabled", value).apply()
        cachedConfig = cachedConfig?.copy(enabled = value)
    }

    fun writeStyle(style: TmdbStyle) {
        prefs.edit().putString("style", style.name).apply()
        cachedConfig = cachedConfig?.copy(style = style)
    }

    /** 评分来源/资料语言/增强开关即时落盘（同 writeStyle 口径）。 */
    fun writeRatingSource(value: RatingSource) {
        prefs.edit().putString("ratingSource", value.name).apply()
        cachedConfig = cachedConfig?.copy(ratingSource = value)
    }

    fun writeLanguage(value: TmdbLanguage) {
        prefs.edit().putString("language", value.name).apply()
        cachedConfig = cachedConfig?.copy(language = value)
    }

    fun writeEnhance(value: TmdbEnhanceToggles) {
        prefs.edit()
            .putBoolean("enhPoster", value.poster)
            .putBoolean("enhBackdrop", value.backdrop)
            .putBoolean("enhStills", value.stills)
            .putBoolean("enhTrailer", value.trailer)
            .putBoolean("enhCast", value.cast).apply()
        cachedConfig = cachedConfig?.copy(enhance = value)
    }

    /** 是否已保存 Token（只报有无，永不回显内容）。 */
    fun hasToken(): Boolean = readToken().isNotBlank()

    /** 清除 Token（加密文件与旧明文键一并删），其余设置保留。 */
    fun clearToken() {
        synchronized(TOKEN_LOCK) { tokenFile.delete() }
        prefs.edit().remove("token").apply()
        cachedConfig = cachedConfig?.copy(token = "")
    }

    private fun readToken(): String = synchronized(TOKEN_LOCK) {
        val legacy = prefs.getStringSafe("token", "").orEmpty().trim()
        if (legacy.isNotEmpty()) {
            // 旧版明文迁移：加密落盘成功后立刻删明文；失败也不再回显旧值以外的副本。
            val migrated = runCatching { writeTokenLocked(legacy); true }.getOrDefault(false)
            if (migrated) prefs.edit().remove("token").apply()
            return@synchronized legacy
        }
        if (!tokenFile.isFile) return@synchronized ""
        runCatching {
            val bytes = tokenFile.readBytes()
            require(bytes.size > IV_BYTES)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE, key(),
                GCMParameterSpec(TAG_BITS, bytes.copyOfRange(0, IV_BYTES)),
            )
            String(cipher.doFinal(bytes.copyOfRange(IV_BYTES, bytes.size)), Charsets.UTF_8)
        }.getOrDefault("")
    }

    private fun writeToken(token: String) = synchronized(TOKEN_LOCK) {
        if (token.isEmpty()) tokenFile.delete() else writeTokenLocked(token)
    }

    private fun writeTokenLocked(token: String) {
        tokenFile.parentFile?.mkdirs()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val tmp = File(tokenFile.parentFile, "token.tmp")
        tmp.writeBytes(cipher.iv + cipher.doFinal(token.toByteArray(Charsets.UTF_8)))
        check(tmp.renameTo(tokenFile) || run { tokenFile.delete(); tmp.renameTo(tokenFile) }) {
            "TMDB Token 保存失败"
        }
    }

    private fun key(): javax.crypto.SecretKey =
        dev.yingzhou.app.data.KeystoreKeys.aesGcmKey(ALIAS)

    /** 推荐找源范围选择（范围名/勾选接口/勾选站源/单选站源/仅快速），下次进详情直接沿用。 */
    data class SourceScopeSelection(
        val scope: String = "", val groupIds: Set<String> = emptySet(),
        val sourceIds: Set<String> = emptySet(), val singleSourceId: String = "",
        val quickOnly: Boolean = false,
    )

    fun readSourceScope(): SourceScopeSelection = SourceScopeSelection(
        scope = prefs.getStringSafe("sourceScope", "").orEmpty(),
        groupIds = prefs.getStringSetSafe("sourceScopeGroups", mutableSetOf<String>()).orEmpty().toSet(),
        sourceIds = prefs.getStringSetSafe("sourceScopeSources", mutableSetOf<String>()).orEmpty().toSet(),
        singleSourceId = prefs.getStringSafe("sourceScopeSingle", "").orEmpty(),
        quickOnly = prefs.getBooleanSafe("sourceScopeQuick", false),
    )

    fun writeSourceScope(value: SourceScopeSelection) {
        prefs.edit().putString("sourceScope", value.scope)
            .putStringSet("sourceScopeGroups", value.groupIds)
            .putStringSet("sourceScopeSources", value.sourceIds)
            .putString("sourceScopeSingle", value.singleSourceId)
            .putBoolean("sourceScopeQuick", value.quickOnly).apply()
    }

    private companion object {
        @Volatile private var cachedConfig: DiscoverConfig? = null
        const val ALIAS = "yingzhou.tmdb.v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
        val TOKEN_LOCK = Any()
    }
}
