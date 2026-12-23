package dev.yingzhou.app.ui.search

/**
 * 搜索无结果智能改写（自主想法 04，纯逻辑可单测）。
 *
 * 原词搜完零结果时按序生成改写候选自动重试，每条带原因明示
 * 「已按 X 搜索」。原词有结果永不改写（调用方保证）；候选与原词
 * 相同/过短（<2 字）/重复一律剔除，最多 3 条，防无结果时连环轰源。
 * 繁简只做常用字映射（片名高频字），不冒充完整繁简转换。
 */
object SearchQueryRewrite {

    data class Candidate(val keyword: String, val reason: String)

    const val MAX_CANDIDATES = 3

    private val SEASON_SUFFIX = Regex(
        "(第[0-9一二三四五六七八九十]+季|season\\s*[0-9]+|s[0-9]{1,2})$",
        RegexOption.IGNORE_CASE,
    )
    private val YEAR_SUFFIX = Regex("[\\(（]?\\s*(19|20)[0-9]{2}\\s*[\\)）]?$")
    private val BRACKET_TAIL = Regex("[\\(（\\[【][^\\)）\\]】]*[\\)）\\]】]$")
    private val EDITION_SUFFIX = Regex("(剧场版|电影版|电视剧版|动画版|真人版|完整版|高清版)$")

    // 片名高频繁体字 -> 简体（只收无歧义常用字）。
    private val TRAD_TO_SIMP = mapOf(
        '愛' to '爱', '國' to '国', '劇' to '剧', '場' to '场', '戰' to '战',
        '龍' to '龙', '鳳' to '凤', '俠' to '侠', '劍' to '剑', '靈' to '灵',
        '夢' to '梦', '緣' to '缘', '戀' to '恋', '歡' to '欢', '樂' to '乐',
        '風' to '风', '雲' to '云', '煙' to '烟', '燈' to '灯', '門' to '门',
        '開' to '开', '關' to '关', '時' to '时', '間' to '间', '這' to '这',
        '裡' to '里', '後' to '后', '來' to '来', '還' to '还', '過' to '过',
        '進' to '进', '遠' to '远', '邊' to '边', '達' to '达', '選' to '选',
        '驚' to '惊', '險' to '险', '歷' to '历', '傳' to '传',
        '說' to '说', '話' to '话', '語' to '语', '認' to '认', '識' to '识',
        '記' to '记', '憶' to '忆', '淚' to '泪', '傷' to '伤', '痛' to '痛',
        '醫' to '医', '院' to '院', '師' to '师', '學' to '学', '校' to '校',
        '園' to '园', '島' to '岛', '灣' to '湾', '港' to '港', '澳' to '澳',
        '雙' to '双', '單' to '单', '獨' to '独', '無' to '无', '萬' to '万',
        '億' to '亿', '錢' to '钱', '銀' to '银', '鐵' to '铁', '鋼' to '钢',
        '殺' to '杀', '敵' to '敌', '軍' to '军', '將' to '将', '帥' to '帅',
        '王' to '王', '皇' to '皇', '宮' to '宫', '殿' to '殿', '閣' to '阁',
        '樓' to '楼', '城' to '城', '鎮' to '镇', '鄉' to '乡', '村' to '村',
        '書' to '书', '畫' to '画', '詩' to '诗', '歌' to '歌', '舞' to '舞',
        '戲' to '戏', '藝' to '艺', '術' to '术', '徒' to '徒',
        '歸' to '归', '離' to '离', '別' to '别', '尋' to '寻',
        '覓' to '觅', '蹤' to '踪', '跡' to '迹', '謎' to '谜', '案' to '案',
        '偵' to '侦', '探' to '探', '警' to '警', '匪' to '匪', '盜' to '盗',
        '賊' to '贼', '騙' to '骗', '詐' to '诈', '謀' to '谋', '計' to '计',
        '詭' to '诡', '異' to '异', '怪' to '怪', '獸' to '兽', '鳥' to '鸟',
        '魚' to '鱼', '貓' to '猫', '馬' to '马', '豬' to '猪', '雞' to '鸡',
        '鴨' to '鸭', '鵝' to '鹅', '龜' to '龟', '蛇' to '蛇', '虎' to '虎',
        '獅' to '狮', '象' to '象', '熊' to '熊', '狼' to '狼', '狐' to '狐',
        '兔' to '兔', '鼠' to '鼠', '牛' to '牛', '羊' to '羊', '猴' to '猴',
    )

    fun toSimplified(text: String): String =
        text.map { TRAD_TO_SIMP[it] ?: it }.joinToString("")

    fun candidates(original: String): List<Candidate> {
        val base = original.trim().replace(Regex("\\s+"), " ")
        if (base.length < 2) return emptyList()
        val out = mutableListOf<Candidate>()
        fun offer(keyword: String, reason: String) {
            val clean = keyword.trim().replace(Regex("\\s+"), " ")
            if (clean.length < 2 || clean.equals(base, ignoreCase = true)) return
            if (out.any { it.keyword.equals(clean, ignoreCase = true) }) return
            if (out.size < MAX_CANDIDATES) out += Candidate(clean, reason)
        }
        // 1) 去季/年/版本/括号尾注：源站常只登记剧名本体。
        var stripped = base
        stripped = stripped.replace(SEASON_SUFFIX, "").trim()
        stripped = stripped.replace(YEAR_SUFFIX, "").trim()
        stripped = stripped.replace(EDITION_SUFFIX, "").trim()
        stripped = stripped.replace(BRACKET_TAIL, "").trim()
        offer(stripped, "去掉季/年份等尾注")
        // 2) 繁转简（对去尾注结果再转，组合改写一次到位）。
        offer(toSimplified(stripped), "繁体转简体")
        offer(toSimplified(base), "繁体转简体")
        // 3) 冒号/破折号前主标题：「庆余年：外传」->「庆余年」。
        val head = base.split('：', ':', '—', '-', '·').firstOrNull().orEmpty().trim()
        if (head.length >= 2 && head != base) offer(head, "只搜主标题")
        // 4) 去标点空格：源站标题常无标点。
        offer(base.replace(Regex("[\\s·・:：\\-—_.,，。!！?？'\"“”‘’()（）\\[\\]/\\\\|]+"), ""),
            "去掉标点空格")
        return out
    }

    /** 明示文案：用户必须知道现在搜的不是原词。 */
    fun notice(original: String, candidate: Candidate): String =
        "「$original」没有结果，已${candidate.reason}按「${candidate.keyword}」重新搜索"
}
