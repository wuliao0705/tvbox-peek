package dev.yingzhou.app.player

// 作者：无聊
/**
* 逐线播放失败的人话诊断 + 源站坏证据标注（纯逻辑，可单测）。
*
* 口径：只有拿到源站侧实证（空 url、HTTP 4xx/5xx、解析服务未返回直链）才标
* 「源站/线路坏」；超时/DNS/断网可能是本机网络，不冤枉源站，标「未定性」。
* 自动换线与失败汇总共用这一套，避免各页各写一份文案。
*/
object LineFailureDiagnosis {

enum class Kind {
EMPTY_URL, PAN_LOGIN, LOGIN_REQUIRED, FORBIDDEN, NOT_FOUND, RATE_LIMIT, SERVER_ERROR,
TIMEOUT, NETWORK, DNS, PARSE_FAILED, CONTAINER, DECODER, HOST_UNSUPPORTED, UNKNOWN
}

data class Diagnosis(
val kind: Kind,
/** 一句人话：发生了什么 + 下一步。 */
val human: String,
/** 证据标注：源站坏 / 需登录 / 未定性（本机或网络）/ 本机问题。 */
val evidence: String,
/** true=有实证是源站/线路本身坏，换线比重试同线有用。 */
val sourceBad: Boolean,
/** true=同线重试（重新取址）可能自愈。 */
val retrySameLine: Boolean,
)

private fun httpCodeOf(text: String): Int =
Regex("""(?i)HTTP[/ ]?\d?(?:\.\d)?\s+(\d{3})\b|HTTP\s*(\d{3})\b""").find(text)
?.let { it.groupValues[1].ifBlank { it.groupValues[2] }.toIntOrNull() } ?: 0

/** 证据等级（12zx02 口径）：单次失败只是 E1，不足以判整站坏。 */
fun evidenceLevel(d: Diagnosis): String = when {
!d.sourceBad -> "E0/E1 未定性"
d.kind == Kind.EMPTY_URL -> "E1 单次空url（该线证据，非整站）"
else -> "E1 单次失败证据（非整站）"
}

/** 由失败文案（message+detail 拼）分类；登录/超时先判，其余 httpCode>0 优先按状态码。 */
fun classify(text: String, httpCode: Int = 0): Diagnosis {
val t = text.trim()
val code = if (httpCode > 0) httpCode else httpCodeOf(t)
return when {
// 顺序即口径（学 xiugou-tv 思路自研）：登录/超时先于空地址判。
// 源站常把「未登录，所以没给地址」「请求超时，未返回地址」写成一句，
// 若先命中空 url 字样，会把需登录/网络未定性误记成空线坏证据，
// 换线汇总与源站定性全被带偏；只有排除这两类后空地址才算空线。
"网盘" in t && ("登录" in t || "未返回" in t || "配置" in t) -> Diagnosis(
Kind.PAN_LOGIN, "网盘线没拿到地址：先在网盘配置登录对应网盘，或换非网盘线路",
"需登录（非源站坏）", sourceBad = false, retrySameLine = false)
"需要登录" in t || "请登录" in t || "未登录" in t || "登录后" in t ||
"登录失效" in t || "登录过期" in t || "登录状态" in t ||
"unauthorized" in t.lowercase() -> Diagnosis(
Kind.LOGIN_REQUIRED, "这条线要求登录账号后才能播：先登录对应账号，或换一条免登录线路",
"需登录（非源站坏）", sourceBad = false, retrySameLine = false)
code == 401 -> Diagnosis(
Kind.LOGIN_REQUIRED, "源站要求登录（HTTP 401）：先登录对应账号/网盘，或换线",
"需登录（非源站坏）", sourceBad = false, retrySameLine = false)
code == 0 && ("超时" in t || "timeout" in t.lowercase()) -> Diagnosis(
Kind.TIMEOUT, "连接超时：源站慢/挂了或本机网络差，未定性；已自动换线仍不行就查网络",
"未定性：超时（不算源站坏证据）", sourceBad = false, retrySameLine = true)
"播放地址为空" in t || "url 为空" in t || "没有播放地址" in t ||
"未返回地址" in t || "空 url" in t -> Diagnosis(
Kind.EMPTY_URL, "源站没返回播放地址（playerContent 的 url 为空）：这条线大概率已失效，换线",
"源站坏证据：空 url", sourceBad = true, retrySameLine = false)
code == 403 -> Diagnosis(
Kind.FORBIDDEN, "源站拒绝访问（HTTP 403）：防盗链、签名过期或地区限制；重新取址或换线",
"源站坏证据：HTTP 403（单次E1）", sourceBad = true, retrySameLine = true)
code == 404 || code == 410 -> Diagnosis(
Kind.NOT_FOUND, "播放地址已失效（HTTP $code）：源站删了这集或签名过期，换线",
"源站坏证据：HTTP $code", sourceBad = true, retrySameLine = true)
code == 429 -> Diagnosis(
Kind.RATE_LIMIT, "源站限流（HTTP 429）：稍等再试，或换线",
"源站限流（非失效）", sourceBad = false, retrySameLine = true)
code in 500..599 -> Diagnosis(
Kind.SERVER_ERROR, "源站服务器错误（HTTP $code）：源站自己的问题，换线或稍后再试",
"源站坏证据：HTTP $code", sourceBad = true, retrySameLine = true)
code > 0 -> Diagnosis(
Kind.UNKNOWN, "源站返回 HTTP $code：换一条线路试试",
"源站坏证据：HTTP $code", sourceBad = true, retrySameLine = false)
"域名解析" in t || "UnknownHost" in t || "DNS" in t -> Diagnosis(
Kind.DNS, "域名解析失败：本机网络/DNS 问题或源站域名已失效，未定性",
"未定性：DNS（不算源站坏证据）", sourceBad = false, retrySameLine = true)
"解析线还原失败" in t || "未返回直链" in t || "解析" in t && "失败" in t -> Diagnosis(
Kind.PARSE_FAILED, "解析服务没还原出直链：订阅的解析已失效或不支持这条线，换直链线路",
"源站坏证据：解析未返回直链", sourceBad = true, retrySameLine = false)
"连不上" in t || "连接被断" in t || "Connection" in t || "NETWORK" in t -> Diagnosis(
Kind.NETWORK, "连不上源站：本机网络或源站已失效，未定性；换线或查网络",
"未定性：连接失败（不算源站坏证据）", sourceBad = false, retrySameLine = true)
"不是可播媒体" in t || "PARSING" in t || "CONTAINER" in t -> Diagnosis(
Kind.CONTAINER, "地址返回的不是可播媒体（解析页/分享页没还原成功）：换直链线路",
"源站坏证据：返回非媒体内容", sourceBad = true, retrySameLine = false)
"解不了" in t || "DECOD" in t -> Diagnosis(
Kind.DECODER, "本机解不了这个编码：切软解/硬解，或换线路",
"本机问题（非源站坏）", sourceBad = false, retrySameLine = false)
"multiReq" in t || "webParse" in t || "UnsupportedOperation" in t -> Diagnosis(
Kind.HOST_UNSUPPORTED, "该 JAR 依赖宿主服务未接通：换站源或等宿主升级",
"宿主未接通（非源站坏）", sourceBad = false, retrySameLine = false)
else -> Diagnosis(
Kind.UNKNOWN, t.take(90).ifBlank { "播放失败：可重试重新取址，或换一条线路"},
"未定性", sourceBad = false, retrySameLine = true)
}
}

/**
* 自动换线顺序：同集有地址、未试过、按 lineRank（直链优先、网盘垫底）排序，
* 最多 maxAlternatives 条——旧逻辑按下标无限试，每条最长 60 秒，十几条线能挂十几分钟。
* 网盘线（rank>=60）只在没有其他备选时才排进名单，没登录试了也白试。
*/
fun autoSwitchOrder(
groups: List<Pair<String, List<String>>>,
currentGroup: Int,
episodeIndex: Int,
tried: Set<Int> = setOf(currentGroup),
maxAlternatives: Int = 3,
): List<Int> {
val candidates = groups.indices.filter { i ->
i!in tried && groups[i].second.getOrNull(episodeIndex)?.isNotBlank() == true
}.sortedWith(compareBy<Int> {
PlaybackChainRules.lineRank(groups[it].first, groups[it].second[episodeIndex])
}.thenBy { it})
val nonPan = candidates.filter {
PlaybackChainRules.lineRank(groups[it].first, groups[it].second[episodeIndex]) < 60
}
return (nonPan.ifEmpty { candidates}).take(maxAlternatives.coerceAtLeast(0))
}

/** 逐线诊断汇总（失败页 detail 用）：每条线一行，带证据标注，不带 URL/token。 */
fun summary(tried: List<Pair<String, Diagnosis>>): String {
if (tried.isEmpty()) return ""
val bad = tried.count { it.second.sourceBad}
return buildString {
append("逐线诊断（已试 ${tried.size} 条")
if (bad > 0) append("，其中 $bad 条有源站坏证据")
append("）：")
tried.forEach { (name, d) ->
append("\n· 「").append(name.ifBlank { "未命名线路"}).append("」")
.append(d.human).append("（").append(evidenceLevel(d)).append("）")
}
if (tried.all { it.second.sourceBad})
append("\n已试线路都有源站坏证据，建议换站源搜同名，或稍后再试。")
}
}
}
