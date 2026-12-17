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
    // 频道清单建一次供 EpgChannelMatcher 保守匹配（同名多候选不串台）。
    private val guideChannels: List<EpgChannelMatcher.GuideChannel> =
        (byChannel.keys + names.keys).distinct().map {
            EpgChannelMatcher.GuideChannel(it, names[it].orEmpty())
        }

    val channelCount: Int get() = byChannel.size
    val programmeCount: Int get() = byChannel.values.sumOf { it.size }

    /** tvg-id 精确对齐优先；名称只在唯一命中时对齐，歧义返回空待人工绑定。 */
    fun programmesFor(tvgId: String, channelName: String): List<EpgProgramme> {
        val match = EpgChannelMatcher.match(tvgId, channelName, guideChannels)
        return match.channelId?.let { byChannel[it] }.orEmpty()
    }

    /** 匹配诊断（待复核列表用）：歧义时给出候选频道 id。 */
    fun matchChannel(tvgId: String, channelName: String): EpgChannelMatcher.Match =
        EpgChannelMatcher.match(tvgId, channelName, guideChannels)

    /**
     * 按节目名搜节目单（直播专区「搜节目」）：只返回未结束的节目，
     * 正在播的排前面、其余按开始时间；结果带频道显示名供对齐频道卡。
     */
    fun searchProgrammes(query: String, nowMillis: Long, limit: Int = 60):
        List<Pair<String, EpgProgramme>> {
        val key = query.trim()
        if (key.isEmpty()) return emptyList()
        return byChannel.entries.flatMap { (channelId, list) ->
            val display = names[channelId] ?: channelId
            list.filter { it.stopMillis > nowMillis && it.title.contains(key, true) }
                .map { display to it }
        }.sortedWith(
            compareByDescending<Pair<String, EpgProgramme>> {
                nowMillis in it.second.startMillis until it.second.stopMillis
            }.thenBy { it.second.startMillis },
        ).take(limit)
    }

    /** 节目播出进度 0..1（频道卡/节目单进度条）；未开始 0、已结束 1。 */
    fun progressOf(programme: EpgProgramme, nowMillis: Long): Float {
        val span = programme.stopMillis - programme.startMillis
        if (span <= 0) return 0f
        return ((nowMillis - programme.startMillis).toFloat() / span).coerceIn(0f, 1f)
    }

    fun nowNext(tvgId: String, channelName: String, nowMillis: Long): Pair<EpgProgramme?, EpgProgramme?> {
        val list = programmesFor(tvgId, channelName)
        val current = list.firstOrNull { nowMillis in it.startMillis until it.stopMillis }
        val next = list.firstOrNull { it.startMillis > nowMillis }
        return current to next
    }

    companion object {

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

        /** XMLTV 节目单识别：<tv> 根 + channel/programme，且不是 CMS XML。 */
        fun isXmltv(text: String): Boolean {
            val head = text.trimStart().removePrefix("\uFEFF").trimStart()
            if (!head.startsWith("<")) return false
            val sample = head.take(8192).lowercase()
            return ("<!doctype tv" in sample || "<tv " in sample || "<tv>" in sample) &&
                ("<channel" in sample || "<programme" in head.lowercase())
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
