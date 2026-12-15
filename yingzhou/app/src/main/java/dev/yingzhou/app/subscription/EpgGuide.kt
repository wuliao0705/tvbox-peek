package dev.yingzhou.app.subscription

/**
 * 直播 EPG（XMLTV）纯逻辑：解析节目单、按 tvg-id/频道名对齐、取当前与下一节目。
 * 参考 iptv-org 的 m3u/EXTINF/tvg 属性规范与 XMLTV 公开格式，只借鉴协议不抄代码。
 */
data class EpgProgramme(
    val channelId: String,
    val title: String,
    val startMillis: Long,
    val stopMillis: Long,
    val description: String = "",
)

class EpgGuide private constructor(
    private val byChannel: Map<String, List<EpgProgramme>>,
    private val names: Map<String, String>,
) {
    val channelCount: Int get() = byChannel.size
    val programmeCount: Int get() = byChannel.values.sumOf { it.size }

    /** 按 tvg-id 精确对齐，失败再按频道名（去空格/大小写）对齐。 */
    fun programmesFor(tvgId: String, channelName: String): List<EpgProgramme> {
        byChannel[tvgId]?.let { return it }
        val key = normalize(channelName)
        val id = names.entries.firstOrNull { normalize(it.value) == key }?.key
            ?: byChannel.keys.firstOrNull { normalize(it) == key }
        return id?.let { byChannel[it] }.orEmpty()
    }

    fun nowNext(tvgId: String, channelName: String, nowMillis: Long): Pair<EpgProgramme?, EpgProgramme?> {
        val list = programmesFor(tvgId, channelName)
        val current = list.firstOrNull { nowMillis in it.startMillis until it.stopMillis }
        val next = list.firstOrNull { it.startMillis > nowMillis }
        return current to next
    }

    companion object {
        private fun normalize(value: String) = value.lowercase().replace(Regex("[\\s\\-_]"), "")

        /** XMLTV 时间：yyyyMMddHHmmss +0800（时区可缺省按 +0800）。 */
        fun parseXmltvTime(value: String): Long? {
            val text = value.trim()
            if (text.length < 14) return null
            val digits = text.take(14)
            if (!digits.all { it.isDigit() }) return null
            val zone = text.drop(14).trim().ifBlank { "+0800" }
            val sign = if (zone.startsWith('-')) -1 else 1
            val zoneDigits = zone.drop(1).filter { it.isDigit() }.padEnd(4, '0')
            val offsetMinutes = sign * (zoneDigits.take(2).toInt() * 60 + zoneDigits.drop(2).take(2).toInt())
            val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))
            cal.clear()
            cal.set(
                digits.take(4).toInt(), digits.substring(4, 6).toInt() - 1,
                digits.substring(6, 8).toInt(), digits.substring(8, 10).toInt(),
                digits.substring(10, 12).toInt(), digits.substring(12, 14).toInt(),
            )
            return cal.timeInMillis - offsetMinutes * 60_000L
        }

        fun parse(xml: String): EpgGuide {
            val names = linkedMapOf<String, String>()
            val channelRegex = Regex("""<channel\s+id="([^"]+)"[^>]*>(.*?)</channel>""", RegexOption.DOT_MATCHES_ALL)
            val nameRegex = Regex("""<display-name[^>]*>([^<]*)</display-name>""")
            channelRegex.findAll(xml).forEach { match ->
                val name = nameRegex.find(match.groupValues[2])?.groupValues?.get(1)?.trim().orEmpty()
                if (name.isNotBlank()) names[match.groupValues[1]] = decodeXml(name)
            }
            val byChannel = linkedMapOf<String, MutableList<EpgProgramme>>()
            val programmeRegex = Regex(
                """<programme\s+start="([^"]+)"\s+stop="([^"]+)"\s+channel="([^"]+)"[^>]*>(.*?)</programme>""",
                RegexOption.DOT_MATCHES_ALL,
            )
            val titleRegex = Regex("""<title[^>]*>([^<]*)</title>""")
            val descRegex = Regex("""<desc[^>]*>([^<]*)</desc>""")
            programmeRegex.findAll(xml).forEach { match ->
                val start = parseXmltvTime(match.groupValues[1]) ?: return@forEach
                val stop = parseXmltvTime(match.groupValues[2]) ?: return@forEach
                if (stop <= start) return@forEach
                val body = match.groupValues[4]
                val title = titleRegex.find(body)?.groupValues?.get(1)?.trim().orEmpty()
                if (title.isBlank()) return@forEach
                byChannel.getOrPut(match.groupValues[3]) { mutableListOf() } += EpgProgramme(
                    channelId = match.groupValues[3],
                    title = decodeXml(title),
                    startMillis = start,
                    stopMillis = stop,
                    description = decodeXml(descRegex.find(body)?.groupValues?.get(1)?.trim().orEmpty()),
                )
            }
            byChannel.values.forEach { it.sortBy { programme -> programme.startMillis } }
            return EpgGuide(byChannel, names)
        }

        private fun decodeXml(value: String): String = value
            .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
            .replace("&apos;", "'").replace("&amp;", "&")
    }
}
