package dev.yingzhou.app.plugin

// 作者：无聊
// 蒸馏思路：插件仓库索引/更新准入（mihonapp/mihon Apache-2.0、
// lnreader MIT、recloudstream/cloudstream GPL-3.0 只学仓库协议）。
// 索引只是预览：能力以包内 manifest 为准，新增能力必须重新让用户确认。

object PluginCatalogPolicy {
    data class Entry(
        val repoId: String, val pluginId: String, val version: String,
        val sequence: Long, val expiresAtMs: Long, val artifactUrl: String,
        val sha256: String, val capabilities: Set<String> = emptySet(),
        val minAppVersion: String = "", val revoked: Boolean = false,
    )
    enum class Decision { ALLOW_DOWNLOAD, UP_TO_DATE, NEED_REVIEW, REJECT }
    data class Verdict(val decision: Decision, val reason: String)

    private val shaRe = Regex("^[0-9a-f]{64}$")

    /**
     * installedRepoId/installedVersion 为空表示未安装；acceptedSequence 为该仓库
     * 已接受索引序号高水位（防旧索引回滚覆盖）。本函数不验签——调用方须先验签，
     * 未验签索引不得传入（见交付报告接线说明）。
     */
    fun plan(entry: Entry, installedRepoId: String?, installedVersion: String?,
        installedCapabilities: Set<String>, acceptedSequence: Long,
        appVersion: String, nowMs: Long): Verdict {
        if (entry.revoked) return Verdict(Decision.REJECT, "已被仓库撤销")
        if (entry.sequence < acceptedSequence) return Verdict(Decision.REJECT, "索引序号回退")
        if (entry.expiresAtMs in 1..nowMs) return Verdict(Decision.REJECT, "索引已过期")
        if (!entry.artifactUrl.startsWith("https://") ||
            entry.artifactUrl.any { it.isWhitespace() })
            return Verdict(Decision.REJECT, "下载地址须为 https")
        if (!shaRe.matches(entry.sha256.lowercase()))
            return Verdict(Decision.REJECT, "sha256 形状无效")
        if (entry.minAppVersion.isNotBlank() &&
            YzPluginManifestRules.compareVersion(appVersion, entry.minAppVersion) < 0)
            return Verdict(Decision.REJECT, "需要映舟 ${entry.minAppVersion} 以上")
        if (installedVersion != null) {
            if (!installedRepoId.isNullOrBlank() && installedRepoId != entry.repoId)
                return Verdict(Decision.NEED_REVIEW, "同 id 来自不同仓库，须确认替换")
            if (YzPluginManifestRules.compareVersion(entry.version, installedVersion) <= 0)
                return Verdict(Decision.UP_TO_DATE, "已是最新")
            val added = entry.capabilities - installedCapabilities
            if (added.isNotEmpty())
                return Verdict(Decision.NEED_REVIEW, "新增能力须确认: ${added.sorted().joinToString()}")
        }
        return Verdict(Decision.ALLOW_DOWNLOAD, "可下载，装前仍须核包内 manifest 与哈希")
    }

    /** 下载后准入：实际包事实与索引声明逐项对齐才许装。 */
    fun admit(entry: Entry, actualManifest: YzPluginManifest, actualSha256: String): Verdict {
        if (actualManifest.id != entry.pluginId) return Verdict(Decision.REJECT, "包内 id 与索引不符")
        if (actualManifest.version != entry.version) return Verdict(Decision.REJECT, "包内版本与索引不符")
        if (!actualSha256.equals(entry.sha256, ignoreCase = true))
            return Verdict(Decision.REJECT, "包哈希与索引不符")
        val undeclared = actualManifest.capabilities - entry.capabilities
        if (entry.capabilities.isNotEmpty() && undeclared.isNotEmpty())
            return Verdict(Decision.NEED_REVIEW, "包内能力超出索引声明: ${undeclared.sorted().joinToString()}")
        return Verdict(Decision.ALLOW_DOWNLOAD, "准入通过")
    }
}
