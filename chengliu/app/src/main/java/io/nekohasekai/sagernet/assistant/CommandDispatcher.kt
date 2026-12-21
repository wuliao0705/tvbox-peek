package io.nekohasekai.sagernet.assistant

import io.nekohasekai.sagernet.BuildConfig
import io.nekohasekai.sagernet.GroupType
import io.nekohasekai.sagernet.Key
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.TunImplementation
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.GroupManager
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.database.ProxyGroup
import io.nekohasekai.sagernet.database.RuleEntity
import io.nekohasekai.sagernet.database.SagerDatabase
import io.nekohasekai.sagernet.database.SubscriptionBean
import io.nekohasekai.sagernet.fmt.AbstractBean
import io.nekohasekai.sagernet.group.GroupUpdater
import io.nekohasekai.sagernet.group.RawUpdater
import io.nekohasekai.sagernet.ktx.app
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * 远程指令执行层（DESIGN.md「远程指令集与三级权限」/ base-audit §4、§6）。
 *
 * 入口：[handle]。通道层（WebSocket/聊天）把下行消息拆成 type + payload 后调用；
 * payload 两种形状都接受：
 *   1. 指令信封 {commandId, type, params:{...}, authorisedBy}（服务端 command 形状）
 *   2. 裸 params（nodes.push 的 {nodes:[...]}，或 App 内聊天直接构造）
 * authorisedBy 从 payload 或 params 里取。
 *
 * 三级权限在 App 端复检（与 chengliu-push/src/commands.mjs 完全一致，不信任服务端）：
 *   safe      自动执行
 *   sensitive 须 authorisedBy 为 user_chat 或 app_confirm，否则返回拒绝回执
 *   forbidden / 未知指令永远拒绝
 * 另外：未配对/已撤销（AssistantStore.paired=false）时，除 app_confirm（用户在
 * App 内当面确认）外一律拒绝——一键撤销后远程指令全部失效（DESIGN.md 安全节）。
 *
 * 每条指令写 AssistantLog 并返回回执 {ok, type, tier, summary, details, ts}。
 * 删除类指令先进回收站 filesDir/assistant-recycle.json（单链+元数据），
 * nodes.restore 可恢复；改配置类指令（rules/per_app/dns/tun）改前把旧值快照
 * 写进 AssistantLog（kind="<type>.snapshot"）再应用并 reload。
 */
object CommandDispatcher {

    const val PUSH_GROUP_NAME = UserNodeSync.PUSH_GROUP_NAME
    private const val RECYCLE_FILE = "assistant-recycle.json"
    private val recycleLock = Any()

    /** 与 commands.mjs COMMAND_TIERS 一致；"select_best" 为 speedtest.select_best 的别名。 */
    private val TIERS = mapOf(
        "nodes.push" to "safe",
        "nodes.import_subscription" to "safe",
        "nodes.dedupe" to "safe",
        "nodes.rename" to "safe",
        "nodes.group" to "safe",
        "nodes.reorder" to "safe",
        "nodes.mark_dead" to "safe",
        "nodes.restore" to "safe",
        "nodes.clean_dead" to "sensitive",
        "nodes.delete" to "sensitive",
        "nodes.delete_all" to "sensitive",
        "node.switch" to "sensitive",
        "proxy.on" to "safe",
        "proxy.off" to "sensitive",
        "speedtest.all" to "safe",
        "speedtest.select_best" to "safe",
        "select_best" to "safe",
        "rules.update" to "sensitive",
        "per_app.update" to "sensitive",
        "dns.update" to "sensitive",
        "tun.update" to "sensitive",
        "auto_repair.enable" to "safe",
        "status.query" to "safe",
        "diagnostics.request" to "safe",
        "traffic.read_other_apps" to "forbidden",
        "traffic.intercept" to "forbidden",
        "credentials.export" to "forbidden",
        "device.shell" to "forbidden"
    )

    private fun receipt(
        ok: Boolean,
        type: String,
        tier: String,
        summary: String,
        details: JSONObject = JSONObject()
    ): JSONObject = JSONObject()
        .put("ok", ok)
        .put("type", type)
        .put("tier", tier)
        .put("summary", summary)
        .put("details", details)
        .put("ts", System.currentTimeMillis())

    suspend fun handle(type: String, payload: JSONObject): JSONObject {
        // 通道层下行 type="command" 时，payload 是指令信封
        // {commandId,type,params,authorisedBy}，真实指令类型在 payload.type。
        val effectiveType = if (type == "command") {
            payload.optString("type").ifBlank { type }
        } else type
        val params = payload.optJSONObject("params") ?: payload
        val authorisedBy = payload.optString("authorisedBy")
            .ifBlank { params.optString("authorisedBy") }
        val tier = TIERS[effectiveType] ?: "forbidden"

        val result: JSONObject = try {
            when {
                tier == "forbidden" -> receipt(
                    false, effectiveType, tier,
                    if (TIERS.containsKey(effectiveType)) "禁止类指令，永远拒绝: $effectiveType"
                    else "未知指令，拒绝: $effectiveType",
                    JSONObject().put(
                        "reason",
                        if (TIERS.containsKey(effectiveType)) "forbidden_command" else "unknown_command"
                    )
                )
                !AssistantStore.paired && authorisedBy != "app_confirm" -> receipt(
                    false, effectiveType, tier,
                    "助手未配对或已被撤销，拒绝远程指令",
                    JSONObject().put("reason", "assistant_not_paired_or_revoked")
                )
                tier == "sensitive" && authorisedBy !in listOf("user_chat", "app_confirm") ->
                    receipt(
                        false, effectiveType, tier,
                        "敏感指令须用户聊天明确下令或 App 内确认（authorisedBy=user_chat|app_confirm）",
                        JSONObject()
                            .put("reason", "sensitive_needs_confirmation")
                            .put("requiredAuthorisedBy", JSONArray(listOf("user_chat", "app_confirm")))
                    )
                else -> dispatch(effectiveType, params)
            }
        } catch (e: Exception) {
            receipt(
                false, effectiveType, tier,
                "指令执行异常: ${e.message ?: e.javaClass.simpleName}",
                JSONObject().put("reason", "exception")
                    .put("error", e.message ?: e.javaClass.simpleName)
            )
        }

        AssistantLog.append(
            effectiveType,
            result.optString("summary"),
            if (result.optBoolean("ok")) "ok" else "failed"
        )
        return result
    }

    private suspend fun dispatch(type: String, params: JSONObject): JSONObject {
        val tier = TIERS[type] ?: "forbidden"
        return when (type) {
            "nodes.push" -> pushNodes(params, tier)
            "nodes.import_subscription" -> importSubscription(params, tier)
            "node.switch" -> switchNode(params, tier)
            "proxy.on" -> proxyOn(tier)
            "proxy.off" -> {
                val was = DataStore.serviceState
                SagerNet.stopService()
                receipt(
                    true, type, tier, "已发送关闭代理指令（原状态 ${was.name}）",
                    JSONObject().put("previousState", was.name)
                )
            }
            "status.query" -> receipt(true, type, tier, "状态查询完成", statusJson())
            "diagnostics.request" -> diagnostics(tier)
            "nodes.rename" -> renameNode(params, tier)
            "nodes.group" -> moveNodeToGroup(params, tier)
            "nodes.reorder" -> reorderNodes(params, tier)
            "nodes.mark_dead" -> markDead(params, tier)
            "nodes.dedupe" -> dedupe(params, tier)
            "nodes.delete" -> deleteNodes(params, tier, type)
            "nodes.delete_all" -> deleteAll(params, tier)
            "nodes.clean_dead" -> cleanDead(params, tier)
            "nodes.restore" -> restore(params, tier)
            "rules.update" -> updateRules(params, tier)
            "per_app.update" -> updatePerApp(params, tier)
            "dns.update" -> updateDns(params, tier)
            "tun.update" -> updateTun(params, tier)
            "speedtest.all" -> speedtestAll(params, tier)
            "speedtest.select_best", "select_best" -> selectBest(params, tier)
            "auto_repair.enable" -> {
                if (params.has("enabled")) {
                    AssistantStore.autoRepair = params.optBoolean("enabled", true)
                } else {
                    AssistantStore.autoRepair = true
                }
                if (params.has("pinned")) {
                    AssistantStore.pinned = params.optBoolean("pinned")
                }
                receipt(
                    true, type, tier,
                    "自动修复=${AssistantStore.autoRepair}，钉住=${AssistantStore.pinned}",
                    JSONObject()
                        .put("autoRepair", AssistantStore.autoRepair)
                        .put("pinned", AssistantStore.pinned)
                )
            }
            else -> receipt(
                false, type, tier, "未实现指令: $type",
                JSONObject().put("reason", "unhandled")
            )
        }
    }

    // ---------- 节点解析/定位 helpers ----------

    /** 按 profileId / nodeId（映射表）/ name 定位单个节点。 */
    private fun resolveProfile(params: JSONObject): ProxyEntity? {
        val pid = params.optLong("profileId", 0L)
        if (pid > 0) ProfileManager.getProfile(pid)?.let { return it }
        val nodeId = params.optString("nodeId")
        if (nodeId.isNotBlank()) {
            AssistantStore.profileIdFor(nodeId)?.let { mapped ->
                ProfileManager.getProfile(mapped)?.let { return it }
            }
        }
        val name = params.optString("name")
        if (name.isNotBlank()) {
            return SagerDatabase.proxyDao.getAll()
                .firstOrNull { runCatching { it.displayName() }.getOrDefault("") == name }
        }
        return null
    }

    /**
     * 批量定位：profileIds[] / nodeIds[] / 单个 nodeId|profileId /
     * group（组名）/ groupId / all=true。都未给时返回空。
     */
    private fun resolveProfiles(params: JSONObject): List<ProxyEntity> {
        val out = LinkedHashMap<Long, ProxyEntity>()
        fun add(p: ProxyEntity?) {
            if (p != null) out[p.id] = p
        }
        params.optJSONArray("profileIds")?.let { arr ->
            for (i in 0 until arr.length()) add(ProfileManager.getProfile(arr.optLong(i)))
        }
        params.optJSONArray("nodeIds")?.let { arr ->
            for (i in 0 until arr.length()) {
                val nodeId = arr.optString(i)
                AssistantStore.profileIdFor(nodeId)?.let { add(ProfileManager.getProfile(it)) }
            }
        }
        if (out.isEmpty()) add(resolveProfile(params))
        if (out.isEmpty() && params.optBoolean("all")) {
            SagerDatabase.proxyDao.getAll().forEach { add(it) }
        }
        if (out.isEmpty()) {
            val groupName = params.optString("group")
            val groupId = params.optLong("groupId", 0L)
            val group = when {
                groupId > 0 -> SagerDatabase.groupDao.getById(groupId)
                groupName.isNotBlank() -> findGroup(groupName)
                else -> null
            }
            if (group != null) {
                SagerDatabase.proxyDao.getByGroup(group.id).forEach { add(it) }
            }
        }
        return out.values.toList()
    }

    private fun findGroup(name: String): ProxyGroup? =
        SagerDatabase.groupDao.allGroups()
            .firstOrNull { it.name == name || it.displayName() == name }

    private suspend fun groupByNameOrCreate(name: String): ProxyGroup {
        findGroup(name)?.let { return it }
        return GroupManager.createGroup(ProxyGroup(name = name, type = GroupType.BASIC))
    }

    private fun profileJson(p: ProxyEntity): JSONObject = JSONObject()
        .put("profileId", p.id)
        .put("nodeId", AssistantStore.nodeIdOf(p.id) ?: JSONObject.NULL)
        .put("name", runCatching { p.displayName() }.getOrDefault(""))
        .put("groupId", p.groupId)
        .put("protocol", UserNodeSync.protocolOf(p))
        .put("status", p.status)
        .put("ping", p.ping)

    // ---------- nodes.push / import_subscription ----------

    /**
     * 推送节点入库。params.nodes[] 为统一节点模型（chengliu-push importer/
     * model.mjs 对齐）：{id,source,protocol,country,name,group,order,config,
     * configHash,createdAt,expiresAt,health,consecutiveFails,deletedAt,fields}。
     * config 为规范单链（或 JSON 对象，转字符串交 RawUpdater.parseRaw 解析）。
     * 目标分组：节点自带 group 优先，否则「助手推送」（不存在则建）；
     * 处理顺序按 order 升序（无 order 按原序），errors.line 仍指原数组行号。
     * 去重三重：nodeId 已映射 / configHash 与已有节点导出链哈希一致 /
     * bean 与已有节点全等（AbstractBean.equals 忽略名字）。
     * 来源标记走 AssistantStore 映射表（nodeId<->profileId），不污染节点名。
     *
     * 失败与跳过不静默丢（importer ParseResult 口径）：
     *  - errors[]：{line,field,reason,nodeId,name}，逐项报明；
     *  - warnings[]：非节点项/未覆盖项（proxy-providers 未展开、Clash rules
     *    未迁移、sing-box selector/direct 等非节点 outbound、configHash 不一致、
     *    已过期仍导入等）；
     *  - OpenVPN 内核暂不支持（base-audit §3），明确 error unsupported_protocol，
     *    不假装导入成功。errors.raw 只给 scheme 前缀，不回显凭据。
     */
    private suspend fun pushNodes(params: JSONObject, tier: String): JSONObject {
        val nodes = params.optJSONArray("nodes")
            ?: return receipt(
                false, "nodes.push", tier, "缺少 nodes 数组",
                JSONObject().put("reason", "missing_nodes")
            )
        val defaultGroupName = params.optString("group").ifBlank { PUSH_GROUP_NAME }
        val imported = JSONArray()
        val duplicates = JSONArray()
        val errors = JSONArray()
        val warnings = JSONArray()

        fun err(line: Int, field: String, reason: String, node: JSONObject?) {
            errors.put(
                JSONObject()
                    .put("line", line)
                    .put("field", field)
                    .put("reason", reason)
                    .put("nodeId", node?.optString("id") ?: "")
                    .put("name", node?.optString("name") ?: "")
            )
        }
        fun warn(line: Int, reason: String, node: JSONObject?) {
            warnings.put(
                JSONObject()
                    .put("line", line)
                    .put("reason", reason)
                    .put("nodeId", node?.optString("id") ?: "")
                    .put("name", node?.optString("name") ?: "")
            )
        }

        // 已有节点索引：bean 全等 + 导出链 configHash（协议名口径与推送一致）。
        val existing = SagerDatabase.proxyDao.getAll().toMutableList()
        val existingHashes = HashMap<String, ProxyEntity>()
        for (p in existing) {
            val link = UserNodeSync.exportLink(p)
            if (link.isNotBlank()) {
                existingHashes[sha256Hex("${UserNodeSync.protocolOf(p)}|${link.trim()}")] = p
            }
        }

        // 按统一模型 order 升序处理（order 缺失/为 0 时保持原序），line 记原行号。
        val indexed = (0 until nodes.length()).map { i -> i to nodes.optJSONObject(i) }
        val ordered = indexed.sortedWith(
            compareBy<Pair<Int, JSONObject?>> { it.second?.optInt("order", 0) ?: 0 }
                .thenBy { it.first }
        )

        for ((i, node) in ordered) {
            val line = i + 1
            if (node == null) {
                err(line, "nodes", "node_not_object", null)
                continue
            }
            val nodeId = node.optString("id").ifBlank { node.optString("nodeId") }
            val name = node.optString("name")
            val protocol = node.optString("protocol").lowercase()
            val source = node.optString("source")
            val country = node.optString("country")
            if (node.has("deletedAt") && !node.isNull("deletedAt")) {
                warn(line, "skipped_deleted_node: deletedAt 非空，未导入", node)
                continue
            }
            if (protocol == "openvpn") {
                err(
                    line, "protocol",
                    "unsupported_protocol: openvpn 内核暂不支持（sing-box 1.14 endpoint 未接入），未导入",
                    node
                )
                continue
            }
            val configRaw = node.opt("config")
            val config = when (configRaw) {
                is String -> configRaw
                is JSONObject -> configRaw.toString()
                is JSONArray -> configRaw.toString()
                else -> ""
            }
            if (config.isBlank()) {
                val hasFields = node.optJSONObject("fields") != null
                err(
                    line, "config",
                    if (hasFields) "missing_config: 只有 fields 结构化字段、无规范单链 config，本层不拼链"
                    else "missing_config",
                    node
                )
                continue
            }
            // 未覆盖项明报（不静默丢）：整份 Clash 配置里的 proxy-providers/rules，
            // sing-box JSON 里的非节点 outbound。
            if (config.contains("proxy-providers:")) {
                warn(line, "unsupported: proxy-providers 远程引用未展开（后续升级），仅导入 proxies 列表", node)
            }
            if (config.contains("\nrules:") || config.startsWith("rules:")) {
                warn(line, "unsupported: Clash rules 分流规则未迁移（只迁节点）", node)
            }
            if (config.trimStart().startsWith("{")) {
                runCatching {
                    val outbounds = JSONObject(config).optJSONArray("outbounds")
                    if (outbounds != null) {
                        for (j in 0 until outbounds.length()) {
                            val t = outbounds.optJSONObject(j)?.optString("type") ?: ""
                            if (t in listOf("selector", "urltest", "direct", "block", "dns")) {
                                warn(line, "skipped_non_node_outbound:$t", node)
                            }
                        }
                    }
                }
            }
            // 1) nodeId 已映射且节点还在 -> 重复推送，跳过。
            if (nodeId.isNotBlank()) {
                val mapped = AssistantStore.profileIdFor(nodeId)
                    ?.let { ProfileManager.getProfile(it) }
                if (mapped != null) {
                    duplicates.put(
                        profileJson(mapped).put("nodeId", nodeId)
                            .put("reason", "node_id_already_mapped")
                    )
                    continue
                }
            }
            // 2) configHash 与已有节点一致 -> 重复，补映射后跳过。
            //    模型自带 configHash 先校验：与 sha256(protocol|config) 不一致进 warnings。
            val hash = sha256Hex("$protocol|${config.trim()}")
            val declaredHash = node.optString("configHash")
            if (declaredHash.isNotBlank() && declaredHash != hash) {
                warn(line, "config_hash_mismatch: 模型 configHash 与 sha256(protocol|config) 不一致，已按实算值去重", node)
            }
            val hashDup = existingHashes[hash]
                ?: declaredHash.takeIf { it.isNotBlank() }?.let { existingHashes[it] }
            if (hashDup != null) {
                if (nodeId.isNotBlank()) AssistantStore.mapNode(nodeId, hashDup.id)
                duplicates.put(
                    profileJson(hashDup).put("nodeId", nodeId)
                        .put("reason", "config_hash_duplicate")
                )
                continue
            }
            // 3) 解析。parseRaw 返回 null/空 = 解析失败，如实报错（行/字段/原因）。
            val beans: List<AbstractBean>? = try {
                RawUpdater.parseRaw(config)
            } catch (e: Exception) {
                err(
                    line, "config",
                    "parse_exception: ${e.message ?: e.javaClass.simpleName}",
                    node
                )
                continue
            }
            if (beans.isNullOrEmpty()) {
                val scheme = config.substringBefore("://", "").take(16)
                err(
                    line, "config",
                    "parse_failed: RawUpdater.parseRaw 无结果" +
                        if (scheme.isNotBlank()) "（scheme=$scheme，协议可能不受支持）" else "",
                    node
                )
                continue
            }
            val groupName = node.optString("group").ifBlank { defaultGroupName }
            val group = groupByNameOrCreate(groupName)
            // health/expiresAt 落到节点状态：dead 或连续失败>=3 或已过期 -> status=3。
            val expiresAt = node.optString("expiresAt")
            val expired = expiresAt.isNotBlank() &&
                (parseIsoMillis(expiresAt)?.let { it < System.currentTimeMillis() } ?: false)
            if (expired) {
                warn(line, "node_expired: expiresAt=$expiresAt 已过期，仍导入并标记 dead", node)
            }
            val markDead = node.optString("health") == "dead" ||
                node.optInt("consecutiveFails", 0) >= 3 || expired
            var firstProfile: ProxyEntity? = null
            for ((index, bean) in beans.withIndex()) {
                if (index == 0 && name.isNotBlank()) bean.name = name
                // bean 与已有节点全等（忽略名字）-> 重复。
                val dupBean = existing.firstOrNull {
                    runCatching { it.requireBean() == bean }.getOrDefault(false)
                }
                if (dupBean != null) {
                    if (firstProfile == null) firstProfile = dupBean
                    duplicates.put(
                        profileJson(dupBean).put("nodeId", nodeId)
                            .put("reason", "bean_duplicate")
                    )
                    continue
                }
                val profile = ProfileManager.createProfile(group.id, bean)
                if (markDead) {
                    profile.status = 3
                    profile.error = "pushed_as_dead"
                    ProfileManager.updateProfile(profile)
                }
                existing.add(profile)
                if (firstProfile == null) firstProfile = profile
                imported.put(
                    profileJson(profile)
                        .put("nodeId", nodeId)
                        .put("group", groupName)
                        .put("source", source.ifBlank { "pushed" })
                        .put("country", country)
                        .put("configHash", hash)
                )
            }
            if (nodeId.isNotBlank() && firstProfile != null) {
                AssistantStore.mapNode(nodeId, firstProfile.id)
            }
        }

        val ok = errors.length() == 0
        return receipt(
            ok, "nodes.push", tier,
            "推送导入 ${imported.length()} 个，重复 ${duplicates.length()} 个，" +
                "失败 ${errors.length()} 个，警告 ${warnings.length()} 条",
            JSONObject()
                .put("imported", imported)
                .put("duplicates", duplicates)
                .put("errors", errors)
                .put("warnings", warnings)
        )
    }

    /**
     * 导入订阅：params {url|link, name|group} 建订阅分组并触发 GroupUpdater 更新；
     * 已有同链接订阅组则复用并更新，不重复建组。
     * 若 params 带 nodes[] 而无 url（服务端为隐私把 url 换成已抓取节点下发，
     * 见 chengliu-push server.mjs import_subscription 处理），按推送入库。
     */
    private suspend fun importSubscription(params: JSONObject, tier: String): JSONObject {
        val url = params.optString("url").ifBlank { params.optString("link") }
        if (url.isBlank()) {
            if (params.optJSONArray("nodes") != null) {
                val pushed = pushNodes(params, tier)
                return receipt(
                    pushed.optBoolean("ok"), "nodes.import_subscription", tier,
                    "订阅节点（服务端已抓取）入库：" + pushed.optString("summary"),
                    pushed.optJSONObject("details") ?: JSONObject()
                )
            }
            return receipt(
                false, "nodes.import_subscription", tier, "缺少订阅 url",
                JSONObject().put("reason", "missing_url")
            )
        }
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            return receipt(
                false, "nodes.import_subscription", tier, "订阅链接只接受 http/https",
                JSONObject().put("reason", "invalid_url_scheme")
            )
        }
        val existingGroup = SagerDatabase.groupDao.allGroups().firstOrNull {
            it.type == GroupType.SUBSCRIPTION && it.subscription?.link == url
        }
        val group: ProxyGroup
        val reused: Boolean
        if (existingGroup != null) {
            group = existingGroup
            reused = true
        } else {
            val name = params.optString("name")
                .ifBlank { params.optString("group") }
                .ifBlank {
                    runCatching { URL(url).host }.getOrDefault("")
                        .ifBlank { "助手订阅" }
                }
            group = GroupManager.createGroup(
                ProxyGroup(name = name, type = GroupType.SUBSCRIPTION).apply {
                    subscription = SubscriptionBean().apply {
                        link = url
                        deduplication = true
                        autoUpdate = params.optBoolean("autoUpdate", false)
                    }
                }
            )
            reused = false
        }
        // byUser=false：不弹 http 明文/仅连接时更新的确认框（远程指令无人当面点）。
        val updated = GroupUpdater.executeUpdate(group, byUser = false)
        val count = SagerDatabase.proxyDao.countByGroup(group.id)
        return receipt(
            updated, "nodes.import_subscription", tier,
            if (updated) "订阅「${group.displayName()}」更新完成，组内 $count 个节点"
            else "订阅「${group.displayName()}」更新失败（组内现有 $count 个节点）",
            JSONObject()
                .put("groupId", group.id)
                .put("group", group.displayName())
                .put("reusedExistingGroup", reused)
                .put("nodeCount", count)
                .put(
                    "warnings", JSONArray(
                        listOf(
                            "unsupported: 订阅内 proxy-providers 远程引用未展开（后续升级）",
                            "unsupported: 订阅内 Clash rules/sing-box route 规则未迁移（只迁节点）",
                            "unsupported: OpenVPN 节点内核暂不支持，订阅中如有会被解析层丢弃"
                        )
                    )
                )
            // 订阅链接可能带 token，不回显、不进日志。
        )
    }

    // ---------- 开关 / 切换 / 状态 / 诊断 ----------

    private suspend fun switchNode(params: JSONObject, tier: String): JSONObject {
        val profile = resolveProfile(params)
            ?: return receipt(
                false, "node.switch", tier, "找不到要切换的节点",
                JSONObject().put("reason", "node_not_found")
            )
        // 默认：代理没开也直接开（用户聊天明确下令切换即要用）；
        // params.start=false 时只选不启。
        val startIfStopped = params.optBoolean("start", true)
        val switched = NodeProbe.switchTo(profile.id, startIfStopped)
        return receipt(
            switched.optBoolean("ok"), "node.switch", tier,
            "已切换到 ${switched.optString("name")}（${switched.optString("action")}）" +
                if (switched.optBoolean("needsUserVpnConsent"))
                    "；VPN 授权需用户在手机上确认" else "",
            switched
        )
    }

    private fun proxyOn(tier: String): JSONObject {
        val state = DataStore.serviceState
        if (state.started) {
            return receipt(
                true, "proxy.on", tier, "代理已在运行（${state.name}）",
                JSONObject().put("state", state.name).put("alreadyOn", true)
            )
        }
        val needsConsent = DataStore.serviceMode == Key.MODE_VPN &&
            android.net.VpnService.prepare(app) != null
        // VPN 未授权时 VpnService.onStartCommand 会拉起 VpnRequestActivity
        // 让用户当面确认；远程指令无法绕过系统授权，回执如实标注。
        SagerNet.startService()
        return receipt(
            true, "proxy.on", tier,
            if (needsConsent) "已请求开启代理，VPN 授权需用户在手机上确认"
            else "已请求开启代理",
            JSONObject()
                .put("previousState", state.name)
                .put("needsUserVpnConsent", needsConsent)
                .put("serviceMode", DataStore.serviceMode)
        )
    }

    private fun statusJson(): JSONObject {
        val groups = SagerDatabase.groupDao.allGroups()
        val current = ProfileManager.getProfile(DataStore.selectedProxy)
        val groupsJson = JSONArray()
        for (g in groups) {
            groupsJson.put(
                JSONObject()
                    .put("groupId", g.id)
                    .put("name", g.displayName())
                    .put("type", if (g.type == GroupType.SUBSCRIPTION) "subscription" else "basic")
                    .put("nodeCount", SagerDatabase.proxyDao.countByGroup(g.id))
            )
        }
        return JSONObject()
            .put("proxyOn", DataStore.serviceState.started)
            .put("connected", DataStore.serviceState.connected)
            .put("serviceState", DataStore.serviceState.name)
            .put("serviceMode", DataStore.serviceMode)
            .put("currentProfileId", DataStore.selectedProxy)
            .put("currentNodeName", current?.let {
                runCatching { it.displayName() }.getOrDefault("")
            } ?: JSONObject.NULL)
            .put(
                "currentNodeId",
                current?.let { AssistantStore.nodeIdOf(it.id) } ?: JSONObject.NULL
            )
            .put("groupCount", groups.size)
            .put("nodeCount", SagerDatabase.proxyDao.getAll().size)
            .put("groups", groupsJson)
            .put("recycleCount", loadRecycle().length())
            .put("autoRepair", AssistantStore.autoRepair)
            .put("pinned", AssistantStore.pinned)
            .put("paired", AssistantStore.paired)
            .put("syncUserNodes", AssistantStore.syncUserNodes)
            .put("network", NodeProbe.networkFingerprint().toJson())
    }

    private suspend fun diagnostics(tier: String): JSONObject {
        val current = ProfileManager.getProfile(DataStore.selectedProxy)
        // 测一次到连接测试 URL 的 HTTPS 延迟。VPN 开着且本 App 未被分流绕过时
        // 该请求走隧道，近似出口延迟；分流绕过时则是直连延迟，故字段如实命名
        // 并标注口径，不冒充纯出口延迟。出口 IP 本层拿不到（需外部查询服务），标 null。
        var latencyMs: Long? = null
        var httpCode: Int? = null
        var latencyError: String? = null
        withContext(Dispatchers.IO) {
            var conn: HttpURLConnection? = null
            try {
                val start = System.currentTimeMillis()
                conn = (URL(DataStore.connectionTestURL).openConnection()
                        as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 3000
                    readTimeout = 3000
                    instanceFollowRedirects = false
                }
                httpCode = conn.responseCode
                latencyMs = System.currentTimeMillis() - start
            } catch (e: Exception) {
                latencyError = e.message ?: e.javaClass.simpleName
            } finally {
                conn?.disconnect()
            }
        }
        val details = JSONObject()
            .put("appVersion", BuildConfig.VERSION_NAME)
            .put("network", NodeProbe.networkFingerprint().toJson())
            .put("serviceState", DataStore.serviceState.name)
            .put("serviceMode", DataStore.serviceMode)
            .put("globalMode", DataStore.globalMode)
            .put("currentNode", current?.let { profileJson(it) } ?: JSONObject.NULL)
            .put("currentNodePingMs", current?.ping ?: JSONObject.NULL)
            .put("connectionTestUrl", DataStore.connectionTestURL)
            .put("measuredLatencyMs", latencyMs ?: JSONObject.NULL)
            .put("measuredHttpCode", httpCode ?: JSONObject.NULL)
            .put(
                "measuredLatencyNote",
                "App 进程发往连接测试 URL 的延迟；VPN 开且未被分流绕过时走隧道近似出口延迟，否则为直连延迟"
            )
            .put("exitIp", JSONObject.NULL)
            .put(
                "unavailable",
                JSONArray(
                    listOf(
                        "exitIp：本层无外部出口查询，未测",
                        "bandwidthMbps：MVP 不测带宽"
                    )
                )
            )
            .put(
                "dns", JSONObject()
                    .put("remoteDns", DataStore.remoteDns)
                    .put("directDns", DataStore.directDns)
                    .put("enableFakeDns", DataStore.enableFakeDns)
                    .put("enableDnsRouting", DataStore.enableDnsRouting)
            )
            .put(
                "tun", JSONObject()
                    .put("tunImplementation", DataStore.tunImplementation)
                    .put("mtu", DataStore.mtu)
                    .put("strictRoute", DataStore.strictRoute)
                    .put("bypassLan", DataStore.bypassLan)
            )
            .put("ranking", NodeProbe.ranking())
            .put("recentLog", JSONArray(AssistantLog.list(20).map { it.toJson() }))
        if (latencyError != null) details.put("measuredLatencyError", latencyError)
        return receipt(true, "diagnostics.request", tier, "诊断完成", details)
    }

    // ---------- 节点改名/分组/排序/标记/去重 ----------

    private suspend fun renameNode(params: JSONObject, tier: String): JSONObject {
        val profile = resolveProfile(params)
            ?: return receipt(
                false, "nodes.rename", tier, "找不到要改名的节点",
                JSONObject().put("reason", "node_not_found")
            )
        val newName = params.optString("newName").ifBlank {
            // params.name 已被 resolveProfile 用作定位键时，不能再当新名；
            // 只有带 nodeId/profileId 定位时 name 才是新名。
            if (params.has("nodeId") || params.has("profileId")) params.optString("name") else ""
        }
        if (newName.isBlank()) {
            return receipt(
                false, "nodes.rename", tier, "缺少新名字 newName",
                JSONObject().put("reason", "missing_new_name")
            )
        }
        val oldName = runCatching { profile.displayName() }.getOrDefault("")
        profile.requireBean().name = newName
        ProfileManager.updateProfile(profile)
        return receipt(
            true, "nodes.rename", tier, "已改名：$oldName -> $newName",
            profileJson(profile).put("oldName", oldName)
        )
    }

    private suspend fun moveNodeToGroup(params: JSONObject, tier: String): JSONObject {
        val profiles = resolveProfiles(params)
        if (profiles.isEmpty()) {
            return receipt(
                false, "nodes.group", tier, "找不到要移动的节点",
                JSONObject().put("reason", "node_not_found")
            )
        }
        val targetName = params.optString("targetGroup")
            .ifBlank { params.optString("toGroup") }
            .ifBlank {
                // group 字段在 resolveProfiles 里可能已用作筛选；带 nodeId/profileId
                // 定位时 group 表示目标组。
                if (params.has("nodeId") || params.has("profileId") ||
                    params.has("nodeIds") || params.has("profileIds")
                ) params.optString("group") else ""
            }
        val targetId = params.optLong("targetGroupId", 0L)
        val target: ProxyGroup = when {
            targetId > 0 -> SagerDatabase.groupDao.getById(targetId)
                ?: return receipt(
                    false, "nodes.group", tier, "目标分组不存在: $targetId",
                    JSONObject().put("reason", "group_not_found")
                )
            targetName.isNotBlank() -> groupByNameOrCreate(targetName)
            else -> return receipt(
                false, "nodes.group", tier, "缺少目标分组 targetGroup",
                JSONObject().put("reason", "missing_target_group")
            )
        }
        val moved = JSONArray()
        val affectedGroups = mutableSetOf<Long>()
        for (profile in profiles) {
            affectedGroups.add(profile.groupId)
            profile.groupId = target.id
            profile.userOrder = SagerDatabase.proxyDao.nextOrder(target.id) ?: 1L
            ProfileManager.updateProfile(profile)
            moved.put(profileJson(profile))
        }
        affectedGroups.forEach { GroupManager.rearrange(it) }
        GroupManager.rearrange(target.id)
        return receipt(
            true, "nodes.group", tier,
            "已移动 ${profiles.size} 个节点到分组「${target.displayName()}」",
            JSONObject().put("moved", moved)
                .put("targetGroupId", target.id)
                .put("targetGroup", target.displayName())
        )
    }

    /**
     * 排序：params.order 为 nodeId/profileId 混合数组（统一模型 order 字段的
     * 批量下发形式）。按组内重排：列出的按给定顺序在前，未列出的保持原相对
     * 顺序在后，userOrder 重写 1..N。找不到的 id 进 details.missing 如实回报。
     */
    private suspend fun reorderNodes(params: JSONObject, tier: String): JSONObject {
        val orderArr = params.optJSONArray("order")
            ?: params.optJSONArray("nodeIds")
            ?: params.optJSONArray("profileIds")
            ?: return receipt(
                false, "nodes.reorder", tier, "缺少 order 数组",
                JSONObject().put("reason", "missing_order")
            )
        val ordered = mutableListOf<ProxyEntity>()
        val missing = JSONArray()
        for (i in 0 until orderArr.length()) {
            val item = orderArr.opt(i)
            val profile = when (item) {
                is Number -> ProfileManager.getProfile(item.toLong())
                is String -> item.toLongOrNull()?.let { ProfileManager.getProfile(it) }
                    ?: AssistantStore.profileIdFor(item)?.let { ProfileManager.getProfile(it) }
                is JSONObject -> resolveProfile(item)
                else -> null
            }
            if (profile == null) missing.put(item.toString()) else ordered.add(profile)
        }
        if (ordered.isEmpty()) {
            return receipt(
                false, "nodes.reorder", tier, "order 里的节点一个都没找到",
                JSONObject().put("reason", "node_not_found").put("missing", missing)
            )
        }
        val byGroup = ordered.groupBy { it.groupId }
        var changed = 0
        for ((groupId, listed) in byGroup) {
            val all = SagerDatabase.proxyDao.getByGroup(groupId)
            val listedIds = listed.map { it.id }.toSet()
            val rest = all.filter { it.id !in listedIds }
            val sequence = listed + rest
            sequence.forEachIndexed { index, profile ->
                val newOrder = (index + 1).toLong()
                if (profile.userOrder != newOrder) {
                    profile.userOrder = newOrder
                    changed++
                }
            }
            ProfileManager.updateProfile(sequence)
        }
        return receipt(
            missing.length() == 0, "nodes.reorder", tier,
            "已重排 ${ordered.size} 个节点（实际变更 $changed 个），未找到 ${missing.length()} 个",
            JSONObject()
                .put("reordered", JSONArray(ordered.map { profileJson(it) }))
                .put("missing", missing)
        )
    }

    private suspend fun markDead(params: JSONObject, tier: String): JSONObject {
        val profiles = resolveProfiles(params)
        if (profiles.isEmpty()) {
            return receipt(
                false, "nodes.mark_dead", tier, "找不到要标记的节点",
                JSONObject().put("reason", "node_not_found")
            )
        }
        val dead = params.optBoolean("dead", true)
        val marked = JSONArray()
        for (profile in profiles) {
            if (dead) {
                profile.status = 3
                profile.ping = 0
                profile.error = "marked_dead_by_assistant"
            } else {
                profile.status = 0
                profile.error = null
            }
            ProfileManager.updateProfile(profile)
            marked.put(profileJson(profile))
        }
        return receipt(
            true, "nodes.mark_dead", tier,
            if (dead) "已标记 ${profiles.size} 个节点为 dead"
            else "已取消 ${profiles.size} 个节点的 dead 标记",
            JSONObject().put("marked", marked).put("dead", dead)
        )
    }

    /**
     * 去重：按 server+port+协议指纹（任务口径）。同指纹只留第一个
     * （优先保留当前选中节点，其次 userOrder 小的），其余先进回收站再删，
     * 可 nodes.restore 恢复——同服务器不同凭据的节点若被误判，回收站兜底。
     * params.group/groupId 限定范围；不给则全库去重。
     * params.strict=true 时指纹再叠加导出链 configHash（只删配置全同的）。
     */
    private suspend fun dedupe(params: JSONObject, tier: String): JSONObject {
        val scope = resolveProfiles(params).ifEmpty { SagerDatabase.proxyDao.getAll() }
        val strict = params.optBoolean("strict", false)
        fun fingerprint(p: ProxyEntity): String {
            val bean = runCatching { p.requireBean() }.getOrNull()
            val base = "${bean?.serverAddress?.lowercase() ?: ""}|" +
                "${bean?.serverPort ?: 0}|${UserNodeSync.protocolOf(p)}"
            return if (strict) {
                val link = UserNodeSync.exportLink(p)
                "$base|${sha256Hex(link.trim())}"
            } else base
        }
        val selectedId = DataStore.selectedProxy
        val groups = scope.groupBy { fingerprint(it) }
        val removed = JSONArray()
        val kept = JSONArray()
        for ((fp, same) in groups) {
            if (same.size < 2) continue
            val sorted = same.sortedWith(
                compareByDescending<ProxyEntity> { it.id == selectedId }
                    .thenBy { it.userOrder }
            )
            kept.put(profileJson(sorted.first()).put("fingerprint", fp))
            for (dup in sorted.drop(1)) {
                recycleProfile(dup, reason = "dedupe")
                ProfileManager.deleteProfile(dup.groupId, dup.id)
                removed.put(profileJson(dup).put("fingerprint", fp))
            }
        }
        return receipt(
            true, "nodes.dedupe", tier,
            "去重完成：移除 ${removed.length()} 个重复节点（已进回收站），保留 ${kept.length()} 组首个",
            JSONObject()
                .put("removed", removed)
                .put("kept", kept)
                .put("strict", strict)
                .put("scopeCount", scope.size)
        )
    }

    // ---------- 删除 / 回收站 / 恢复 ----------

    /** ISO8601 时间解析（不用 java.time，minSdk 21 兼容）；解析不了返回 null。 */
    private fun parseIsoMillis(text: String): Long? {
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd"
        )
        for (pattern in patterns) {
            try {
                val format = java.text.SimpleDateFormat(pattern, java.util.Locale.US)
                if (pattern.endsWith("'Z'")) {
                    format.timeZone = java.util.TimeZone.getTimeZone("UTC")
                }
                return format.parse(text)?.time
            } catch (e: Exception) {
                // try next pattern
            }
        }
        return text.toLongOrNull()
    }

    private fun recycleFile(): File = File(app.filesDir, RECYCLE_FILE)

    private fun loadRecycle(): JSONArray = synchronized(recycleLock) {
        try {
            val f = recycleFile()
            if (f.exists()) {
                JSONObject(f.readText()).optJSONArray("items") ?: JSONArray()
            } else JSONArray()
        } catch (e: Exception) {
            JSONArray()
        }
    }

    private fun saveRecycle(items: JSONArray) {
        synchronized(recycleLock) {
            try {
                recycleFile().writeText(
                    JSONObject().put("version", 1).put("items", items).toString()
                )
            } catch (e: Exception) {
                AssistantLog.append("recycle", "回收站落盘失败: ${e.message}", "failed")
            }
        }
    }

    /**
     * 节点进回收站：存单链（标准链/通用链）+ 元数据，restore 时 parseRaw 重新导入。
     * 链式节点无单链，link 为空，restore 时如实报错（不假装能恢复）。
     * 回收站文件含节点凭据明文，只存 App 私有 filesDir，不上行、不进日志。
     */
    private fun recycleProfile(profile: ProxyEntity, reason: String): JSONObject {
        val group = SagerDatabase.groupDao.getById(profile.groupId)
        val item = JSONObject()
            .put("recycleId", "rc_${System.currentTimeMillis()}_${profile.id}")
            .put("deletedAt", System.currentTimeMillis())
            .put("reason", reason)
            .put("nodeId", AssistantStore.nodeIdOf(profile.id) ?: JSONObject.NULL)
            .put("profileId", profile.id)
            .put("name", runCatching { profile.displayName() }.getOrDefault(""))
            .put("groupId", profile.groupId)
            .put("groupName", group?.name ?: group?.displayName() ?: "")
            .put("protocol", UserNodeSync.protocolOf(profile))
            .put("type", profile.type)
            .put("userOrder", profile.userOrder)
            .put("status", profile.status)
            .put("ping", profile.ping)
            .put("link", UserNodeSync.exportLink(profile))
        val items = loadRecycle()
        items.put(item)
        saveRecycle(items)
        return item
    }

    private suspend fun deleteProfiles(
        profiles: List<ProxyEntity>,
        type: String,
        tier: String,
        summaryPrefix: String
    ): JSONObject {
        val deleted = JSONArray()
        for (profile in profiles) {
            val item = recycleProfile(profile, reason = type)
            ProfileManager.deleteProfile(profile.groupId, profile.id)
            deleted.put(
                profileJson(profile)
                    .put("recycleId", item.optString("recycleId"))
                    .put("restorable", item.optString("link").isNotBlank())
            )
        }
        return receipt(
            true, type, tier,
            "$summaryPrefix ${profiles.size} 个节点（已进回收站，可恢复）",
            JSONObject().put("deleted", deleted)
                .put("recycleCount", loadRecycle().length())
        )
    }

    private suspend fun deleteNodes(
        params: JSONObject,
        tier: String,
        type: String
    ): JSONObject {
        val profiles = resolveProfiles(params)
        if (profiles.isEmpty()) {
            return receipt(
                false, type, tier, "找不到要删除的节点",
                JSONObject().put("reason", "node_not_found")
            )
        }
        return deleteProfiles(profiles, type, tier, "已删除")
    }

    private suspend fun deleteAll(params: JSONObject, tier: String): JSONObject {
        // params.group/groupId 限定只删该组；不给则删全部节点（分组本身保留）。
        val scoped = resolveProfiles(
            JSONObject(params.toString()).apply {
                remove("nodeId"); remove("profileId")
                remove("nodeIds"); remove("profileIds"); remove("all")
            }
        )
        val profiles = scoped.ifEmpty { SagerDatabase.proxyDao.getAll() }
        if (profiles.isEmpty()) {
            return receipt(
                true, "nodes.delete_all", tier, "没有可删除的节点",
                JSONObject().put("deleted", JSONArray())
            )
        }
        return deleteProfiles(profiles, "nodes.delete_all", tier, "已删除全部")
    }

    /**
     * 清理 dead 节点：判据为 status==3（测速失败/被 mark_dead 标记，
     * 与 ConfigurationFragment.urlTest 的 status 口径一致）。
     * params.group/groupId 限定范围。删除先进回收站。
     */
    private suspend fun cleanDead(params: JSONObject, tier: String): JSONObject {
        val scope = resolveProfiles(params).ifEmpty { SagerDatabase.proxyDao.getAll() }
        val dead = scope.filter { it.status == 3 }
        if (dead.isEmpty()) {
            return receipt(
                true, "nodes.clean_dead", tier, "没有 dead 节点可清理",
                JSONObject().put("deleted", JSONArray())
                    .put("criteria", "status==3")
                    .put("scopeCount", scope.size)
            )
        }
        val result = deleteProfiles(dead, "nodes.clean_dead", tier, "已清理 dead")
        result.optJSONObject("details")?.put("criteria", "status==3")
        return result
    }

    /**
     * 从回收站恢复：params.recycleId / nodeId / profileId 指定一条；
     * params.all=true 或不给选择器 = 恢复回收站全部（delete_all 的撤销路径）。
     * 恢复到原分组（组已删则按原组名重建），重新映射 nodeId。
     * 无单链（链式节点）或解析失败的逐项进 errors，不静默丢、不假装恢复。
     */
    private suspend fun restore(params: JSONObject, tier: String): JSONObject {
        val items = loadRecycle()
        if (items.length() == 0) {
            return receipt(
                false, "nodes.restore", tier, "回收站是空的",
                JSONObject().put("reason", "recycle_empty")
            )
        }
        val recycleId = params.optString("recycleId")
        val nodeId = params.optString("nodeId")
        val profileId = params.optLong("profileId", 0L)
        val hasSelector = recycleId.isNotBlank() || nodeId.isNotBlank() || profileId > 0
        val targets = mutableListOf<JSONObject>()
        val remaining = JSONArray()
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val match = !hasSelector ||
                (recycleId.isNotBlank() && item.optString("recycleId") == recycleId) ||
                (nodeId.isNotBlank() && item.optString("nodeId") == nodeId) ||
                (profileId > 0 && item.optLong("profileId") == profileId)
            if (match) targets.add(item) else remaining.put(item)
        }
        if (targets.isEmpty()) {
            return receipt(
                false, "nodes.restore", tier, "回收站里找不到指定节点",
                JSONObject().put("reason", "recycle_item_not_found")
                    .put("recycleCount", items.length())
            )
        }
        val restored = JSONArray()
        val errors = JSONArray()
        val failedItems = mutableListOf<JSONObject>()
        for (item in targets) {
            val link = item.optString("link")
            val name = item.optString("name")
            if (link.isBlank()) {
                errors.put(
                    JSONObject().put("recycleId", item.optString("recycleId"))
                        .put("name", name)
                        .put("field", "link")
                        .put("reason", "no_link: 链式等无单链节点无法从回收站恢复")
                )
                failedItems.add(item)
                continue
            }
            val beans = try {
                RawUpdater.parseRaw(link)
            } catch (e: Exception) {
                null
            }
            if (beans.isNullOrEmpty()) {
                errors.put(
                    JSONObject().put("recycleId", item.optString("recycleId"))
                        .put("name", name)
                        .put("field", "link")
                        .put("reason", "parse_failed: 回收站单链解析失败")
                )
                failedItems.add(item)
                continue
            }
            val groupName = item.optString("groupName").ifBlank { PUSH_GROUP_NAME }
            val group = SagerDatabase.groupDao.getById(item.optLong("groupId"))
                ?: groupByNameOrCreate(groupName)
            var first: ProxyEntity? = null
            for ((index, bean) in beans.withIndex()) {
                if (index == 0 && name.isNotBlank()) bean.name = name
                val profile = ProfileManager.createProfile(group.id, bean)
                if (first == null) first = profile
            }
            val restoredNodeId = item.optString("nodeId")
            if (restoredNodeId.isNotBlank() && first != null) {
                AssistantStore.mapNode(restoredNodeId, first.id)
            }
            restored.put(
                JSONObject()
                    .put("recycleId", item.optString("recycleId"))
                    .put("nodeId", restoredNodeId)
                    .put("profileId", first?.id ?: JSONObject.NULL)
                    .put("name", name)
                    .put("group", group.displayName())
            )
        }
        // 恢复成功的出回收站；失败的留着，可重试/人工处理。
        failedItems.forEach { remaining.put(it) }
        saveRecycle(remaining)
        return receipt(
            errors.length() == 0, "nodes.restore", tier,
            "已恢复 ${restored.length()} 个节点，失败 ${errors.length()} 个",
            JSONObject()
                .put("restored", restored)
                .put("errors", errors)
                .put("recycleCount", remaining.length())
        )
    }

    // ---------- 配置类：rules / per_app / dns / tun ----------
    // 改前快照旧值写 AssistantLog（kind="<type>.snapshot"），应用后 reload。

    private fun snapshot(type: String, old: JSONObject) {
        AssistantLog.append("$type.snapshot", "改前旧值: $old", "snapshot")
    }

    private fun reloadIfRunning(): Boolean {
        return if (DataStore.serviceState.canStop) {
            SagerNet.reloadService()
            true
        } else false
    }

    private fun ruleJson(rule: RuleEntity): JSONObject = JSONObject()
        .put("id", rule.id)
        .put("name", rule.name)
        .put("enabled", rule.enabled)
        .put("domains", rule.domains)
        .put("ip", rule.ip)
        .put("port", rule.port)
        .put("sourcePort", rule.sourcePort)
        .put("network", rule.network)
        .put("source", rule.source)
        .put("protocol", rule.protocol)
        .put("ruleset", rule.ruleset)
        .put("config", rule.config)
        .put("outbound", rule.outbound)
        .put("packages", JSONArray(rule.packages.toList()))

    /**
     * 分流规则更新。params.rules[] 每项两种形状：
     *  - 对象：RuleEntity 字段（name/domains/ip/port/network/protocol/ruleset/
     *    config/outbound/packages/enabled），domains 用 App 原生前缀格式
     *    （full:/domain:/keyword:/regexp:/geosite:，见 SingBoxOptionsUtil）。
     *  - Clash 风格字符串："DOMAIN-SUFFIX,example.com,DIRECT" 等，映射到原生格式。
     * params.mode=replace（默认，整表替换）| append（追加）。
     * params.globalMode 可选，同时改 DataStore.globalMode。
     * 完整 Clash rules 迁移（proxy-groups 语义等）属未覆盖项：字符串规则里
     * 无法映射的类型/出口逐项进 errors 明报，不假装迁移成功。
     */
    private suspend fun updateRules(params: JSONObject, tier: String): JSONObject {
        val rulesArr = params.optJSONArray("rules")
        val hasGlobalMode = params.has("globalMode")
        if (rulesArr == null && !hasGlobalMode) {
            return receipt(
                false, "rules.update", tier, "缺少 rules 数组",
                JSONObject().put("reason", "missing_rules")
            )
        }
        val oldRules = ProfileManager.getRules()
        snapshot(
            "rules.update",
            JSONObject()
                .put("globalMode", DataStore.globalMode)
                .put("rules", JSONArray(oldRules.map { ruleJson(it) }))
        )
        val errors = JSONArray()
        val created = JSONArray()
        if (rulesArr != null) {
            val mode = params.optString("mode").ifBlank { "replace" }
            if (mode == "replace" && oldRules.isNotEmpty()) {
                ProfileManager.deleteRules(oldRules)
            }
            for (i in 0 until rulesArr.length()) {
                val rule = when (val item = rulesArr.opt(i)) {
                    is JSONObject -> ruleFromJson(item, i, errors)
                    is String -> ruleFromClashString(item, i, errors)
                    else -> {
                        errors.put(
                            JSONObject().put("line", i + 1).put("field", "rules")
                                .put("reason", "rule_not_object_or_string")
                        )
                        null
                    }
                } ?: continue
                val saved = ProfileManager.createRule(rule)
                created.put(ruleJson(saved))
            }
        }
        if (hasGlobalMode) DataStore.globalMode = params.optBoolean("globalMode")
        val reloaded = reloadIfRunning()
        return receipt(
            errors.length() == 0, "rules.update", tier,
            "分流规则已更新：新建 ${created.length()} 条，失败 ${errors.length()} 条" +
                if (reloaded) "，已 reload" else "（代理未运行，下次启动生效）",
            JSONObject()
                .put("created", created)
                .put("errors", errors)
                .put("globalMode", DataStore.globalMode)
                .put("reloaded", reloaded)
                .put("snapshotLogged", true)
        )
    }

    private fun outboundOf(value: Any?, line: Int, errors: JSONArray): Long? {
        return when (value) {
            is Number -> value.toLong()
            is String -> when (value.uppercase()) {
                "PROXY", "GLOBAL" -> 0L
                "DIRECT", "BYPASS" -> -1L
                "REJECT", "BLOCK", "REJECT-DROP" -> -2L
                else -> {
                    // 出口写节点名：按名找 profile id，找不到明报不支持。
                    val profile = SagerDatabase.proxyDao.getAll().firstOrNull {
                        runCatching { it.displayName() }.getOrDefault("") == value
                    }
                    if (profile == null) {
                        errors.put(
                            JSONObject().put("line", line).put("field", "outbound")
                                .put("reason", "unsupported_outbound: $value（无此节点，proxy-groups 语义未覆盖）")
                        )
                    }
                    profile?.id
                }
            }
            null -> 0L
            else -> null
        }
    }

    private fun ruleFromJson(
        obj: JSONObject,
        index: Int,
        errors: JSONArray
    ): RuleEntity? {
        val outbound = outboundOf(obj.opt("outbound"), index + 1, errors) ?: return null
        val packages = mutableSetOf<String>()
        obj.optJSONArray("packages")?.let { arr ->
            for (i in 0 until arr.length()) packages.add(arr.optString(i))
        }
        return RuleEntity(
            name = obj.optString("name").ifBlank { "助手规则 ${index + 1}" },
            config = obj.optString("config"),
            enabled = obj.optBoolean("enabled", true),
            domains = obj.optString("domains"),
            ip = obj.optString("ip"),
            port = obj.optString("port"),
            sourcePort = obj.optString("sourcePort"),
            network = obj.optString("network"),
            source = obj.optString("source"),
            protocol = obj.optString("protocol"),
            ruleset = obj.optString("ruleset"),
            outbound = outbound,
            packages = packages
        )
    }

    /** Clash 规则字符串 -> RuleEntity。无法映射的类型进 errors 明报。 */
    private fun ruleFromClashString(
        raw: String,
        index: Int,
        errors: JSONArray
    ): RuleEntity? {
        val parts = raw.split(",").map { it.trim() }
        if (parts.size < 2) {
            errors.put(
                JSONObject().put("line", index + 1).put("field", "rules")
                    .put("reason", "bad_rule_string: $raw")
            )
            return null
        }
        val type = parts[0].uppercase()
        if (type == "MATCH" || type == "FINAL") {
            // MATCH 是兜底出口，对应 globalMode/默认出口语义，本层不单独建规则。
            errors.put(
                JSONObject().put("line", index + 1).put("field", "rules")
                    .put("reason", "unsupported_rule_type: MATCH（完整 Clash 规则迁移未覆盖，请用 globalMode/默认出口）")
            )
            return null
        }
        if (parts.size < 3) {
            errors.put(
                JSONObject().put("line", index + 1).put("field", "rules")
                    .put("reason", "bad_rule_string: $raw")
            )
            return null
        }
        val value = parts[1]
        val outbound = outboundOf(parts[2], index + 1, errors) ?: return null
        val rule = RuleEntity(
            name = raw.take(48),
            enabled = true,
            outbound = outbound
        )
        when (type) {
            "DOMAIN" -> rule.domains = "full:$value"
            "DOMAIN-SUFFIX" -> rule.domains = "domain:$value"
            "DOMAIN-KEYWORD" -> rule.domains = "keyword:$value"
            "DOMAIN-REGEX" -> rule.domains = "regexp:$value"
            "GEOSITE" -> rule.domains = "geosite:${value.lowercase()}"
            "GEOIP" -> rule.ip = "geoip:${value.lowercase()}"
            "IP-CIDR", "IP-CIDR6" -> rule.ip = value
            "DST-PORT" -> rule.port = value
            "SRC-PORT" -> rule.sourcePort = value
            "NETWORK" -> rule.network = value.lowercase()
            "PROCESS-NAME", "PROCESS-PATH" -> {
                errors.put(
                    JSONObject().put("line", index + 1).put("field", "rules")
                        .put("reason", "unsupported_rule_type: $type（Android 无进程名规则，请用 packages 包名）")
                )
                return null
            }
            else -> {
                errors.put(
                    JSONObject().put("line", index + 1).put("field", "rules")
                        .put("reason", "unsupported_rule_type: $type")
                )
                return null
            }
        }
        return rule
    }

    /**
     * 分应用代理。底层三键（DataStore.proxyApps/bypass/individual，
     * VpnService 读取：proxyApps 开 + bypass=true 时 individual=绕过名单，
     * bypass=false 时 individual=仅代理名单）。
     * params 两种形状：
     *  - {perApp:{"com.example.app":"proxy"|"bypass"|"direct", ...}}
     *  - {proxyApps:Boolean, bypass:Boolean, apps:[pkg...]} 或 {individual:"a\nb"}
     * perApp 混合 proxy+bypass 无法用单名单表达：按 bypass 名单落地，
     * 被忽略的 proxy 项进 warnings 明报，不假装全部生效。
     */
    private fun updatePerApp(params: JSONObject, tier: String): JSONObject {
        snapshot(
            "per_app.update",
            JSONObject()
                .put("proxyApps", DataStore.proxyApps)
                .put("bypass", DataStore.bypass)
                .put("individual", DataStore.individual)
        )
        val warnings = JSONArray()
        val perApp = params.optJSONObject("perApp")
        when {
            perApp != null -> {
                val proxyAppsList = mutableListOf<String>()
                val bypassList = mutableListOf<String>()
                val keys = perApp.keys()
                while (keys.hasNext()) {
                    val pkg = keys.next()
                    when (perApp.optString(pkg).lowercase()) {
                        "proxy" -> proxyAppsList.add(pkg)
                        "bypass", "direct" -> bypassList.add(pkg)
                        else -> warnings.put(
                            JSONObject().put("field", "perApp.$pkg")
                                .put("reason", "unknown_mode: ${perApp.optString(pkg)}")
                        )
                    }
                }
                DataStore.proxyApps = true
                when {
                    bypassList.isNotEmpty() && proxyAppsList.isEmpty() -> {
                        DataStore.bypass = true
                        DataStore.individual = bypassList.joinToString("\n")
                    }
                    proxyAppsList.isNotEmpty() && bypassList.isEmpty() -> {
                        DataStore.bypass = false
                        DataStore.individual = proxyAppsList.joinToString("\n")
                    }
                    bypassList.isNotEmpty() && proxyAppsList.isNotEmpty() -> {
                        DataStore.bypass = true
                        DataStore.individual = bypassList.joinToString("\n")
                        warnings.put(
                            JSONObject().put("field", "perApp")
                                .put(
                                    "reason",
                                    "mixed_proxy_and_bypass_not_representable: 已按 bypass 名单落地，" +
                                        "以下 proxy 项未生效: ${proxyAppsList.joinToString(",")}"
                                )
                        )
                    }
                    else -> {
                        DataStore.proxyApps = false
                        DataStore.individual = ""
                    }
                }
            }
            params.has("proxyApps") || params.has("apps") || params.has("individual") -> {
                if (params.has("proxyApps")) {
                    DataStore.proxyApps = params.optBoolean("proxyApps")
                }
                if (params.has("bypass")) DataStore.bypass = params.optBoolean("bypass")
                val apps = params.optJSONArray("apps")
                when {
                    apps != null -> {
                        val list = mutableListOf<String>()
                        for (i in 0 until apps.length()) list.add(apps.optString(i))
                        DataStore.individual = list.joinToString("\n")
                    }
                    params.has("individual") ->
                        DataStore.individual = params.optString("individual")
                }
            }
            else -> return receipt(
                false, "per_app.update", tier, "缺少 perApp 或 proxyApps/apps 参数",
                JSONObject().put("reason", "missing_per_app_params")
            )
        }
        val reloaded = reloadIfRunning()
        return receipt(
            true, "per_app.update", tier,
            "分应用代理已更新（proxyApps=${DataStore.proxyApps}, bypass=${DataStore.bypass}）" +
                if (reloaded) "，已 reload" else "（代理未运行，下次启动生效）",
            JSONObject()
                .put("proxyApps", DataStore.proxyApps)
                .put("bypass", DataStore.bypass)
                .put(
                    "individual",
                    JSONArray(
                        DataStore.individual.split("\n").filter { it.isNotBlank() }
                    )
                )
                .put("warnings", warnings)
                .put("reloaded", reloaded)
                .put("snapshotLogged", true)
        )
    }

    /**
     * DNS 更新。params.dns 对象或平铺字段：
     * remoteDns/directDns/enableFakeDns(fakeDns)/enableDnsRouting/dnsHosts/ipv6Mode。
     * 未知键进 warnings 明报忽略，不假装生效。
     */
    private fun updateDns(params: JSONObject, tier: String): JSONObject {
        val dns = params.optJSONObject("dns") ?: params
        snapshot(
            "dns.update",
            JSONObject()
                .put("remoteDns", DataStore.remoteDns)
                .put("directDns", DataStore.directDns)
                .put("enableFakeDns", DataStore.enableFakeDns)
                .put("enableDnsRouting", DataStore.enableDnsRouting)
                .put("dnsHosts", DataStore.dnsHosts)
                .put("ipv6Mode", DataStore.ipv6Mode)
        )
        val applied = JSONArray()
        val warnings = JSONArray()
        val known = setOf(
            "remoteDns", "directDns", "enableFakeDns", "fakeDns",
            "enableDnsRouting", "dnsHosts", "ipv6Mode", "authorisedBy", "dns"
        )
        if (dns.has("remoteDns")) {
            DataStore.remoteDns = dns.optString("remoteDns"); applied.put("remoteDns")
        }
        if (dns.has("directDns")) {
            DataStore.directDns = dns.optString("directDns"); applied.put("directDns")
        }
        if (dns.has("enableFakeDns") || dns.has("fakeDns")) {
            DataStore.enableFakeDns = dns.optBoolean(
                if (dns.has("enableFakeDns")) "enableFakeDns" else "fakeDns"
            )
            applied.put("enableFakeDns")
        }
        if (dns.has("enableDnsRouting")) {
            DataStore.enableDnsRouting = dns.optBoolean("enableDnsRouting")
            applied.put("enableDnsRouting")
        }
        if (dns.has("dnsHosts")) {
            DataStore.dnsHosts = dns.optString("dnsHosts"); applied.put("dnsHosts")
        }
        if (dns.has("ipv6Mode")) {
            DataStore.ipv6Mode = dns.optInt("ipv6Mode"); applied.put("ipv6Mode")
        }
        val keys = dns.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (key !in known) {
                warnings.put(
                    JSONObject().put("field", key)
                        .put("reason", "unsupported_dns_key: 已忽略")
                )
            }
        }
        if (applied.length() == 0) {
            return receipt(
                false, "dns.update", tier, "没有可应用的 DNS 字段",
                JSONObject().put("reason", "no_applicable_fields")
                    .put("warnings", warnings)
            )
        }
        val reloaded = reloadIfRunning()
        return receipt(
            true, "dns.update", tier,
            "DNS 已更新（${applied.join(",")}）" +
                if (reloaded) "，已 reload" else "（代理未运行，下次启动生效）",
            JSONObject()
                .put("applied", applied)
                .put("warnings", warnings)
                .put("remoteDns", DataStore.remoteDns)
                .put("directDns", DataStore.directDns)
                .put("enableFakeDns", DataStore.enableFakeDns)
                .put("enableDnsRouting", DataStore.enableDnsRouting)
                .put("reloaded", reloaded)
                .put("snapshotLogged", true)
        )
    }

    /**
     * TUN/模式更新。params.tun 对象或平铺字段：
     * mtu/tunImplementation(0=gvisor,1=system,2=mixed 或字符串)/strictRoute/
     * bypassLan/bypassLanInCore/enableHevTun/appendHttpProxy/serviceMode(vpn|proxy)。
     * serviceMode 变更不能只 reload：代理在跑时停后重开（VPN 授权同 proxy.on 口径）。
     * 未知键进 warnings 明报忽略。
     */
    private fun updateTun(params: JSONObject, tier: String): JSONObject {
        val tun = params.optJSONObject("tun") ?: params
        snapshot(
            "tun.update",
            JSONObject()
                .put("serviceMode", DataStore.serviceMode)
                .put("tunImplementation", DataStore.tunImplementation)
                .put("mtu", DataStore.mtu)
                .put("strictRoute", DataStore.strictRoute)
                .put("bypassLan", DataStore.bypassLan)
                .put("bypassLanInCore", DataStore.bypassLanInCore)
                .put("enableHevTun", DataStore.enableHevTun)
                .put("appendHttpProxy", DataStore.appendHttpProxy)
        )
        val applied = JSONArray()
        val warnings = JSONArray()
        val known = setOf(
            "mtu", "tunImplementation", "stack", "strictRoute", "bypassLan",
            "bypassLanInCore", "enableHevTun", "appendHttpProxy", "serviceMode",
            "enabled", "authorisedBy", "tun"
        )
        if (tun.has("mtu")) {
            val mtu = tun.optInt("mtu")
            if (mtu in 576..65535) {
                DataStore.mtu = mtu; applied.put("mtu")
            } else {
                warnings.put(
                    JSONObject().put("field", "mtu")
                        .put("reason", "invalid_mtu: $mtu（须 576..65535），已忽略")
                )
            }
        }
        if (tun.has("tunImplementation") || tun.has("stack")) {
            val raw = tun.opt("tunImplementation") ?: tun.opt("stack")
            val impl = when (raw) {
                is Number -> raw.toInt()
                is String -> when (raw.lowercase()) {
                    "gvisor" -> TunImplementation.GVISOR
                    "system" -> TunImplementation.SYSTEM
                    "mixed" -> TunImplementation.MIXED
                    else -> -1
                }
                else -> -1
            }
            if (impl in 0..2) {
                DataStore.tunImplementation = impl; applied.put("tunImplementation")
            } else {
                warnings.put(
                    JSONObject().put("field", "tunImplementation")
                        .put("reason", "unsupported_tun_implementation: $raw，已忽略")
                )
            }
        }
        if (tun.has("strictRoute")) {
            DataStore.strictRoute = tun.optBoolean("strictRoute"); applied.put("strictRoute")
        }
        if (tun.has("bypassLan")) {
            DataStore.bypassLan = tun.optBoolean("bypassLan"); applied.put("bypassLan")
        }
        if (tun.has("bypassLanInCore")) {
            DataStore.bypassLanInCore = tun.optBoolean("bypassLanInCore")
            applied.put("bypassLanInCore")
        }
        if (tun.has("enableHevTun")) {
            DataStore.enableHevTun = tun.optBoolean("enableHevTun"); applied.put("enableHevTun")
        }
        if (tun.has("appendHttpProxy")) {
            DataStore.appendHttpProxy = tun.optBoolean("appendHttpProxy")
            applied.put("appendHttpProxy")
        }
        if (tun.has("enabled") && !tun.optBoolean("enabled", true)) {
            // tun.enabled=false 在本 App 等价切到 proxy 模式（无 TUN）。
            if (!tun.has("serviceMode")) {
                warnings.put(
                    JSONObject().put("field", "enabled")
                        .put("reason", "tun_enabled_false_mapped_to_serviceMode_proxy")
                )
            }
        }
        var modeChanged = false
        val newMode = when {
            tun.has("serviceMode") -> tun.optString("serviceMode").lowercase()
            tun.has("enabled") && !tun.optBoolean("enabled", true) -> Key.MODE_PROXY
            tun.has("enabled") && tun.optBoolean("enabled", true) -> Key.MODE_VPN
            else -> null
        }
        if (newMode != null) {
            if (newMode == Key.MODE_VPN || newMode == Key.MODE_PROXY) {
                if (newMode != DataStore.serviceMode) {
                    DataStore.serviceMode = newMode
                    modeChanged = true
                }
                applied.put("serviceMode")
            } else {
                warnings.put(
                    JSONObject().put("field", "serviceMode")
                        .put("reason", "unsupported_service_mode: $newMode，已忽略")
                )
            }
        }
        val keys = tun.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (key !in known) {
                warnings.put(
                    JSONObject().put("field", key)
                        .put("reason", "unsupported_tun_key: 已忽略")
                )
            }
        }
        if (applied.length() == 0) {
            return receipt(
                false, "tun.update", tier, "没有可应用的 TUN 字段",
                JSONObject().put("reason", "no_applicable_fields")
                    .put("warnings", warnings)
            )
        }
        var action = "none"
        if (DataStore.serviceState.canStop) {
            if (modeChanged) {
                SagerNet.stopService()
                SagerNet.startService()
                action = "restart"
            } else {
                SagerNet.reloadService()
                action = "reload"
            }
        }
        return receipt(
            true, "tun.update", tier,
            "TUN/模式已更新（${applied.join(",")}），动作 $action",
            JSONObject()
                .put("applied", applied)
                .put("warnings", warnings)
                .put("serviceMode", DataStore.serviceMode)
                .put("tunImplementation", DataStore.tunImplementation)
                .put("mtu", DataStore.mtu)
                .put("action", action)
                .put("snapshotLogged", true)
        )
    }

    // ---------- 测速指令（调 NodeProbe） ----------

    private suspend fun speedtestAll(params: JSONObject, tier: String): JSONObject {
        val profileIds = mutableListOf<Long>()
        params.optJSONArray("profileIds")?.let { arr ->
            for (i in 0 until arr.length()) profileIds.add(arr.optLong(i))
        }
        params.optJSONArray("nodeIds")?.let { arr ->
            for (i in 0 until arr.length()) {
                AssistantStore.profileIdFor(arr.optString(i))?.let { profileIds.add(it) }
            }
        }
        val groupId = params.optLong("groupId", 0L).takeIf { it > 0 }
            ?: params.optString("group").takeIf { it.isNotBlank() }
                ?.let { findGroup(it)?.id }
        val limit = params.optInt("limit", 0)
        val report = params.optBoolean("report", true)
        val result = NodeProbe.probeAll(
            profileIds = profileIds.ifEmpty { null },
            groupId = groupId,
            limit = limit,
            report = report
        )
        val results = result.optJSONArray("results") ?: JSONArray()
        var alive = 0
        for (i in 0 until results.length()) {
            if (results.optJSONObject(i)?.optBoolean("success") == true) alive++
        }
        return receipt(
            result.optBoolean("ok"), "speedtest.all", tier,
            "测速完成：${results.length()} 个节点，通 $alive 个" +
                "（网络 ${result.optString("networkKey")}，带宽未测）",
            result
        )
    }

    private suspend fun selectBest(params: JSONObject, tier: String): JSONObject {
        val force = params.optBoolean("force", false)
        // pinned 时不白测一轮：直接回 pinned 拒绝（NodeProbe.selectBest 同口径复检）。
        if (AssistantStore.pinned && !force) {
            val result = NodeProbe.selectBest(force = false)
            return receipt(
                false, "speedtest.select_best", tier,
                result.optString("summary").ifBlank { "已钉住当前节点，不切换" },
                result
            )
        }
        // 默认先实测再切榜首（与原型 client.mjs speedtest.select_best 同口径）；
        // params.useCached=true 时用已有分榜直接切。
        var probe: JSONObject? = null
        if (!params.optBoolean("useCached", false)) {
            probe = NodeProbe.probeAll(report = params.optBoolean("report", true))
        }
        val result = NodeProbe.selectBest(force = force)
        if (probe != null) result.put("probe", probe)
        return receipt(
            result.optBoolean("ok"), "speedtest.select_best", tier,
            result.optString("summary").ifBlank { "select_best 完成" },
            result
        )
    }
}
