package dev.yingzhou.app.reader

/**
 * CBZ/ZIP 漫画包页序索引纯逻辑：只吃条目名、吐页序，不解压不解码。
 * 思路参考 flowreader / StoryArc 的公开离线漫画概念，只借鉴口径，不复制代码。
 */
object ComicPageIndexer {

    data class Page(val path: String, val index: Int)

    private val imageExts = setOf("jpg", "jpeg", "png", "webp", "avif", "gif", "bmp")

    /** 过滤目录/非图片/系统元数据/越界路径，自然数字排序（page2 < page10）。 */
    fun index(entryPaths: Iterable<String>): List<Page> =
        entryPaths.asSequence()
            .map { it.replace('\\', '/').trim() }
            .filter { it.isNotEmpty() && !it.endsWith("/") }
            .filter { !it.startsWith("/") && !it.split('/').any { seg -> seg == ".." } }
            .filter { path ->
                val name = path.substringAfterLast('/')
                !name.startsWith(".") &&
                    !path.split('/').any { it == "__MACOSX" } &&
                    name.substringAfterLast('.', "").lowercase() in imageExts
            }
            .distinct()
            .sortedWith { a, b -> compareNatural(a, b) }
            .mapIndexed { i, path -> Page(path, i) }
            .toList()

    /** 逐段比较：数字段按数值（先比去前导零长度再字典序，防溢出），其余忽略大小写。 */
    fun compareNatural(a: String, b: String): Int {
        var i = 0; var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]; val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                var i2 = i; while (i2 < a.length && a[i2].isDigit()) i2++
                var j2 = j; while (j2 < b.length && b[j2].isDigit()) j2++
                val na = a.substring(i, i2).trimStart('0')
                val nb = b.substring(j, j2).trimStart('0')
                if (na.length != nb.length) return na.length - nb.length
                val byDigits = na.compareTo(nb)
                if (byDigits != 0) return byDigits
                i = i2; j = j2
            } else {
                val byChar = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (byChar != 0) return byChar
                i++; j++
            }
        }
        return (a.length - i) - (b.length - j)
    }
}
