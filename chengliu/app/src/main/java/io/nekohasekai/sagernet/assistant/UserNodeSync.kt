package io.nekohasekai.sagernet.assistant

import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.database.SagerDatabase
import io.nekohasekai.sagernet.fmt.toUniversalLink
import org.json.JSONArray
import org.json.JSONObject

/**
 * 自导入节点同步（DESIGN.md「凭据加密」/ base-audit §6 自导入同步）。
 *
 * 仅当 AssistantStore.syncUserNodes 开时才同步（用户在 App 内显式授权）；
 * 关时直接跳过、不发任何请求。
 *
 * 同步范围：非「助手推送」组里的节点（用户自导入 + 订阅组）。
 * 每节点只上行元数据（id/name/group/protocol/order/configHash）+
 * 单链经 AssistantStore.encryptToBase64 加密后的密文 configEnc；
 * 配置明文、服务器地址、凭据一律不上行、不进日志。
 * 服务端只能据元数据下指令操作（改名/分组/排序/标记/删除/切换），读不到配置。
 *
 * nodeId：优先用已有映射（AssistantStore.nodeIdOf）；没有则生成
 * "user-<profileId>" 并写回映射表，这样助手后续按 nodeId 下的指令能落到本机节点。
 * 注意 profileId 在节点被删重建后会变，届时 nodeId 随之变化（MVP 已知限制）。
 */
object UserNodeSync {

    /** 助手推送组名，与 CommandDispatcher.PUSH_GROUP_NAME 一致，该组节点不同步回服务端。 */
    const val PUSH_GROUP_NAME = "助手推送"

    /**
     * 执行一次同步。
     * @return {ok, synced, skipped, httpCode?, reason?}
     *         syncUserNodes 关时 {ok:false, skipped:true, reason:"sync_disabled"}。
     */
    suspend fun sync(): JSONObject {
        if (!AssistantStore.syncUserNodes) {
            return JSONObject()
                .put("ok", false)
                .put("skipped", true)
                .put("reason", "sync_disabled")
                .put("summary", "自导入同步开关未开（syncUserNodes=false），未同步")
        }
        if (AssistantStore.serverUrl.isBlank() || AssistantStore.deviceToken().isNullOrBlank()) {
            return JSONObject()
                .put("ok", false)
                .put("skipped", true)
                .put("reason", "not_paired")
                .put("summary", "未配对（serverUrl/token 为空），未同步")
        }

        val groups = SagerDatabase.groupDao.allGroups()
        val groupNameById = groups.associate { it.id to it.displayName() }
        val pushGroupIds = groups.filter { it.name == PUSH_GROUP_NAME }.map { it.id }.toSet()

        val nodes = JSONArray()
        var skippedNoLink = 0
        for (profile in SagerDatabase.proxyDao.getAll()) {
            if (profile.groupId in pushGroupIds) continue
            val link = exportLink(profile)
            if (link.isBlank()) {
                // 链式节点等无单链形态的节点无法加密同步，如实计数跳过。
                skippedNoLink++
                continue
            }
            val nodeId = AssistantStore.nodeIdOf(profile.id)
                ?: "user-${profile.id}".also { AssistantStore.mapNode(it, profile.id) }
            val protocol = protocolOf(profile)
            nodes.put(
                JSONObject()
                    .put("id", nodeId)
                    .put("name", runCatching { profile.displayName() }.getOrDefault(""))
                    .put("group", groupNameById[profile.groupId] ?: "")
                    .put("protocol", protocol)
                    .put("source", "user_imported")
                    .put("country", "")
                    .put(
                        "health", when (profile.status) {
                            1 -> "alive"
                            3 -> "dead"
                            else -> "unknown"
                        }
                    )
                    .put("order", profile.userOrder)
                    // configHash 口径与 DESIGN.md 一致：sha256(protocol|config)。
                    .put("configHash", sha256Hex("$protocol|${link.trim()}"))
                    // 只有密文上行；明文 link 不出本机、不进日志。
                    .put("configEnc", AssistantStore.encryptToBase64(link))
            )
        }

        val body = JSONObject()
            .put("userAuthorized", true)
            .put("nodes", nodes)
        val (code, error) = assistantPost("/app/nodes/sync", body)
        val ok = code in 200..299
        val summary = if (ok) {
            "已同步 ${nodes.length()} 个自导入节点（密文），跳过 $skippedNoLink 个无单链节点"
        } else {
            "自导入同步失败：${error ?: "http_$code"}"
        }
        AssistantLog.append("nodes.sync", summary, if (ok) "ok" else "failed")
        return JSONObject()
            .put("ok", ok)
            .put("synced", if (ok) nodes.length() else 0)
            .put("skippedNoLink", skippedNoLink)
            .put("httpCode", code)
            .put("summary", summary)
            .also { if (error != null) it.put("error", error) }
    }

    /**
     * 导出节点单链：优先标准链（ProxyEntity.toStdLink），无标准链的协议
     * （WireGuard/SSH/ShadowTLS/Config 等，haveStandardLink=false）退通用链
     * sn://（AbstractBean.toUniversalLink，RawUpdater.parseRaw 可解析回来）。
     * 链式节点 haveLink=false，返回空串。
     */
    internal fun exportLink(profile: ProxyEntity): String {
        if (!profile.haveLink()) return ""
        return try {
            if (profile.haveStandardLink()) {
                profile.toStdLink().ifBlank { profile.requireBean().toUniversalLink() }
            } else {
                profile.requireBean().toUniversalLink()
            }
        } catch (e: Exception) {
            try {
                profile.requireBean().toUniversalLink()
            } catch (e2: Exception) {
                ""
            }
        }
    }

    /** ProxyEntity.type -> 统一协议名（与 DESIGN.md 节点模型 protocol 枚举对齐）。 */
    internal fun protocolOf(profile: ProxyEntity): String = when (profile.type) {
        ProxyEntity.TYPE_SS -> "ss"
        ProxyEntity.TYPE_SSR -> "ssr"
        ProxyEntity.TYPE_VMESS -> if (profile.vmessBean?.isVLESS == true) "vless" else "vmess"
        ProxyEntity.TYPE_TROJAN -> "trojan"
        ProxyEntity.TYPE_TROJAN_GO -> "trojan-go"
        ProxyEntity.TYPE_HYSTERIA ->
            if ((profile.hysteriaBean?.protocolVersion ?: 2) >= 2) "hysteria2" else "hysteria"
        ProxyEntity.TYPE_TUIC -> "tuic"
        ProxyEntity.TYPE_WG -> "wireguard"
        ProxyEntity.TYPE_SOCKS -> "socks"
        ProxyEntity.TYPE_HTTP -> "http"
        ProxyEntity.TYPE_SSH -> "ssh"
        ProxyEntity.TYPE_NAIVE -> "naive"
        ProxyEntity.TYPE_MIERU -> "mieru"
        ProxyEntity.TYPE_ANYTLS -> "anytls"
        ProxyEntity.TYPE_JUICITY -> "juicity"
        ProxyEntity.TYPE_SNELL -> "snell"
        ProxyEntity.TYPE_SHADOWTLS -> "shadowtls"
        ProxyEntity.TYPE_XHTTP -> "xhttp"
        ProxyEntity.TYPE_OPPA -> "oppa"
        ProxyEntity.TYPE_CONFIG -> "config"
        ProxyEntity.TYPE_NEKO -> "neko"
        ProxyEntity.TYPE_CHAIN -> "chain"
        else -> "unknown"
    }
}
