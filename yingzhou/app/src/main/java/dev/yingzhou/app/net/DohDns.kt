package dev.yingzhou.app.net

import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * 配置自带 hosts 映射登记表（TVBox/FongMi 形态 "host=ip" 或 "ip host"）。
 * 导入配置时登记，DNS 层优先命中；只存内存，重启后随接口更新恢复。
 * 只接受 IP 字面量，域名别名不登记（防配置把任意域名劫持到第三方域名）。
 */
object HostsRegistry {
    private val map = ConcurrentHashMap<String, List<InetAddress>>()

    fun register(entries: List<String>) {
        for (entry in entries) {
            val parsed = parseEntry(entry) ?: continue
            map[parsed.first] = parsed.second
        }
    }

    fun lookup(hostname: String): List<InetAddress>? =
        map[normalizeHost(hostname)] ?: map[hostname.lowercase()]

    /** 注册与查询统一 punycode，避免中文域名登记后查不到。 */
    internal fun normalizeHost(host: String): String = host.lowercase().split('.')
        .joinToString(".") { label ->
            if (label.all { it.code < 128 }) label
            else runCatching { java.net.IDN.toASCII(label) }.getOrDefault(label)
        }

    /** "host=1.2.3.4" / "1.2.3.4 host" / "host 1.2.3.4" → (host, [ip])。 */
    internal fun parseEntry(entry: String): Pair<String, List<InetAddress>>? {
        val parts = entry.trim().split(Regex("[=\\s]+")).filter { it.isNotBlank() }
        if (parts.size != 2) return null
        val (host, ip) = if (isIpLiteral(parts[1])) parts[0] to parts[1]
            else if (isIpLiteral(parts[0])) parts[1] to parts[0] else return null
        val address = runCatching { InetAddress.getByName(ip) }.getOrNull() ?: return null
        return normalizeHost(host) to listOf(address)
    }

    internal fun isIpLiteral(value: String): Boolean =
        value.matches(Regex("\\d{1,3}(\\.\\d{1,3}){3}")) || (':' in value && value.all {
            it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' })
}

/**
 * DNS 兜底：系统解析优先，失败或疑似污染时走 DoH 多提供商。
 *
 * 顺序：hosts 映射 → 系统 DNS → DoH（阿里 223.5.5.5 → Cloudflare 1.1.1.1
 * → Google 8.8.8.8，均为 IP 直连的 dns-json 接口，不依赖本机 DNS）。
 * 污染启发式：系统结果全是保留/私有地址而域名不是本地域名时，视为疑似
 * 劫持，改用 DoH 结果（DoH 也失败则回系统结果，不比现状差）。
 * DoH 结果缓存 5 分钟；查询走独立 client（IP 字面量不触发递归解析）。
 * 挂在 SharedHttp 底座，接口导入与播放取链共用。
 */
object DohDns : Dns {
    private data class Cached(val at: Long, val addresses: List<InetAddress>, val ttlNanos: Long)
    private val cache = ConcurrentHashMap<String, Cached>()

    private val providers = listOf(
        "https://223.5.5.5/resolve",
        "https://1.1.1.1/dns-query",
        "https://8.8.8.8/resolve",
    )

    private val dohClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(3, TimeUnit.SECONDS)
            .callTimeout(4, TimeUnit.SECONDS)
            .build()
    }

    override fun lookup(hostname: String): List<InetAddress> {
        HostsRegistry.lookup(hostname)?.let { return it }
        val system = runCatching { Dns.SYSTEM.lookup(hostname) }.getOrNull()
            ?.takeIf { it.isNotEmpty() }
        if (system != null && !looksPolluted(hostname, system)) return system
        dohLookup(hostname)?.let { return it }
        // 不可用地址（any-local/组播）不回退给连接层冒充解析成功。
        system?.filterNot { it.isAnyLocalAddress || it.isMulticastAddress }
            ?.takeIf { it.isNotEmpty() }?.let { return it }
        throw UnknownHostException(
            "域名解析失败：$hostname（系统与 DoH 均未解析成功，请检查网络或确认域名有效）")
    }

    /** 系统结果全为私有/保留地址且域名非本地域：疑似 DNS 污染/劫持。 */
    internal fun looksPolluted(hostname: String, addresses: List<InetAddress>): Boolean {
        val host = hostname.lowercase()
        // 本地弹幕服务等本地域名直连不走 DoH：localhost/*.localhost/单标签
        // 主机名/局域网后缀一律不判污染（31 回归修复）。
        if (host == "localhost" || host.endsWith(".localhost") || '.' !in host ||
            host.endsWith(".local") || host.endsWith(".lan") ||
            host.endsWith(".home") || host.endsWith(".internal")) return false
        if (HostsRegistry.isIpLiteral(host)) return false
        // 私网地址（siteLocal/linkLocal）可能是公司 VPN/内网源站的合法
        // 分流解析，不判污染；只有回环/任意/组播这类不可能作远端目标的
        // 全量结果才判疑似劫持（Ai868 评审 P1-02）。
        return addresses.isNotEmpty() && addresses.all {
            it.isLoopbackAddress || it.isAnyLocalAddress || it.isMulticastAddress
        }
    }

    private fun dohLookup(hostname: String): List<InetAddress>? {
        cache[hostname]?.takeIf { System.nanoTime() - it.at < it.ttlNanos }
            ?.let { return it.addresses }
        // 全 DoH 阶段统一 6 秒预算，串行三家不拖死导入/取链（评审 P2-01）。
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(6)
        for (provider in providers) {
            if (System.nanoTime() >= deadline) break
            val result = runCatching { queryProvider(provider, hostname, deadline) }.getOrNull()
            val addresses = result?.first
            if (!addresses.isNullOrEmpty()) {
                val ttlSec = (result.second ?: 300).let { if (it == 0) 0 else it.coerceIn(30, 300) }
                if (ttlSec > 0) cache[hostname] = Cached(System.nanoTime(), addresses,
                    TimeUnit.SECONDS.toNanos(ttlSec.toLong()))
                if (cache.size > 512) cache.clear()
                dev.yingzhou.app.diagnostics.AppLog.record("网络", "DoH 解析", level = "WARN",
                    detail = "$hostname 经 $provider 解析成功（${addresses.size} 条）")
                return addresses
            }
        }
        return null
    }

    /** A 与 AAAA 都查（双栈回退，评审 P2-02），受统一预算约束。 */
    private fun queryProvider(provider: String, hostname: String,
        deadline: Long): Pair<List<InetAddress>, Int?> {
        val out = mutableListOf<InetAddress>()
        var ttl: Int? = null
        for (type in listOf("A", "AAAA")) {
            val remaining = deadline - System.nanoTime()
            if (remaining <= 0) break
            val request = Request.Builder()
                .url("$provider?name=${HostsRegistry.normalizeHost(hostname)}&type=$type")
                .header("Accept", "application/dns-json")
                .build()
            val call = dohClient.newCall(request)
            call.timeout().timeout(remaining, TimeUnit.NANOSECONDS)
            call.execute().use { response ->
                if (!response.isSuccessful) return@use
                val body = response.body?.string().orEmpty()
                out += parseDnsJson(body)
                parseDnsJsonTtl(body)?.let { ttl = minOf(ttl ?: it, it) }
            }
        }
        return out.distinct() to ttl
    }

    /** Answer 记录最小 TTL（秒）；无记录返回 null。 */
    internal fun parseDnsJsonTtl(body: String): Int? {
        val answers = runCatching { JSONObject(body).optJSONArray("Answer") }.getOrNull()
            ?: return null
        return (0 until answers.length()).mapNotNull { i ->
            answers.optJSONObject(i)?.takeIf { it.has("TTL") }?.optInt("TTL")
        }.minOrNull()
    }

    /** dns-json Answer 数组 → IP 字面量地址（CNAME 等非 IP 记录跳过）。 */
    internal fun parseDnsJson(body: String): List<InetAddress> {
        val answers = runCatching { JSONObject(body).optJSONArray("Answer") }.getOrNull()
            ?: return emptyList()
        return (0 until answers.length()).mapNotNull { i ->
            val data = answers.optJSONObject(i)?.optString("data")?.trim().orEmpty()
            if (HostsRegistry.isIpLiteral(data))
                runCatching { InetAddress.getByName(data) }.getOrNull() else null
        }
    }
}
