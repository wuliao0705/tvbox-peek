package dev.yingzhou.app.plugin.modules

// 作者：无聊
// P0-5 路D：四模块拆分数据迁移规则（纯逻辑，未接线）。
// 依据：总案第 5 节数据迁移列 + 第 11 节「先备份后切换、失败回滚」；
// report-B B-03（数据归用户不归可卸载插件、三层所有权、稳定身份、
// 幂等/原子/可取消/可恢复、收藏重关联四态、不凭弱标题串片）。
//
// 迁移对象：阅读书架/进度/书签、直播收藏频道、音乐歌单/收藏、
// 短剧观看历史——全部按稳定内容身份迁移，标题只是展示快照、永不作身份。

/**
 * 稳定内容身份：来源插件 + 来源内 id + 作品 id 三元组。
 * 任一段缺失即身份不完整，只能保留原记录待确认，禁止凭标题自动合并。
 */
data class StableContentIdentity(
    val module: BusinessModuleId,
    val sourcePluginId: String,
    val sourceId: String,
    val workId: String,
) {
    val isComplete: Boolean
        get() = sourcePluginId.isNotBlank() && sourceId.isNotBlank() && workId.isNotBlank()

    /** 幂等去重键：同一作品同一集合重复迁移只留一份。 */
    fun dedupeKey(collection: String): String =
        "$collection|${module.name}|$sourcePluginId|$sourceId|$workId"
}

/** 用户资产一条记录：书架项/收藏频道/歌单/观看历史等统一形态。 */
data class UserAssetRecord(
    /** 本地稳定记录 id，迁移前后不变。 */
    val recordId: String,
    val collection: String,
    val identity: StableContentIdentity,
    /** 展示快照标题：帮用户识别旧记录，不冒充最新源数据、不作身份。 */
    val displayTitle: String,
    /** 进度引用（阅读定位/集数进度/队列位置等）；与收藏分开存，重关联不覆盖。 */
    val progressRef: String = "",
    val updatedAtEpochMs: Long = 0L,
)

/** 三层数据所有权（report-B 5.2）：停用/卸载时各层去向不同。 */
enum class ModuleDataLayer { PLUGIN_TEMP, PLUGIN_CONFIG, USER_ASSET }

enum class ModuleDataFate { DELETE, KEEP, KEEP_BY_DEFAULT_CHOICE }

object ModuleDataOwnership {
    /** 停用：三层全保留（临时数据可保留或清理，但不清用户资产）。 */
    fun onDisable(layer: ModuleDataLayer): ModuleDataFate = ModuleDataFate.KEEP

    /**
     * 卸载：临时数据删除；配置默认保留可恢复（提供保留/清除选择）；
     * 用户资产默认保留、不随包删除——旧「卸载删私有 KV」不得删书架。
     */
    fun onUninstall(layer: ModuleDataLayer): ModuleDataFate = when (layer) {
        ModuleDataLayer.PLUGIN_TEMP -> ModuleDataFate.DELETE
        ModuleDataLayer.PLUGIN_CONFIG -> ModuleDataFate.KEEP_BY_DEFAULT_CHOICE
        ModuleDataLayer.USER_ASSET -> ModuleDataFate.KEEP
    }

    /** 插件没装/来源不可用时记录状态：是「对应功能未安装」，不是「作品已失效」。 */
    fun unavailableLabel(moduleInstalled: Boolean): String =
        if (moduleInstalled) "来源暂不可用" else "对应功能未安装"
}

/** 迁移阶段（report-B 5.5 流程）：顺序不可跳，备份在写入与切换之前。 */
enum class MigrationPhase {
    INVENTORY,          // 只读盘点
    PREVIEW,            // 生成迁移预览与冲突清单
    BACKUP,             // 创建可恢复备份
    WRITE_NEW,          // 写入新数据空间（旧指针不动）
    VERIFY,             // 核对数量、身份和关键字段
    SWITCH_POINTER,     // 切换读取指针
    OBSERVE,            // 观察期
    CLEAN_REGENERABLE,  // 确认后只清理可再生旧缓存
}

enum class MigrationOutcome {
    IN_PROGRESS,

    /** 切换前失败/取消：旧指针未动，丢弃新空间活跃视图，用户继续用旧数据。 */
    ROLLED_BACK_KEEP_OLD,

    /** 切换后发现问题：从备份恢复，不把「恢复旧页面」当数据回滚成功。 */
    RESTORE_FROM_BACKUP,

    COMPLETED,
}

/**
 * 一次迁移运行的状态机：先备份后切换、失败回滚、幂等重跑。
 * 纯逻辑裁决，不真正读写数据库；接线时执行器按此状态机落盘。
 */
data class ModuleMigrationRun(
    val module: BusinessModuleId,
    val phase: MigrationPhase = MigrationPhase.INVENTORY,
    val backupCreated: Boolean = false,
    val verifyPassed: Boolean = false,
    val pointerSwitched: Boolean = false,
    val outcome: MigrationOutcome = MigrationOutcome.IN_PROGRESS,
) {
    /** 能否进入下一阶段：备份未建不得写入/切换，核对未过不得切换。 */
    fun canAdvanceTo(next: MigrationPhase): Boolean {
        if (outcome != MigrationOutcome.IN_PROGRESS) return false
        if (next.ordinal != phase.ordinal + 1) return false
        return when (next) {
            MigrationPhase.WRITE_NEW, MigrationPhase.SWITCH_POINTER -> backupCreated
            MigrationPhase.OBSERVE -> pointerSwitched
            MigrationPhase.CLEAN_REGENERABLE -> pointerSwitched && verifyPassed
            else -> true
        }.let { gate ->
            // 切换指针额外要求核对通过；其余阶段只看上面的门禁。
            if (next == MigrationPhase.SWITCH_POINTER) gate && verifyPassed else gate
        }
    }

    fun advanceTo(next: MigrationPhase): ModuleMigrationRun? =
        if (canAdvanceTo(next)) copy(phase = next) else null

    /** 失败/取消裁决：切换前回滚保旧，切换后从备份恢复。 */
    fun onFailureOrCancel(): ModuleMigrationRun = copy(
        outcome = if (pointerSwitched) MigrationOutcome.RESTORE_FROM_BACKUP
        else MigrationOutcome.ROLLED_BACK_KEEP_OLD,
    )

    /** 完成裁决：必须走完观察期且指针已切换、核对已过。 */
    fun complete(): ModuleMigrationRun? =
        if (phase == MigrationPhase.CLEAN_REGENERABLE && pointerSwitched && verifyPassed)
            copy(outcome = MigrationOutcome.COMPLETED) else null
}

object ModuleMigrationRules {

    /** 每模块必须迁移的用户资产集合（与描述符 dataCollections 对账）。 */
    fun requiredCollections(module: BusinessModuleId): List<String> =
        ModuleSplitCatalog.byModule(module).dataCollections

    /**
     * 幂等合并：把迁入记录并入既有集合，重复执行不重复创建资产。
     * 去重键 = 集合 + 稳定身份；身份不完整者按 recordId 去重、原样保留不丢弃。
     * 冲突时保留进度：progressRef 非空者胜（收藏与进度分开、重关联不覆盖进度），
     * 其次取 updatedAt 较新者；展示标题取较新快照，但永不据标题合并不同身份。
     */
    fun mergeAssets(
        existing: List<UserAssetRecord>,
        incoming: List<UserAssetRecord>,
    ): List<UserAssetRecord> {
        val byKey = LinkedHashMap<String, UserAssetRecord>()
        fun keyOf(r: UserAssetRecord): String =
            if (r.identity.isComplete) r.identity.dedupeKey(r.collection)
            else "record|${r.recordId}"
        for (record in existing + incoming) {
            val key = keyOf(record)
            val prev = byKey[key]
            byKey[key] = if (prev == null) record else mergePair(prev, record)
        }
        return byKey.values.toList()
    }

    private fun mergePair(a: UserAssetRecord, b: UserAssetRecord): UserAssetRecord {
        val newer = if (b.updatedAtEpochMs >= a.updatedAtEpochMs) b else a
        val progress = when {
            a.progressRef.isNotBlank() && b.progressRef.isBlank() -> a.progressRef
            b.progressRef.isNotBlank() && a.progressRef.isBlank() -> b.progressRef
            else -> newer.progressRef
        }
        return newer.copy(
            recordId = a.recordId, // 本地稳定 id 以先到者为准，迁移不换 id
            progressRef = progress,
            displayTitle = newer.displayTitle.ifBlank { a.displayTitle },
        )
    }

    /** 收藏重关联四态（report-B 5.6）：规划器只给裁决，不直接写库。 */
    enum class ReassociationDecision {
        KEEP_ORIGINAL,       // 原关联仍可信，保留
        TRUSTED_RELINK,      // 可信身份映射，可重关联
        NEEDS_CONFIRMATION,  // 并列候选/弱证据，需用户确认
        NOT_FOUND,           // 暂未找到，保留原记录不删除
    }

    /**
     * 重关联裁决：可靠身份映射优先；仅标题相似不自动覆盖；
     * 并列候选不自动选；目录快照不可信时不做批量重关联。
     * candidates 为候选稳定身份；trustedMapping 表示映射来自可信身份对照表。
     */
    fun reassociationDecision(
        original: StableContentIdentity,
        candidates: List<StableContentIdentity>,
        trustedMapping: Boolean,
        catalogSnapshotTrusted: Boolean,
        titleOnlyMatch: Boolean,
    ): ReassociationDecision = when {
        candidates.any { it == original && it.isComplete } ->
            ReassociationDecision.KEEP_ORIGINAL
        !catalogSnapshotTrusted -> ReassociationDecision.NEEDS_CONFIRMATION
        titleOnlyMatch -> ReassociationDecision.NEEDS_CONFIRMATION
        candidates.isEmpty() -> ReassociationDecision.NOT_FOUND
        candidates.size > 1 -> ReassociationDecision.NEEDS_CONFIRMATION
        trustedMapping && candidates.single().isComplete ->
            ReassociationDecision.TRUSTED_RELINK
        else -> ReassociationDecision.NEEDS_CONFIRMATION
    }

    /**
     * 迁移预览核对：数量对不上、身份不完整都要在预览里明示，
     * 不许静默丢弃；返回问题列表，空=可进入备份阶段。
     * 身份不完整不是丢弃理由——记录保留、标待确认，故只报数不报致命。
     */
    fun previewIssues(
        source: List<UserAssetRecord>,
        preview: List<UserAssetRecord>,
    ): List<String> {
        val issues = mutableListOf<String>()
        if (preview.size < source.size)
            issues += "迁移预览少了 ${source.size - preview.size} 条记录，禁止静默丢弃"
        val incomplete = source.count { !it.identity.isComplete }
        if (incomplete > 0)
            issues += "$incomplete 条记录稳定身份不完整，保留原记录待用户确认，不凭标题合并"
        val dupKeys = preview.filter { it.identity.isComplete }
            .groupBy { it.identity.dedupeKey(it.collection) }
            .count { it.value.size > 1 }
        if (dupKeys > 0) issues += "预览含 $dupKeys 组重复稳定身份，须先幂等去重"
        return issues
    }

    /** 核对门禁：数量、身份集合、关键进度字段全对上才许切换指针。 */
    fun verifyPassed(
        source: List<UserAssetRecord>,
        migrated: List<UserAssetRecord>,
    ): Boolean {
        if (migrated.size != mergeAssets(emptyList(), source).size) return false
        val sourceKeys = source.filter { it.identity.isComplete }
            .map { it.identity.dedupeKey(it.collection) }.toSet()
        val migratedKeys = migrated.filter { it.identity.isComplete }
            .map { it.identity.dedupeKey(it.collection) }.toSet()
        if (sourceKeys != migratedKeys) return false
        // 有进度的记录迁移后进度不得丢（书架进度/观看历史的核心验收）。
        val migratedByKey = migrated.filter { it.identity.isComplete }
            .associateBy { it.identity.dedupeKey(it.collection) }
        return source.filter { it.identity.isComplete && it.progressRef.isNotBlank() }
            .all { migratedByKey[it.identity.dedupeKey(it.collection)]
                ?.progressRef?.isNotBlank() == true }
    }
}
