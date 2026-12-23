package dev.yingzhou.app.plugin

import java.net.URI

// 作者：无聊
// 优化34 插件导入来源与链接校验：文件/粘贴/链接/示例四种来源统一在
// 安装确认里明示；链接导入只许 https 公网（SSRF 在 PluginRuntime 兜底），
// 链接可带 #sha256=<64位hex> 校验值（片段不发给服务器），下载后先验
// 哈希再解析，哈希对不上直接拒绝、不进确认弹窗。

object PluginImportRules {
    private val SHA_RE = Regex("^[0-9a-fA-F]{64}$")

    data class LinkImport(
        /** 去掉校验片段后的真实下载地址。 */
        val url: String,
        val host: String,
        /** 链接声明的包 sha256；null=未带校验值（确认弹窗明示）。 */
        val expectedSha256: String?,
    ) {
        val sourceLabel: String get() = "链接导入 · $host" +
            if (expectedSha256 != null) " · 带 sha256 校验" else " · 未带校验值"
    }

    /** 解析并校验导入链接；不合法抛 IllegalArgumentException 中文说明。 */
    fun parseLink(raw: String): LinkImport {
        val text = raw.trim()
        require(text.isNotEmpty() && text.none { it.isWhitespace() || it.code < 32 }) {
            "插件链接为空或含空白字符"
        }
        val hashIndex = text.indexOf('#')
        val url = if (hashIndex >= 0) text.substring(0, hashIndex) else text
        val fragment = if (hashIndex >= 0) text.substring(hashIndex + 1) else ""
        var expected: String? = null
        if (fragment.isNotEmpty()) {
            require(fragment.startsWith("sha256=")) {
                "链接片段只支持 #sha256=<校验值>"
            }
            expected = fragment.removePrefix("sha256=").trim().lowercase()
            require(SHA_RE.matches(expected)) { "链接里的 sha256 校验值须为 64 位十六进制" }
        }
        val uri = runCatching { URI(url) }.getOrNull()
            ?: throw IllegalArgumentException("插件链接格式无效")
        require(uri.scheme.equals("https", ignoreCase = true)) {
            "插件链接必须 https（防下载途中被替换）"
        }
        require(uri.userInfo.isNullOrBlank()) { "插件链接不能带账号密码" }
        val host = uri.host?.lowercase().orEmpty()
        require(host.isNotBlank()) { "插件链接缺少域名" }
        return LinkImport(url, host, expected)
    }

    /** 下载后校验：带校验值必须对上；未带则放行但由确认弹窗明示来源。 */
    fun verifyDownload(bytes: ByteArray, expectedSha256: String?) {
        require(bytes.isNotEmpty() && bytes.size <= PluginPackage.MAX_PACKAGE) {
            "插件包为空或超过 4 MiB"
        }
        if (expectedSha256 != null) {
            require(PluginPackage.sha256(bytes).equals(expectedSha256, ignoreCase = true)) {
                "插件包 sha256 与链接校验值对不上，已拒绝（可能被替换或链接过期）"
            }
        }
    }

    const val SOURCE_FILE = "文件导入"
    const val SOURCE_PASTE = "粘贴导入"
    const val SOURCE_EXAMPLE = "内置示例插件"
    const val SOURCE_UPDATE = "插件更新地址"
}
