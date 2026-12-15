package dev.yingzhou.app.themes

import java.io.*
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry

/** A bounded data archive. Archive entry names are never treated as device paths. */
object ThemeArchive {
    const val MAX_PACKAGE = 16 * 1024 * 1024
    const val MAX_ASSET = 8 * 1024 * 1024
    data class Contents(val manifest: ThemeManifest, val resources: Map<String, ByteArray>)
    fun bounded(input: InputStream, limit: Int): ByteArray {
        val out = ByteArrayOutputStream(); val block = ByteArray(16384)
        while (true) {
            val n = input.read(block); if (n < 0) break; if (n == 0) continue
            require(out.size().toLong() + n <= limit) { "主题文件超过允许大小" }; out.write(block, 0, n)
        }
        return out.toByteArray()
    }
    private fun image(name: String, data: ByteArray) {
        require(data.isNotEmpty() && data.size <= MAX_ASSET) { "主题图片为空或过大" }
        fun at(i: Int) = data[i].toInt() and 255
        val valid = when (name.substringAfterLast('.').lowercase()) {
            "png" -> data.size >= 8 && data.take(8).map { it.toInt() and 255 } == listOf(137,80,78,71,13,10,26,10)
            "jpg", "jpeg" -> data.size >= 3 && at(0) == 255 && at(1) == 216 && at(2) == 255
            "webp" -> data.size >= 12 && String(data, 0, 4, Charsets.US_ASCII) == "RIFF" && String(data, 8, 4, Charsets.US_ASCII) == "WEBP"
            else -> false
        }
        require(valid) { "主题资源图片头与扩展名不匹配" }
    }
    fun validate(contents: Contents): Contents {
        val manifest = ThemeManifest.parse(contents.manifest.original.toByteArray(Charsets.UTF_8))
        require(contents.resources.size <= 33) { "主题包文件数量过多" }
        var total = manifest.original.toByteArray(Charsets.UTF_8).size.toLong()
        contents.resources.forEach { (name, data) -> ThemeManifest.assetPath(name); image(name, data); total += data.size }
        require(total <= MAX_PACKAGE) { "主题包解压后超过 16 MiB" }
        require(manifest.wallpaper == null || manifest.wallpaper in contents.resources) { "主题包缺少指定壁纸" }
        return Contents(manifest, contents.resources)
    }
    fun read(bytes: ByteArray): Contents {
        require(bytes.size in 1..MAX_PACKAGE) { "主题文件需小于 16 MiB" }
        val zip = bytes.size > 3 && bytes[0] == 80.toByte() && bytes[1] == 75.toByte()
        if (!zip) {
            val theme = ThemeManifest.parse(bytes)
            require(theme.wallpaper == null) { "含图片资源的主题请打包为 .yzpack" }
            return Contents(theme, emptyMap())
        }
        // A valid ZIP must carry an end-of-central-directory record, including empty comments.
        val end = (bytes.size - 22 downTo maxOf(0, bytes.size - 65557)).firstOrNull { i ->
            bytes[i] == 80.toByte() && bytes[i+1] == 75.toByte() && bytes[i+2] == 5.toByte() && bytes[i+3] == 6.toByte() &&
                i + 22 + (bytes[i+20].toInt() and 255) + ((bytes[i+21].toInt() and 255) shl 8) == bytes.size
        } ?: error("主题 ZIP 不完整")
        require(end >= 0)
        val files = linkedMapOf<String, ByteArray>(); val seen = mutableSetOf<String>(); var total = 0L; var count = 0
        ZipInputStream(ByteArrayInputStream(bytes)).use { stream ->
            while (true) {
                val entry = stream.nextEntry ?: break
                require(++count <= 34) { "主题包文件数量过多" }
                val name = entry.name
                require(seen.add(name)) { "主题包包含重名条目" }
                if (entry.isDirectory) {
                    require(name == "assets/") { "主题包目录无效" }; continue
                }
                require(name !in files) { "主题包包含重名文件" }
                if (name != "theme.json") ThemeManifest.assetPath(name)
                val limit = if (name == "theme.json") ThemeManifest.MAX_MANIFEST else MAX_ASSET
                require(entry.size < 0 || entry.size <= limit) { "主题包资源过大" }
                val data = bounded(stream, limit); total += data.size
                require(total <= MAX_PACKAGE) { "主题包解压后超过 16 MiB" }
                files[name] = data; stream.closeEntry()
            }
        }
        val theme = ThemeManifest.parse(files.remove("theme.json") ?: error("主题包根目录缺少 theme.json"))
        require(theme.wallpaper == null || theme.wallpaper in files) { "主题包缺少指定壁纸" }
        return validate(Contents(theme, files))
    }
    fun write(theme: ThemeManifest, resources: Map<String, ByteArray>): ByteArray {
        validate(Contents(theme, resources))
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry("theme.json")); z.write(theme.original.toByteArray(Charsets.UTF_8)); z.closeEntry()
            resources.toSortedMap().forEach { (name, bytes) ->
                ThemeManifest.assetPath(name); require(bytes.size <= MAX_ASSET)
                z.putNextEntry(ZipEntry(name)); z.write(bytes); z.closeEntry()
            }
        }
        val result = out.toByteArray(); read(result); return result
    }
}
