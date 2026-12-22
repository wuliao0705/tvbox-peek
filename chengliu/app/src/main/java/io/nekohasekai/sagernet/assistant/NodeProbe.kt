package io.nekohasekai.sagernet.assistant

import android.content.Context
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.telephony.TelephonyManager
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.bg.proto.UrlTest
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.database.SagerDatabase
import io.nekohasekai.sagernet.ktx.app
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.security.MessageDigest

/**
 * App 端按用户自己手机网络测速筛选（DESIGN.md「App 端网络筛选」/ base-audit §6）。
 *
 * 机制：复用现有 [UrlTest]（bg/proto/UrlTest.kt -> TestInstance 起独立 sing-box
 * 实例跑 Libcore.urlTest，不干扰当前连接；与 ConfigurationFragment.urlTest()
 * 同一条路）。每个节点连续测 [ATTEMPTS] 次：
 *   latencyMs = 成功样本中位数，jitterMs = 成功样本极差（max-min），
 *   lossPct   = 失败次数 / 总次数 * 100。
 * 带宽 MVP 不测：bandwidthMbps 恒为 null 并在回执里如实标注，评分时把带宽
 * 权重按比例重分配给其余四项（见 [sampleScore]）。
 *
 * 评分公式与 chengliu-push/src/scoring.mjs 一致：
 *   latencyScore=clamp(100-latencyMs/3)  jitterScore=clamp(100-jitterMs*2)
 *   lossScore=clamp(100-lossPct*5)       bandwidthScore=clamp(bandwidthMbps/50*100)
 *   sample = .35*lat + .15*jitter + .20*loss + .20*bw + .10*successRate*100（失败=0）
 *   score  = EMA: 0.6*sample + 0.4*旧score；同一网络连续失败 >=3 轮 -> dead。
 * successRate 为该网络下累计成功轮次/累计轮次（与 scoring.mjs ScoreBook 同口径：
 * 先把本轮计入累计，再算 sample）。
 *
 * 结果按网络指纹分榜存 filesDir/assistant-scores.json（wifi 与 mobile 永不合并），
 * 并 POST /app/speed 回传（Bearer token，AssistantStore.serverUrl/deviceToken()）。
 * 网络指纹只回传类型 + SSID/运营商的 sha256 哈希前缀，不回明文。
 */
object NodeProbe {

    /** 每节点连续探测次数。 */
    const val ATTEMPTS = 3

    private const val SCORES_FILE = "assistant-scores.json"
    private val fileLock = Any()

    data class NetworkFingerprint(val type: String, val carrierHash: String) {
        /** 与 scoring.mjs networkKey 同形：`<type>:<carrierHash>`。 */
        val key: String get() = "$type:$carrierHash"
        fun toJson(): JSONObject = JSONObject()
            .put("type", type)
            .put("carrierHash", carrierHash)
            .put("networkKey", key)
    }

    /**
     * 当前网络指纹。type: wifi|mobile|ethernet|unknown；
     * carrierHash: wifi 取 SSID（拿不到退 BSSID，再拿不到 "unknown"），
     * mobile 取运营商名，均 sha256 后取前 16 位十六进制，不回明文。
     * 注意：无定位权限时 SSID 常为 "<unknown ssid>"，此时不同 WiFi 会落同一榜，
     * 这是权限限制下的如实降级，details 里以 ssidKnown 标明（见 probeAll）。
     */
    fun networkFingerprint(): NetworkFingerprint {
        return try {
            val cm = SagerNet.connectivity
            // activeNetwork 是 API 23+；minSdk 21 上退 allNetworks 首个。
            val network = if (android.os.Build.VERSION.SDK_INT >= 23) {
                cm.activeNetwork
            } else {
                @Suppress("DEPRECATION")
                cm.allNetworks.firstOrNull()
            }
            val caps = network?.let { cm.getNetworkCapabilities(it) }
            when {
                caps == null -> NetworkFingerprint("unknown", hash16("unknown"))
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> {
                    val wifi = app.applicationContext
                        .getSystemService(Context.WIFI_SERVICE) as? WifiManager
                    @Suppress("DEPRECATION")
                    val info = try {
                        wifi?.connectionInfo
                    } catch (e: SecurityException) {
                        null
                    }
                    val ssid = info?.ssid?.trim('"')?.takeIf {
                        it.isNotBlank() && it != "<unknown ssid>"
                    }
                    val raw = ssid ?: info?.bssid?.takeIf { it.isNotBlank() } ?: "unknown"
                    NetworkFingerprint("wifi", hash16("wifi:$raw"))
                }
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> {
                    val tm = app.getSystemService(Context.TELEPHONY_SERVICE)
                            as? TelephonyManager
                    val operator = tm?.networkOperatorName?.takeIf { it.isNotBlank() }
                        ?: tm?.simOperatorName?.takeIf { it.isNotBlank() }
                        ?: tm?.networkOperator?.takeIf { it.isNotBlank() }
                        ?: "unknown"
                    NetworkFingerprint("mobile", hash16("mobile:$operator"))
                }
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ->
                    NetworkFingerprint("ethernet", hash16("ethernet"))
                else -> NetworkFingerprint("unknown", hash16("unknown"))
            }
        } catch (e: Exception) {
            NetworkFingerprint("unknown", hash16("unknown"))
        }
    }

    private fun clamp(v: Double, a: Double = 0.0, b: Double = 100.0): Double =
        maxOf(a, minOf(b, v))

    /**
     * 单轮样本分。bandwidthMbps 为 null（MVP 不测带宽）时，把 .20 带宽权重
     * 按比例重分配：其余权重除以 0.8（lat .4375 / jitter .1875 / loss .25 /
     * success .125），并在回执 bandwidthNote 中注明。有带宽时用原公式。
     */
    fun sampleScore(
        success: Boolean,
        latencyMs: Double?,
        jitterMs: Double?,
        lossPct: Double?,
        bandwidthMbps: Double?,
        successRate: Double
    ): Double {
        if (!success) return 0.0
        val lat = clamp(100.0 - (latencyMs ?: 300.0) / 3.0)
        val jitter = clamp(100.0 - (jitterMs ?: 50.0) * 2.0)
        val loss = clamp(100.0 - (lossPct ?: 20.0) * 5.0)
        val succ = clamp(successRate * 100.0)
        return if (bandwidthMbps != null) {
            val bw = clamp(bandwidthMbps / 50.0 * 100.0)
            0.35 * lat + 0.15 * jitter + 0.20 * loss + 0.20 * bw + 0.10 * succ
        } else {
            (0.35 * lat + 0.15 * jitter + 0.20 * loss + 0.10 * succ) / 0.8
        }
    }

    /**
     * 测速一批节点并更新当前网络分榜。
     *
     * @param profileIds 指定节点；null 时按 [groupId] 取组内节点，两者都 null 取全部。
     * @param limit 最多测几个（按 userOrder 取前 limit 个），<=0 不限。
     * @param report 是否 POST /app/speed 回传；未配对/无 token 时跳过并如实标注。
     * @return {ok, network, networkKey, results[], ranking[], reported, reportError?,
     *          bandwidthNote, autoRepairedTo?}
     *         results 每项：{nodeId, profileId, name, success, latencyMs, jitterMs,
     *         lossPct, bandwidthMbps:null, score, consecutiveFails, dead, ts}
     */
    /** 测速进度回调：done 已完成数、total 总数、result 本节点结果（可为 null 表示阶段推进）。 */
    fun interface ProgressListener {
        fun onProgress(done: Int, total: Int, result: JSONObject?)
    }

    @Volatile
    var lastProgress: Triple<Int, Int, Boolean> = Triple(0, 0, false)
        private set

    suspend fun probeAll(
        profileIds: List<Long>? = null,
        groupId: Long? = null,
        limit: Int = 0,
        report: Boolean = true,
        onProgress: ProgressListener? = null
    ): JSONObject {
        val net = networkFingerprint()
        var profiles: List<ProxyEntity> = when {
            !profileIds.isNullOrEmpty() -> ProfileManager.getProfiles(profileIds)
            groupId != null && groupId > 0 -> SagerDatabase.proxyDao.getByGroup(groupId)
            else -> SagerDatabase.proxyDao.getAll()
        }
        if (limit > 0) profiles = profiles.take(limit)

        val results = JSONArray()
        if (profiles.isEmpty()) {
            return JSONObject()
                .put("ok", false)
                .put("network", net.toJson())
                .put("networkKey", net.key)
                .put("results", results)
                .put("ranking", rankingJson(net))
                .put("reported", false)
                .put("error", "no_profiles_to_probe")
                .put("bandwidthNote", BANDWIDTH_NOTE)
        }

        // ---- 测速引擎 v2（2026-12-22 重做，根因见审计）----
        // 旧：并发 5 分批屏障 × 每节点 3 次完整 URL Test × 3s 超时，
        //     152 节点含两成死节点就要 3 分钟以上。
        // 新：流水线（Semaphore 限流、无批屏障）+ 两阶段：
        //     ① TCPing 快筛：并发 32、超时 1s，死节点快速判死不进 URL Test；
        //        UDP 类协议 canTCPing=false 直达第二阶段。
        //     ② URL Test 精测：存活节点只测 1 次、并发 16、超时压到 ≤2s；
        //        排名前 20 再补测 2 次算中位数/抖动。
        //     小批量（≤8，含单节点详情）保持 3 次采样口径不变。
        // 理论上限（152 全死）：TCPing ⌈152/32⌉×1s≈5s；
        // 152 全活且全超时：5s + ⌈152/16⌉×2s + 补测 ⌈20/10⌉×4s ≈ 33s，
        // 典型混合场景（半数死、活节点 300ms）约 8–12s。不含实例启停开销，
        // 真机数字以实测为准。
        val total = profiles.size
        val doneCount = AtomicInteger(0)
        lastProgress = Triple(0, total, true)
        fun emit(r: JSONObject?) {
            val d = if (r == null) doneCount.get() else doneCount.incrementAndGet()
            lastProgress = Triple(d, total, d < total)
            if (r != null) writeProfileStatus(r)
            try { onProgress?.onProgress(d, total, r) } catch (e: Exception) { /* UI 回调不拖垮测速 */ }
        }
        val probed: List<JSONObject> = try {
            if (total <= SMALL_BATCH) {
                pipeline(profiles, SMALL_CONCURRENT) { profile ->
                    probeOne(profile).also { emit(it) }
                }
            } else {
                // ① TCPing 快筛
                val dnsCache = ConcurrentHashMap<String, String?>()
                val tcpResults = pipeline(profiles, TCP_CONCURRENT) { profile ->
                    tcpPing(profile, dnsCache)
                }
                val alive = mutableListOf<ProxyEntity>()
                val dead = mutableListOf<JSONObject>()
                profiles.forEachIndexed { i, profile ->
                    if (tcpResults[i]) alive.add(profile)
                    else dead.add(deadResult(profile, "tcping_timeout")).also { emit(it) }
                }
                // ② URL Test 精测 1 次
                val urlTimeout = DataStore.connectionTestTimeout.coerceIn(800, 2000)
                val firstRound = pipeline(alive, URL_CONCURRENT) { profile ->
                    probeAttempts(profile, attempts = 1, timeoutMs = urlTimeout)
                }
                // ③ 前 20 名补测 2 次（中位数/抖动），其余直接出结果
                val ranked = firstRound.filter { it.getBoolean("success") }
                    .sortedBy { it.optDouble("latencyMs", Double.MAX_VALUE) }
                val refineIds = ranked.take(REFINE_TOP).map { it.getLong("profileId") }.toSet()
                val byId = alive.associateBy { it.id }
                val refined = pipeline(
                    firstRound.filter { it.getLong("profileId") in refineIds },
                    REFINE_CONCURRENT
                ) { first ->
                    val profile = byId.getValue(first.getLong("profileId"))
                    val extra = probeAttempts(profile, attempts = 2, timeoutMs = urlTimeout)
                    mergeSamples(first, extra)
                }
                val refinedById = refined.associateBy { it.getLong("profileId") }
                val aliveResults = firstRound.map { r ->
                    (refinedById[r.getLong("profileId")] ?: r).also { emit(it) }
                }
                dead + aliveResults
            }
        } finally {
            lastProgress = Triple(doneCount.get(), total, false)
        }

        // 更新分榜（累计计数 -> sample -> EMA），与 scoring.mjs ScoreBook.report 同序。
        val book = loadBook()
        val networks = book.optJSONObject("networks") ?: JSONObject().also {
            book.put("networks", it)
        }
        val netEntry = networks.optJSONObject(net.key) ?: JSONObject().also {
            networks.put(net.key, it)
        }
        netEntry.put("type", net.type)
        netEntry.put("carrierHash", net.carrierHash)
        netEntry.put("updatedAt", System.currentTimeMillis())
        val entries = netEntry.optJSONObject("entries") ?: JSONObject().also {
            netEntry.put("entries", it)
        }
        for (r in probed) {
            val nodeKey = r.getString("nodeId")
            val e = entries.optJSONObject(nodeKey) ?: JSONObject()
                .put("nodeId", nodeKey)
                .put("probes", 0)
                .put("successes", 0)
                .put("consecutiveFails", 0)
            val probes = e.optInt("probes") + 1
            val successes = e.optInt("successes") + if (r.getBoolean("success")) 1 else 0
            val consecutiveFails =
                if (r.getBoolean("success")) 0 else e.optInt("consecutiveFails") + 1
            val sample = sampleScore(
                success = r.getBoolean("success"),
                latencyMs = r.optDoubleOrNull("latencyMs"),
                jitterMs = r.optDoubleOrNull("jitterMs"),
                lossPct = r.optDoubleOrNull("lossPct"),
                bandwidthMbps = null, // MVP 不测带宽
                successRate = successes.toDouble() / probes.toDouble()
            )
            val oldScore = if (e.has("score") && !e.isNull("score")) e.optDouble("score") else null
            val score = if (oldScore == null) sample else 0.6 * sample + 0.4 * oldScore
            e.put("profileId", r.getLong("profileId"))
            e.put("name", r.optString("name"))
            e.put("probes", probes)
            e.put("successes", successes)
            e.put("consecutiveFails", consecutiveFails)
            e.put("dead", consecutiveFails >= 3)
            e.put("score", round1(score))
            e.put("last", JSONObject(r.toString()))
            entries.put(nodeKey, e)

            r.put("score", round1(score))
            r.put("consecutiveFails", consecutiveFails)
            r.put("dead", consecutiveFails >= 3)
            results.put(r)
        }
        saveBook(book)

        // 回写节点 status/ping，与 ConfigurationFragment.urlTest() 同口径：
        // status 1=通(ping=延迟) 3=失败。只更新本轮测过的节点。
        for (r in probed) {
            val profile = ProfileManager.getProfile(r.getLong("profileId")) ?: continue
            if (r.getBoolean("success")) {
                profile.status = 1
                profile.ping = (r.optDoubleOrNull("latencyMs") ?: 0.0).toInt()
                profile.error = null
            } else {
                profile.status = 3
                profile.ping = 0
                profile.error = r.optString("error").ifBlank { "url_test_failed" }
            }
            ProfileManager.updateProfile(profile)
        }

        val out = JSONObject()
            .put("ok", true)
            .put("network", net.toJson())
            .put("networkKey", net.key)
            .put("results", results)
            .put("ranking", rankingJson(net, book))
            .put("bandwidthNote", BANDWIDTH_NOTE)

        // 自动修复：当前节点本轮测速失败（3 次全挂）且 autoRepair 开、未钉住、
        // 代理在跑 -> 切当前网络榜首。pinned 开时永不自动切（注册登录防风控）。
        val currentId = DataStore.selectedProxy
        val currentResult = probed.firstOrNull { it.getLong("profileId") == currentId }
        if (AssistantStore.autoRepair && !AssistantStore.pinned &&
            DataStore.serviceState.started &&
            currentResult != null && !currentResult.getBoolean("success")
        ) {
            val best = bestEntry(net, book, excludeProfileId = currentId)
            if (best != null) {
                val switched = switchTo(best.getLong("profileId"), startIfStopped = false)
                out.put("autoRepairedTo", switched)
                AssistantLog.append(
                    "auto_repair",
                    "当前节点测速失败，自动切到榜首 ${best.optString("name")}",
                    if (switched.optBoolean("ok")) "ok" else "failed"
                )
            } else {
                out.put("autoRepairSkipped", "no_alive_alternative")
            }
        }

        if (report) {
            val body = JSONObject()
                .put(
                    "network", JSONObject()
                        .put("type", net.type)
                        .put("carrierHash", net.carrierHash)
                )
                .put("results", results)
            val (code, error) = assistantPost("/app/speed", body)
            out.put("reported", code in 200..299)
            if (code !in 200..299) {
                out.put("reportHttpCode", code)
                out.put("reportError", error ?: "http_$code")
            }
        } else {
            out.put("reported", false)
        }
        return out
    }


    private const val SMALL_BATCH = 8
    private const val SMALL_CONCURRENT = 8
    private const val TCP_CONCURRENT = 32
    private const val TCP_TIMEOUT_MS = 1000
    private const val URL_CONCURRENT = 16
    private const val REFINE_CONCURRENT = 10
    private const val REFINE_TOP = 20

    /** 流水线并发：Semaphore 限流，快节点测完立刻补位，无批屏障。取消时不再启动新任务。 */
    private suspend fun <T, R> pipeline(
        items: List<T>,
        concurrent: Int,
        block: suspend (T) -> R
    ): List<R> = coroutineScope {
        val sem = Semaphore(concurrent.coerceAtLeast(1))
        items.map { item ->
            async(Dispatchers.IO) {
                sem.withPermit {
                    currentCoroutineContext().ensureActive()
                    block(item)
                }
            }
        }.awaitAll()
    }

    /** TCPing 快筛：直连节点服务器端口测握手。不能 TCPing 的协议直接放行到 URL Test。 */
    private fun tcpPing(profile: ProxyEntity, dnsCache: ConcurrentHashMap<String, String?>): Boolean {
        val bean = try { profile.requireBean() } catch (e: Exception) { return true }
        if (!bean.canTCPing()) return true
        val host = bean.serverAddress?.takeIf { it.isNotBlank() } ?: return true
        val port = bean.serverPort ?: return true
        val ip = dnsCache.computeIfAbsent(host) {
            try { InetAddress.getByName(it).hostAddress } catch (e: Exception) { null }
        } ?: return false
        var socket: Socket? = null
        return try {
            socket = SagerNet.underlyingNetwork?.socketFactory?.createSocket() ?: Socket()
            socket.soTimeout = TCP_TIMEOUT_MS
            socket.connect(InetSocketAddress(ip, port), TCP_TIMEOUT_MS)
            true
        } catch (e: Exception) {
            false
        } finally {
            try { socket?.close() } catch (e: Exception) { /* ignore */ }
        }
    }

    private fun deadResult(profile: ProxyEntity, error: String): JSONObject {
        val nodeId = AssistantStore.nodeIdOf(profile.id) ?: "profile:${profile.id}"
        return JSONObject()
            .put("nodeId", nodeId)
            .put("profileId", profile.id)
            .put("name", runCatching { profile.displayName() }.getOrDefault(""))
            .put("attempts", 1)
            .put("successCount", 0)
            .put("success", false)
            .put("latencyMs", JSONObject.NULL)
            .put("jitterMs", JSONObject.NULL)
            .put("lossPct", 100.0)
            .put("bandwidthMbps", JSONObject.NULL)
            .put("error", error)
            .put("ts", System.currentTimeMillis())
    }

    /** 增量回写节点 status/ping，测速过程中列表实时刷新（旧版测完全部才回写）。 */
    private fun writeProfileStatus(r: JSONObject) {
        try {
            val profile = ProfileManager.getProfile(r.getLong("profileId")) ?: return
            if (r.getBoolean("success")) {
                profile.status = 1
                profile.ping = (r.optDoubleOrNull("latencyMs") ?: 0.0).toInt()
                profile.error = null
            } else {
                profile.status = 3
                profile.ping = 0
                profile.error = r.optString("error").ifBlank { "url_test_failed" }
            }
            ProfileManager.updateProfile(profile)
        } catch (e: Exception) { /* 单节点回写失败不拖垮整轮 */ }
    }

    /** 指定次数 URL Test 采样，口径同 probeOne。 */
    private suspend fun probeAttempts(
        profile: ProxyEntity,
        attempts: Int,
        timeoutMs: Int? = null
    ): JSONObject {
        val latencies = mutableListOf<Int>()
        var lastError: String? = null
        repeat(attempts) {
            try {
                latencies.add(UrlTest(timeoutMs).doTest(profile))
            } catch (e: Exception) {
                lastError = e.message ?: e.javaClass.simpleName
            }
        }
        return buildResult(profile, attempts, latencies, lastError)
    }

    private fun buildResult(
        profile: ProxyEntity,
        attempts: Int,
        latencies: List<Int>,
        lastError: String?
    ): JSONObject {
        val nodeId = AssistantStore.nodeIdOf(profile.id) ?: "profile:${profile.id}"
        val r = JSONObject()
            .put("nodeId", nodeId)
            .put("profileId", profile.id)
            .put("name", runCatching { profile.displayName() }.getOrDefault(""))
            .put("attempts", attempts)
            .put("successCount", latencies.size)
            .put("lossPct", round1((attempts - latencies.size) * 100.0 / attempts.coerceAtLeast(1)))
            .put("bandwidthMbps", JSONObject.NULL)
            .put("ts", System.currentTimeMillis())
        if (latencies.isEmpty()) {
            r.put("success", false)
            r.put("latencyMs", JSONObject.NULL)
            r.put("jitterMs", JSONObject.NULL)
            if (lastError != null) r.put("error", lastError)
        } else {
            val sorted = latencies.sorted()
            val median = if (sorted.size % 2 == 1) {
                sorted[sorted.size / 2].toDouble()
            } else {
                (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2.0
            }
            r.put("success", true)
            r.put("latencyMs", round1(median))
            r.put("jitterMs", round1((sorted.last() - sorted.first()).toDouble()))
            r.put("samplesMs", JSONArray(latencies))
        }
        return r
    }

    /** 首轮 1 次 + 补测 2 次合并为 3 样本口径（中位数/抖动/丢包）。 */
    private fun mergeSamples(first: JSONObject, extra: JSONObject): JSONObject {
        val samples = mutableListOf<Int>()
        first.optJSONArray("samplesMs")?.let { arr ->
            for (i in 0 until arr.length()) samples.add(arr.optInt(i))
        }
        extra.optJSONArray("samplesMs")?.let { arr ->
            for (i in 0 until arr.length()) samples.add(arr.optInt(i))
        }
        val attempts = first.optInt("attempts", 1) + extra.optInt("attempts", 2)
        val profile = ProfileManager.getProfile(first.getLong("profileId"))
            ?: return first
        return buildResult(
            profile, attempts, samples,
            extra.optString("error").ifBlank { null }
        )
    }

    /** 单节点连续测 [ATTEMPTS] 次。UrlTest.doTest 成功返回延迟 ms，失败抛异常。 */
    private suspend fun probeOne(profile: ProxyEntity): JSONObject {
        val latencies = mutableListOf<Int>()
        var lastError: String? = null
        repeat(ATTEMPTS) {
            try {
                latencies.add(UrlTest().doTest(profile))
            } catch (e: Exception) {
                lastError = e.message ?: e.javaClass.simpleName
            }
        }
        val nodeId = AssistantStore.nodeIdOf(profile.id) ?: "profile:${profile.id}"
        val r = JSONObject()
            .put("nodeId", nodeId)
            .put("profileId", profile.id)
            .put("name", runCatching { profile.displayName() }.getOrDefault(""))
            .put("attempts", ATTEMPTS)
            .put("successCount", latencies.size)
            .put("lossPct", round1((ATTEMPTS - latencies.size) * 100.0 / ATTEMPTS))
            .put("bandwidthMbps", JSONObject.NULL)
            .put("ts", System.currentTimeMillis())
        if (latencies.isEmpty()) {
            r.put("success", false)
            r.put("latencyMs", JSONObject.NULL)
            r.put("jitterMs", JSONObject.NULL)
            if (lastError != null) r.put("error", lastError)
        } else {
            val sorted = latencies.sorted()
            val median = if (sorted.size % 2 == 1) {
                sorted[sorted.size / 2].toDouble()
            } else {
                (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2.0
            }
            r.put("success", true)
            r.put("latencyMs", round1(median))
            // 抖动 = 成功样本极差（任务口径）；只有 1 个成功样本时极差为 0。
            r.put("jitterMs", round1((sorted.last() - sorted.first()).toDouble()))
            r.put("samplesMs", JSONArray(latencies))
        }
        return r
    }

    /** 当前网络榜单（按 score 降序，dead 在后并标注）。 */
    fun ranking(net: NetworkFingerprint = networkFingerprint()): JSONArray =
        rankingJson(net)

    private fun rankingJson(net: NetworkFingerprint, book: JSONObject = loadBook()): JSONArray {
        val entries = book.optJSONObject("networks")
            ?.optJSONObject(net.key)
            ?.optJSONObject("entries")
            ?: return JSONArray()
        val list = mutableListOf<JSONObject>()
        val keys = entries.keys()
        while (keys.hasNext()) {
            val e = entries.optJSONObject(keys.next()) ?: continue
            list.add(
                JSONObject()
                    .put("nodeId", e.optString("nodeId"))
                    .put("profileId", e.optLong("profileId"))
                    .put("name", e.optString("name"))
                    .put("score", e.optDouble("score"))
                    .put("probes", e.optInt("probes"))
                    .put("successes", e.optInt("successes"))
                    .put("consecutiveFails", e.optInt("consecutiveFails"))
                    .put("dead", e.optBoolean("dead"))
                    .put(
                        "latencyMs",
                        e.optJSONObject("last")?.opt("latencyMs") ?: JSONObject.NULL
                    )
            )
        }
        list.sortWith(
            compareBy<JSONObject> { it.optBoolean("dead") }
                .thenByDescending { it.optDouble("score") }
        )
        return JSONArray(list)
    }

    private fun bestEntry(
        net: NetworkFingerprint,
        book: JSONObject = loadBook(),
        excludeProfileId: Long = 0L
    ): JSONObject? {
        val ranking = rankingJson(net, book)
        for (i in 0 until ranking.length()) {
            val e = ranking.optJSONObject(i) ?: continue
            if (e.optBoolean("dead")) continue
            val pid = e.optLong("profileId")
            if (pid <= 0 || pid == excludeProfileId) continue
            if (ProfileManager.getProfile(pid) == null) continue
            return e
        }
        return null
    }

    /**
     * 切到当前网络榜首。榜单为空时先全量测一轮再切。
     * pinned 开时不切（除非 [force]，仅供用户在 App 内明确操作时传 true；
     * 远程指令 select_best 不传 force）。
     */
    suspend fun selectBest(force: Boolean = false): JSONObject {
        if (AssistantStore.pinned && !force) {
            return JSONObject()
                .put("ok", false)
                .put("reason", "pinned")
                .put("summary", "已钉住当前节点（pinned），不自动切换")
                .put("network", networkFingerprint().toJson())
                .put("ranking", ranking())
        }
        val net = networkFingerprint()
        var best = bestEntry(net)
        var probed: JSONObject? = null
        if (best == null) {
            probed = probeAll()
            best = bestEntry(net)
        }
        if (best == null) {
            return JSONObject()
                .put("ok", false)
                .put("reason", "no_alive_node")
                .put("summary", "当前网络下没有可用节点（榜单为空或全部 dead）")
                .put("network", net.toJson())
                .put("ranking", ranking(net))
                .also { if (probed != null) it.put("probe", probed) }
        }
        val switched = switchTo(best.getLong("profileId"), startIfStopped = false)
        return JSONObject()
            .put("ok", switched.optBoolean("ok"))
            .put("summary", "已切到当前网络榜首 ${best.optString("name")}（score=${best.optDouble("score")}）")
            .put("network", net.toJson())
            .put("best", best)
            .put("switch", switched)
            .put("ranking", ranking(net))
            .also { if (probed != null) it.put("probe", probed) }
    }

    /**
     * 切换选中节点：写 DataStore.selectedProxy；代理在跑则 reloadService，
     * 没跑且 [startIfStopped] 则 startService（VPN 未授权时系统会拉起
     * VpnRequestActivity 让用户当面确认，远程无法绕过，回执里标注）。
     * 与 ConfigurationFragment.selectProfile / SwitchActivity.returnProfile 同口径。
     */
    suspend fun switchTo(profileId: Long, startIfStopped: Boolean): JSONObject {
        val profile = ProfileManager.getProfile(profileId)
            ?: return JSONObject()
                .put("ok", false)
                .put("reason", "node_not_found")
                .put("profileId", profileId)
        val old = DataStore.selectedProxy
        DataStore.selectedProxy = profileId
        DataStore.selectedGroup = profile.groupId
        ProfileManager.postUpdate(old, noTraffic = true)
        ProfileManager.postUpdate(profileId, noTraffic = true)
        val state = DataStore.serviceState
        val action: String
        var needsVpnConsent = false
        when {
            state.canStop -> {
                SagerNet.reloadService()
                action = "reload"
            }
            startIfStopped -> {
                needsVpnConsent = DataStore.serviceMode == io.nekohasekai.sagernet.Key.MODE_VPN &&
                    android.net.VpnService.prepare(app) != null
                SagerNet.startService()
                action = "start"
            }
            else -> action = "select_only"
        }
        return JSONObject()
            .put("ok", true)
            .put("profileId", profileId)
            .put("nodeId", AssistantStore.nodeIdOf(profileId) ?: JSONObject.NULL)
            .put("name", runCatching { profile.displayName() }.getOrDefault(""))
            .put("previousProfileId", old)
            .put("action", action)
            .put("needsUserVpnConsent", needsVpnConsent)
            .put("serviceState", state.name)
    }

    // ---- 分榜文件 ----

    private fun scoresFile(): File = File(app.filesDir, SCORES_FILE)

    private fun loadBook(): JSONObject = synchronized(fileLock) {
        try {
            val f = scoresFile()
            if (f.exists()) JSONObject(f.readText()) else JSONObject().put("version", 1)
        } catch (e: Exception) {
            JSONObject().put("version", 1)
        }
    }

    private fun saveBook(book: JSONObject) {
        synchronized(fileLock) {
            try {
                scoresFile().writeText(book.toString())
            } catch (e: Exception) {
                AssistantLog.append("speedtest", "分榜落盘失败: ${e.message}", "failed")
            }
        }
    }

    const val BANDWIDTH_NOTE =
        "bandwidthMbps=null：MVP 不测带宽，评分时带宽权重(.20)已按比例重分配给延迟/抖动/丢包/成功率"
}

/** sha256 十六进制（小写）。configHash 口径：sha256(protocol|config)。 */
internal fun sha256Hex(s: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
}

internal fun hash16(s: String): String = sha256Hex(s).take(16)

internal fun round1(v: Double): Double = Math.round(v * 10.0) / 10.0

internal fun JSONObject.optDoubleOrNull(key: String): Double? =
    if (has(key) && !isNull(key)) optDouble(key) else null

/**
 * POST JSON 到助手后端（AssistantStore.serverUrl + path），Bearer token 鉴权
 * （与 chengliu-push src/client.mjs / server.mjs appAuth 同口径）。
 * 返回 (httpCode, error?)；未配对/无 token/地址为空时返回 (0, reason) 不发请求。
 * 不记录请求体（可能含节点密文），不打 token 日志。
 */
internal suspend fun assistantPost(path: String, body: JSONObject): Pair<Int, String?> {
    val base = AssistantStore.serverUrl.trim().trimEnd('/')
    val token = AssistantStore.deviceToken()
    if (base.isBlank() || base.contains("example.invalid"))
        return 0 to "server_url_not_configured"
    if (token.isNullOrBlank()) return 0 to "not_paired"
    return withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(base + path).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 8000
                readTimeout = 8000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Authorization", "Bearer $token")
            }
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            // 读掉响应体避免连接泄漏；内容不进日志（可能含回执细节）。
            try {
                (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.readText()
            } catch (e: Exception) {
                // ignore
            }
            code to if (code in 200..299) null else "http_$code"
        } catch (e: Exception) {
            0 to (e.message ?: e.javaClass.simpleName)
        } finally {
            conn?.disconnect()
        }
    }
}
