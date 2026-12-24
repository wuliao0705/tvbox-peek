package dev.yingzhou.app.plugin

// 作者：无聊
// P0-2 插件中心统一安装链路状态机（插件化大升级总案第 4、9 节）：
// 格式识别 → 哈希校验（链接 #sha256=）→ 签名信任档 → 权限确认页
// （来源/权限/信任档/新区块顺序固定）→ 落盘计划 → 注册 zone/slots。
// 四来源（文件/粘贴 JSON/https 链接/内置示例）与更新共用同一链路，
// 不为每种模式搞一套导入方式。纯 Kotlin、无 Android 依赖、不接线：
// 本文件只产出状态推进与计划数据，真正的下载/落盘/注册由调用方
// 按计划执行（接线缺口见施工报告）。
//
// 复用现有口径不重定义：清单与包解析归 PluginPackage，链接与
// #sha256= 解析归 PluginImportRules，验签与信任档归 PluginSignature /
// PluginGuardRules，升级判定归 YzPluginManifestRules.isUpgrade。
// 总案第 11 节硬口径：签名/哈希校验失败拒装（不进确认页）。

/** 安装来源（四来源 + 更新，标签与 PluginImportRules 同源）。 */
enum class InstallSource(val label: String) {
    FILE(PluginImportRules.SOURCE_FILE),
    PASTE(PluginImportRules.SOURCE_PASTE),
    LINK("链接导入"),
    EXAMPLE(PluginImportRules.SOURCE_EXAMPLE),
    UPDATE(PluginImportRules.SOURCE_UPDATE),
}

/** 包格式识别结果：.yzp（ZIP）/ 单 JSON / 不认识（明确报错，不静默失败）。 */
enum class PackageFormat { YZP_ZIP, SINGLE_JSON, UNKNOWN }

/** 安装链路阶段；REJECTED/CANCELLED/DONE 为终态。 */
enum class InstallStage {
    RECEIVED, FORMAT_IDENTIFIED, HASH_VERIFIED, TRUST_EVALUATED,
    AWAITING_CONFIRM, CONFIRMED, PERSIST_PLANNED, REGISTERED,
    DONE, REJECTED, CANCELLED,
}

object InstallPipeline {

    // ---- 1. 格式识别 ----

    /**
     * 按字节头识别格式（与 PluginPackage.read 的 ZIP 判定同口径，
     * 并补单 JSON 判定）：PK 头=.yzp；首个非空白字节为 { =单 JSON；
     * 其余 UNKNOWN，调用方须明确报错说明缺什么，不许装上没反应。
     */
    fun identifyFormat(bytes: ByteArray): PackageFormat {
        if (bytes.size > 3 && bytes[0] == 80.toByte() && bytes[1] == 75.toByte())
            return PackageFormat.YZP_ZIP
        val first = bytes.firstOrNull { it > 32 } ?: return PackageFormat.UNKNOWN
        return if (first == '{'.code.toByte()) PackageFormat.SINGLE_JSON
        else PackageFormat.UNKNOWN
    }

    fun formatError(bytes: ByteArray): String? = when {
        bytes.isEmpty() -> "插件包为空"
        bytes.size > PluginPackage.MAX_PACKAGE -> "插件包超过 4 MiB"
        identifyFormat(bytes) == PackageFormat.UNKNOWN ->
            "无法识别的插件格式：只支持 .yzp 包或单 JSON（manifest+script）"
        else -> null
    }

    // ---- 2. 哈希校验 ----

    /** 哈希校验结论；[expected] 为 null 表示来源未带校验值（确认页明示）。 */
    data class HashVerdict(
        val ok: Boolean,
        val actualSha256: String,
        val expectedSha256: String?,
        val message: String,
    )

    /**
     * 校验整包哈希：链接带 #sha256= 必须对上，对不上拒装不进确认页；
     * 未带校验值放行但标记，确认页来源区明示「未带校验值」。
     */
    fun verifyPackageHash(bytes: ByteArray, expectedSha256: String?): HashVerdict {
        val actual = PluginPackage.sha256(bytes)
        if (expectedSha256 == null) return HashVerdict(
            ok = true, actualSha256 = actual, expectedSha256 = null,
            message = "来源未带 sha256 校验值，完整性靠签名与确认页核对",
        )
        val ok = actual.equals(expectedSha256, ignoreCase = true)
        return HashVerdict(
            ok = ok, actualSha256 = actual, expectedSha256 = expectedSha256.lowercase(),
            message = if (ok) "包 sha256 与链接校验值一致"
            else "包 sha256 与链接校验值对不上，已拒绝（可能被替换或链接过期）",
        )
    }

    /** 清单 integrity 声明的入口脚本哈希核对；未声明返回 true（不冒充已校验）。 */
    fun verifyScriptIntegrity(pkg: PluginPackage): HashVerdict {
        val expected = pkg.manifest.integrity[pkg.manifest.entry]
            ?: return HashVerdict(true, pkg.scriptSha256, null,
                "清单未声明脚本完整性哈希")
        val ok = pkg.scriptSha256.equals(expected, ignoreCase = true)
        return HashVerdict(
            ok = ok, actualSha256 = pkg.scriptSha256,
            expectedSha256 = expected.lowercase(),
            message = if (ok) "脚本完整性哈希一致" else "插件脚本完整性校验失败，已拒绝",
        )
    }

    // ---- 3. 签名信任档 ----

    /**
     * 信任档结论：复用 PluginSignature.verify。签名无效按总案第 11 节
     * 拒装（[canProceed]=false，不进确认页）；未签名/自签名可进确认页
     * 但明示信任档且禁止自动更新；官方验签才允许自动更新。
     */
    data class TrustVerdict(
        val result: PluginSignature.Result,
        val canProceed: Boolean,
        val message: String,
    )

    fun evaluateTrust(pkg: PluginPackage): TrustVerdict {
        val result = PluginSignature.verify(pkg.manifest, pkg.scriptSha256)
        val invalid = result.status == PluginSignature.Status.INVALID
        return TrustVerdict(
            result = result,
            canProceed = !invalid,
            message = if (invalid) "签名无效，内容可能被改过，已拒绝安装"
            else result.detail,
        )
    }

    // ---- 4. 权限确认页信息模型（顺序固定）----

    /** 确认页分区，顺序固定：来源 → 权限 → 信任档 → 新区块。 */
    enum class ConfirmSection(val title: String) {
        SOURCE("来源"), PERMISSIONS("权限"), TRUST("信任档"), NEW_SURFACES("带来的新区块"),
    }

    data class ConfirmRow(val label: String, val detail: String, val dangerous: Boolean = false)

    data class ConfirmSheet(
        val pluginId: String,
        val pluginName: String,
        val version: String,
        val author: String,
        /** 分区顺序恒为 ConfirmSection 声明序，UI 照此渲染不重排。 */
        val sections: List<Pair<ConfirmSection, List<ConfirmRow>>>,
        /** 是否更新已装版本（确认页标题与落盘计划同源）。 */
        val isUpdate: Boolean,
    ) {
        fun sectionOrder(): List<ConfirmSection> = sections.map { it.first }
    }

    /**
     * 构建确认页模型。权限行：危险权限在前、其余按字母序，标签走
     * YzPluginManifestRules.permissionLabel 单源；旧包未声明权限按
     * 遗留兼容明示。新区块区：zone/bottom_bar 区块、搜索来源、设置
     * 入口、接口站点逐项列出，无新面明示「不带来新区块」不留空。
     */
    fun confirmSheet(
        pkg: PluginPackage,
        source: InstallSource,
        sourceDetail: String,
        hash: HashVerdict,
        trust: TrustVerdict,
        existing: InstalledPlugin?,
    ): ConfirmSheet {
        val m = pkg.manifest
        val sourceRows = listOf(
            ConfirmRow("安装来源", sourceDetail.ifBlank { source.label }),
            ConfirmRow("包哈希", hash.message),
        )
        val perms = YzPluginManifestRules.effectivePermissions(m)
        val orderedPerms = perms.sortedWith(
            compareByDescending<String> {
                it in YzPluginManifestRules.DANGEROUS_PERMISSIONS
            }.thenBy { it })
        val permissionRows = buildList {
            if (orderedPerms.isEmpty()) add(ConfirmRow("权限", "无"))
            orderedPerms.forEach { perm ->
                add(ConfirmRow(
                    label = YzPluginManifestRules.permissionLabel(perm),
                    detail = perm,
                    dangerous = perm in YzPluginManifestRules.DANGEROUS_PERMISSIONS,
                ))
            }
            if (m.permissions.isEmpty())
                add(ConfirmRow("遗留兼容", "旧包未声明权限，按 network+storage 兼容"))
            if (m.networkDomains.isNotEmpty())
                add(ConfirmRow("可访问域名", m.networkDomains.joinToString("、")))
        }
        val trustRows = listOf(
            ConfirmRow(trust.result.label, trust.message),
            ConfirmRow("自动更新",
                if (trust.result.autoUpdateAllowed) "允许（官方验签）" else "禁止，更新须手动确认"),
        )
        val surfaceRows = buildList {
            m.zone?.let { add(ConfirmRow("底栏新区块", "${it.title}（${it.id}）")) }
            m.slots.forEach { slot ->
                add(ConfirmRow(
                    YzPluginManifestRules.slotLabel(slot.slot), slot.title))
            }
            if (m.type == YzPluginType.INTERFACE) {
                val c = m.content
                add(ConfirmRow("接口/站点",
                    if (c?.kind == "site") "站点包 ${c.siteKeys.size} 个站点"
                    else "整接口站点进站点列表与搜索"))
            }
            if (isEmpty()) add(ConfirmRow("新区块", "不带来新区块"))
            if (existing != null)
                add(ConfirmRow("更新", "${existing.manifest.version} → ${m.version}，数据保留"))
        }
        return ConfirmSheet(
            pluginId = m.id, pluginName = m.name, version = m.version,
            author = m.author,
            sections = listOf(
                ConfirmSection.SOURCE to sourceRows,
                ConfirmSection.PERMISSIONS to permissionRows,
                ConfirmSection.TRUST to trustRows,
                ConfirmSection.NEW_SURFACES to surfaceRows,
            ),
            isUpdate = existing != null,
        )
    }

    // ---- 5. 落盘计划 ----

    enum class PersistAction { INSTALL, UPDATE, REINSTALL_SAME, REJECT_DOWNGRADE }

    /**
     * 落盘计划（调用方照此执行，本层不碰文件）：
     * 更新不丢数据——私有 KV/设置/密钥/启用状态全保留，覆盖前备份
     * 旧版可回退；同版本同哈希重装为幂等覆盖；降级默认拒绝，
     * 须用户显式 force 才放行（仍保留数据）。
     */
    data class PersistPlan(
        val action: PersistAction,
        val pluginId: String,
        val preserveData: Boolean,
        val preserveEnabledState: Boolean,
        val backupOldVersion: Boolean,
        val message: String,
    ) {
        val canProceed: Boolean get() = action != PersistAction.REJECT_DOWNGRADE
    }

    fun persistPlan(
        pkg: PluginPackage,
        existing: InstalledPlugin?,
        force: Boolean = false,
    ): PersistPlan {
        val m = pkg.manifest
        if (existing == null) return PersistPlan(
            PersistAction.INSTALL, m.id,
            preserveData = false, preserveEnabledState = false,
            backupOldVersion = false, message = "全新安装 ${m.name} ${m.version}",
        )
        val sameVersion = existing.manifest.version == m.version &&
            existing.manifest.versionCode == m.versionCode
        if (sameVersion && existing.scriptSha256 == pkg.scriptSha256) return PersistPlan(
            PersistAction.REINSTALL_SAME, m.id,
            preserveData = true, preserveEnabledState = true,
            backupOldVersion = false, message = "同版本同内容重装，数据与启用状态保留",
        )
        if (YzPluginManifestRules.isUpgrade(existing.manifest, m)) return PersistPlan(
            PersistAction.UPDATE, m.id,
            preserveData = true, preserveEnabledState = true,
            backupOldVersion = true,
            message = "更新 ${existing.manifest.version} → ${m.version}，数据保留、旧版备份可回退",
        )
        if (force) return PersistPlan(
            PersistAction.UPDATE, m.id,
            preserveData = true, preserveEnabledState = true,
            backupOldVersion = true,
            message = "用户确认强制覆盖 ${existing.manifest.version} → ${m.version}，数据保留",
        )
        return PersistPlan(
            PersistAction.REJECT_DOWNGRADE, m.id,
            preserveData = true, preserveEnabledState = true,
            backupOldVersion = false,
            message = "已安装 ${existing.manifest.version}，新包 ${m.version} 不是升级，已拒绝",
        )
    }

    // ---- 6. 注册计划（zone/slots）----

    /**
     * 注册计划：落盘后要挂到宿主的全部面。zone 与 bottom_bar 插槽
     * 二选一不重复（与 PluginSlots/ZoneModules 同口径）；接口包额外
     * 触发站点同步。停用时按同一清单摘除（见 disablePlan）。
     */
    data class RegistrationPlan(
        val pluginId: String,
        val zoneId: String?,
        val slotEntries: List<PluginSlotEntry>,
        val syncInterfaceSites: Boolean,
    )

    fun registrationPlan(pkg: PluginPackage): RegistrationPlan {
        val m = pkg.manifest
        val hypothetical = InstalledPlugin(m, enabled = true, installedAt = 0L,
            scriptSha256 = pkg.scriptSha256)
        val entries = PluginSlots.resolve(listOf(hypothetical)).values.flatten()
        return RegistrationPlan(
            pluginId = m.id,
            zoneId = m.zone?.id,
            slotEntries = entries,
            syncInterfaceSites = m.type == YzPluginType.INTERFACE,
        )
    }

    // ---- 状态机推进 ----

    /** 一次安装的链路状态；[history] 记录走过的阶段供日志/单测核对。 */
    data class Session(
        val source: InstallSource,
        val stage: InstallStage = InstallStage.RECEIVED,
        val history: List<InstallStage> = listOf(InstallStage.RECEIVED),
        val rejectReason: String = "",
    ) {
        val isTerminal: Boolean
            get() = stage in setOf(InstallStage.DONE, InstallStage.REJECTED,
                InstallStage.CANCELLED)
    }

    /** 合法推进表：只能沿链路向前，终态不可再推进。 */
    private val NEXT: Map<InstallStage, Set<InstallStage>> = mapOf(
        InstallStage.RECEIVED to setOf(InstallStage.FORMAT_IDENTIFIED,
            InstallStage.REJECTED, InstallStage.CANCELLED),
        InstallStage.FORMAT_IDENTIFIED to setOf(InstallStage.HASH_VERIFIED,
            InstallStage.REJECTED, InstallStage.CANCELLED),
        InstallStage.HASH_VERIFIED to setOf(InstallStage.TRUST_EVALUATED,
            InstallStage.REJECTED, InstallStage.CANCELLED),
        InstallStage.TRUST_EVALUATED to setOf(InstallStage.AWAITING_CONFIRM,
            InstallStage.REJECTED, InstallStage.CANCELLED),
        InstallStage.AWAITING_CONFIRM to setOf(InstallStage.CONFIRMED,
            InstallStage.REJECTED, InstallStage.CANCELLED),
        InstallStage.CONFIRMED to setOf(InstallStage.PERSIST_PLANNED,
            InstallStage.REJECTED, InstallStage.CANCELLED),
        InstallStage.PERSIST_PLANNED to setOf(InstallStage.REGISTERED,
            InstallStage.REJECTED),
        InstallStage.REGISTERED to setOf(InstallStage.DONE),
        InstallStage.DONE to emptySet(),
        InstallStage.REJECTED to emptySet(),
        InstallStage.CANCELLED to emptySet(),
    )

    /**
     * 推进状态机；非法推进（跳步/终态再推进/确认前落盘）抛
     * IllegalStateException 中文说明——链路顺序是安全口径，
     * 不许绕过哈希/信任/确认直达落盘。
     */
    fun advance(session: Session, to: InstallStage, reason: String = ""): Session {
        require(to in NEXT.getValue(session.stage)) {
            "安装链路不能从 ${session.stage} 跳到 $to"
        }
        return session.copy(
            stage = to,
            history = session.history + to,
            rejectReason = if (to == InstallStage.REJECTED) reason else session.rejectReason,
        )
    }

    fun canAdvance(session: Session, to: InstallStage): Boolean =
        to in NEXT.getValue(session.stage)

    // ---- 生命周期规则：停用消失 / 卸载 / 打开中停用失效会话 ----

    /** 打开中的插件会话（用户正停留在该插件页面/播放中）。 */
    data class OpenSession(val pluginId: String, val sessionId: String)

    enum class SessionAction {
        INVALIDATE_SESSION, CANCEL_REQUESTS, NAVIGATE_HOME, SHOW_NOTICE,
    }

    /**
     * 停用计划：区块/入口/搜索/设置面同步摘除、数据保留、再启用
     * 装回；若插件正打开着，须失效会话+取消请求+返回主页+提示，
     * 不许空白/无限加载（总案第 4 节）。
     */
    data class DisablePlan(
        val pluginId: String,
        val removedZoneId: String?,
        val removedSlots: List<String>,
        val unsyncInterfaceSites: Boolean,
        val dataRetained: Boolean,
        val sessionActions: List<SessionAction>,
        val notice: String,
    )

    fun disablePlan(plugin: InstalledPlugin, openSession: OpenSession?): DisablePlan {
        val m = plugin.manifest
        val open = openSession?.pluginId == m.id
        return DisablePlan(
            pluginId = m.id,
            removedZoneId = m.zone?.id,
            removedSlots = m.slots.map { it.slot } +
                if (m.zone != null && m.slots.none { it.slot == "bottom_bar" })
                    listOf("bottom_bar") else emptyList(),
            unsyncInterfaceSites = m.type == YzPluginType.INTERFACE,
            dataRetained = true,
            sessionActions = if (open) listOf(
                SessionAction.INVALIDATE_SESSION, SessionAction.CANCEL_REQUESTS,
                SessionAction.NAVIGATE_HOME, SessionAction.SHOW_NOTICE,
            ) else emptyList(),
            notice = if (open) "「${m.name}」已停用，已返回主页" else "",
        )
    }

    /**
     * 卸载计划：脚本/私有 KV/设置/密钥/备份全删、全部面摘除、
     * 接口站点摘除；打开中卸载同样失效会话。卸载不需要重装 App。
     */
    data class UninstallPlan(
        val pluginId: String,
        val removedZoneId: String?,
        val removedSlots: List<String>,
        val unsyncInterfaceSites: Boolean,
        val deleteScript: Boolean,
        val deletePrivateData: Boolean,
        val deleteSettingsAndSecrets: Boolean,
        val deleteBackup: Boolean,
        val sessionActions: List<SessionAction>,
        val notice: String,
    )

    fun uninstallPlan(plugin: InstalledPlugin, openSession: OpenSession?): UninstallPlan {
        val disable = disablePlan(plugin, openSession)
        return UninstallPlan(
            pluginId = plugin.manifest.id,
            removedZoneId = disable.removedZoneId,
            removedSlots = disable.removedSlots,
            unsyncInterfaceSites = disable.unsyncInterfaceSites,
            deleteScript = true,
            deletePrivateData = true,
            deleteSettingsAndSecrets = true,
            deleteBackup = true,
            sessionActions = disable.sessionActions,
            notice = if (disable.sessionActions.isNotEmpty())
                "「${plugin.manifest.name}」已卸载，已返回主页" else "",
        )
    }
}
