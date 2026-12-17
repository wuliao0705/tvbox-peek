package dev.yingzhou.app.subscription

// 作者：无聊
// 蒸馏思路：IPTV 播放器 EPG 自动匹配+待复核列表（patina-iptv AGPL-3.0、
// OwnTV_Mobile 许可证未核，均只学思路不抄代码）。保守匹配：同名多候选
// 绝不擅自选第一个串台，交上层让用户确认；+1/4K 等区分信息保留。

object EpgChannelMatcher {
data class GuideChannel(val id: String, val displayName: String = "")
enum class Kind { EXACT_ID, UNIQUE_NAME, AMBIGUOUS, UNMATCHED}
data class Match(val kind: Kind, val channelId: String? = null,
val candidates: List<String> = emptyList()) {
/** 只有精确 ID / 唯一名称可自动绑定；歧义须人工确认后才能用于回看。 */
val autoBindable: Boolean get() = kind == Kind.EXACT_ID || kind == Kind.UNIQUE_NAME
}

/** 全角转半角、去空白与分隔符、统一大小写；保留 + 与数字（CCTV1+1、4K 不合并）。 */
fun normalize(raw: String): String {
val sb = StringBuilder(raw.length)
for (ch in raw.trim()) {
val c = when {
ch.code in 0xFF01..0xFF5E -> (ch.code - 0xFEE0).toChar()
ch == '　' -> ' '
else -> ch
}
if (c.isWhitespace() || c in "-_·•.|/\\()[]") continue
sb.append(c.lowercaseChar())
}
return sb.toString()
}

fun match(tvgId: String, channelName: String, guide: List<GuideChannel>,
savedBinding: String? = null): Match {
val ids = guide.map { it.id}.toSet()
if (!savedBinding.isNullOrBlank() && savedBinding in ids)
return Match(Kind.EXACT_ID, savedBinding)
val id = tvgId.trim()
if (id.isNotEmpty() && id in ids) return Match(Kind.EXACT_ID, id)
// 名称键同时索引 displayName 与 id 本身；同键多频道 = 歧义。
val key = normalize(channelName).ifEmpty { normalize(id)}
if (key.isEmpty()) return Match(Kind.UNMATCHED)
val hits = guide.filter {
normalize(it.displayName) == key || normalize(it.id) == key
}.map { it.id}.distinct()
return when (hits.size) {
0 -> Match(Kind.UNMATCHED)
1 -> Match(Kind.UNIQUE_NAME, hits[0])
else -> Match(Kind.AMBIGUOUS, candidates = hits)
}
}
}
