package dev.yingzhou.app.themes

import java.security.MessageDigest

// 作者：无聊
// 路5 主题生态补齐：导入前预检报告（错误/警告/校验和）、导出文件名、
// 示例主题。导入导出本体已有（ThemeLibrary/ThemeArchive/制作器；内置主题已全部删除），
// 本文件只补「装之前看清、分享时对得上、没主题时有示例可试」三件事。

object ThemeEcosystem {
    data class Report(
        val manifest: ThemeManifest?,
        val errors: List<String>,
        val warnings: List<String>,
        /** 整包 sha256（分享时核对文件没被换）。 */
        val checksum: String,
        val sizeBytes: Int,
        val resourceCount: Int,
    ) {
        val ok: Boolean get() = manifest != null && errors.isEmpty()
        fun summary(): String = buildString {
            val m = manifest
            if (m != null) append("主题「${m.name}」${m.version} · 作者 ${m.author.ifBlank { "未署名" }}\n")
            append("大小 ${sizeBytes / 1024} KiB · 资源 $resourceCount 个 · sha256 ${checksum.take(12)}…")
            errors.forEach { append("\n✗ $it") }
            warnings.forEach { append("\n⚠ $it") }
            if (ok && warnings.isEmpty()) append("\n校验通过，可以导入。")
            else if (ok) append("\n可导入，但请留意上面的提醒。")
        }
    }

    fun checksum(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    fun verifyChecksum(bytes: ByteArray, expected: String): Boolean =
        expected.isNotBlank() && checksum(bytes).equals(expected.trim(), ignoreCase = true)

    /** 导出文件名带版本，分享出去对方能对上是哪一版。 */
    fun exportFileName(manifest: ThemeManifest): String =
        "${manifest.id}-${manifest.version}.yzpack"

    /** 导入前预检：不落盘，只报告。错误=装不了，警告=能装但有代价。 */
    fun preflight(bytes: ByteArray): Report {
        val sum = checksum(bytes)
        val contents = runCatching { ThemeArchive.read(bytes) }.getOrElse { e ->
            return Report(null,
                listOf(e.message?.takeIf { it.isNotBlank() } ?: "主题包无法解析"),
                emptyList(), sum, bytes.size, 0)
        }
        val m = contents.manifest
        val warnings = mutableListOf<String>()
        if (m.author.isBlank()) warnings += "未署名作者，来源无法核对"
        if (m.description.isBlank()) warnings += "没有主题说明"
        if (m.wallpaper != null)
            warnings += "含壁纸图片：当前版本壁纸不渲染，套用后只生效配色与布局"
        fun hex(map: Map<String, Long>, role: String): String? =
            map[role]?.let { "#%06X".format(it and 0xFFFFFF) }
        listOf("浅色" to m.light, "深色" to m.dark).forEach { (label, colors) ->
            if (colors.size < ThemeManifest.roles.size)
                warnings += "${label}配色只声明 ${colors.size}/${ThemeManifest.roles.size} 个角色，其余跟随基础配色"
            val bg = hex(colors, "background"); val ink = hex(colors, "onBackground")
            if (bg != null && ink != null && ThemeDraft.contrastRatio(ink, bg) < 4.5)
                warnings += "${label}正文与背景对比度不足，文字可能看不清"
            val primary = hex(colors, "primary"); val onPrimary = hex(colors, "onPrimary")
            if (primary != null && onPrimary != null &&
                ThemeDraft.contrastRatio(onPrimary, primary) < 3.0)
                warnings += "${label}主按钮文字与底色对比度不足"
        }
        return Report(m, emptyList(), warnings, sum, bytes.size, contents.resources.size)
    }

    /** 示例主题：完整合法清单，导入即可预览套用，也可作制作模板。 */
    fun exampleDraft(): ThemeDraft = ThemeDraft(
        id = "yingzhou.example-starter",
        name = "示例主题·入门",
        author = "映舟",
        description = "主题生态示例：导入后可预览、套用、导出分享，也能以此为底制作自己的主题。",
        navigation = "frosted",
        heroStyle = "cinema",
        cardStyle = "landscape",
    ).withColor(darkSet = false, role = "primary", hex = "#6D28D9")
        .withColor(darkSet = true, role = "primary", hex = "#A78BFA")

    fun exampleJson(): String = exampleDraft().toJson()

    /** 示例主题 .yzpack 字节（导出往返同格式，write 内已自校验）。 */
    fun examplePackBytes(): ByteArray =
        ThemeArchive.write(ThemeManifest.parse(exampleJson().toByteArray(Charsets.UTF_8)),
            emptyMap())
}
