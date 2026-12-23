package dev.yingzhou.app.data

/**
 * 自然序比较共用口径（优化56-路B 合并：此前 ComicPageIndexer.compareNatural 与
 * LiveRules.naturalCompare 逐字等价、只差变量名）。纯逻辑，可单测。
 */
object NaturalOrder {

    /** 连续数字段按数值比（先比去前导零长度再字典序，防溢出），其余忽略大小写逐字比。 */
    fun compare(a: String, b: String): Int {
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
