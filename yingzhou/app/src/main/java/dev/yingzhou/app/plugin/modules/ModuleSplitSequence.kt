package dev.yingzhou.app.plugin.modules

// 作者：无聊
// P0-5 路D：四模块拆分顺序与每步验收规则（纯逻辑，未接线）。
// 依据：总案第 5 节「先直播（边界最清）→ 音乐 → 短剧 → 阅读（数据迁移
// 最重，最后）」+ 每步真机验收口径；report-B 3.5/5.7 验收清单。
// 本文件只给顺序与门禁裁决，不执行拆分、不删现有业务代码。

/** 每步验收证据项：真机/实测证据齐了才算过，本地自测不冒充真机。 */
enum class SplitGateEvidence {
    /** 空宿主（没装该插件）无该业务区块/入口/搜索贡献。 */
    EMPTY_HOST_NO_BUSINESS,

    /** 装插件文件/链接后不重启即出现区块。 */
    INSTALL_SHOWS_ZONE,

    /** 完整使用闭环（浏览→详情→播放/阅读）可用。 */
    CLOSED_LOOP_USABLE,

    /** 停用后区块、入口、搜索结果、设置入口同步消失。 */
    DISABLE_REMOVES_ALL_ENTRIES,

    /** 隐藏后仍启用、数据不丢、可从插件中心打开。 */
    HIDE_KEEPS_ENABLED_AND_DATA,

    /** 数据迁移不丢：旧资产迁入、连续迁两次无重复（幂等）。 */
    DATA_MIGRATION_IDEMPOTENT,

    /** 底栏统一规格、末位返回主页、可隐藏启用。 */
    BOTTOM_BAR_UNIFIED,

    /** 卸载后用户资产保留、重装重新挂接。 */
    UNINSTALL_KEEPS_USER_DATA,

    /** 插件崩溃隔离，不拖死宿主、宿主最低导航可用。 */
    CRASH_ISOLATED,

    /** 音视频模块首帧/起播不卡（阅读模块以翻页不卡等价证据替代）。 */
    FIRST_FRAME_OR_PAGING_SMOOTH,
}

data class ModuleSplitStep(
    val module: BusinessModuleId,
    /** 第几步（1 起），与拆分顺序一致。 */
    val order: Int,
    /** 为什么排在这里（边界清晰度/数据迁移重量）。 */
    val rationale: String,
    /** 本步必须集齐的验收证据。 */
    val requiredEvidence: Set<SplitGateEvidence>,
    /** 本步特有验收点（模块闭环细节）。 */
    val moduleSpecificChecks: List<String>,
    /** 本步回滚方式：插件回退优先于 App 降级，数据指针可回滚。 */
    val rollback: String,
)

object ModuleSplitSequence {

    private val commonEvidence = setOf(
        SplitGateEvidence.EMPTY_HOST_NO_BUSINESS,
        SplitGateEvidence.INSTALL_SHOWS_ZONE,
        SplitGateEvidence.CLOSED_LOOP_USABLE,
        SplitGateEvidence.DISABLE_REMOVES_ALL_ENTRIES,
        SplitGateEvidence.HIDE_KEEPS_ENABLED_AND_DATA,
        SplitGateEvidence.DATA_MIGRATION_IDEMPOTENT,
        SplitGateEvidence.BOTTOM_BAR_UNIFIED,
        SplitGateEvidence.UNINSTALL_KEEPS_USER_DATA,
        SplitGateEvidence.CRASH_ISOLATED,
        SplitGateEvidence.FIRST_FRAME_OR_PAGING_SMOOTH,
    )

    /** 拆分顺序：直播→音乐→短剧→阅读，阅读数据迁移最重放最后。 */
    val steps: List<ModuleSplitStep> = listOf(
        ModuleSplitStep(
            module = BusinessModuleId.LIVE, order = 1,
            rationale = "边界最清：频道业务与原生播放天然分离，先拆它验证宿主挂载链路",
            requiredEvidence = commonEvidence,
            moduleSpecificChecks = listOf(
                "分组频道可浏览、快速换台不串台", "收藏频道迁移后仍在",
                "直播真实首帧、掉线有明确提示", "停用后直播会话与后台任务停止",
            ),
            rollback = "回退直播插件版本或停用插件，宿主最低导航保留，收藏频道数据指针回滚旧空间",
        ),
        ModuleSplitStep(
            module = BusinessModuleId.MUSIC, order = 2,
            rationale = "队列业务与宿主媒体会话边界次清，验证后台音频/锁屏仍归宿主",
            requiredEvidence = commonEvidence,
            moduleSpecificChecks = listOf(
                "搜索→播放有真实声音、切歌不串歌", "歌单/收藏迁移后仍在",
                "返回主页后按用户设置继续播放", "停用后业务会话停止、入口撤销",
            ),
            rollback = "回退音乐插件版本或停用插件，歌单/收藏数据指针回滚旧空间",
        ),
        ModuleSplitStep(
            module = BusinessModuleId.SHORT_DRAMA, order = 3,
            rationale = "选集/追剧业务独立，一键导入 py 与预载策略接口需先有播放链路验证",
            requiredEvidence = commonEvidence,
            moduleSpecificChecks = listOf(
                "剧目浏览→选集→播放闭环", "观看历史与集数进度迁移后可续看",
                "快速切集不串集不黑屏", "一键导入 py 后剧目可用",
            ),
            rollback = "回退短剧插件版本或停用插件，观看历史数据指针回滚旧空间",
        ),
        ModuleSplitStep(
            module = BusinessModuleId.READING, order = 4,
            rationale = "数据迁移最重（书架/进度/书签/书源多代数据并存），放最后且单独演练",
            requiredEvidence = commonEvidence,
            moduleSpecificChecks = listOf(
                "四键底栏书架/发现/书源管理/返回主页", "书架/进度/书签迁移后不丢不串书",
                "正文自选色不被全局主题覆盖", "连续翻页不卡、横竖屏不丢位置",
                "旧 Archive 与旧映舟阅读数据来源标识可区分",
            ),
            rollback = "回退阅读插件版本，书架数据从迁移前备份恢复；不承诺装旧 APK 降级恢复",
        ),
    )

    fun stepOf(module: BusinessModuleId): ModuleSplitStep =
        steps.first { it.module == module }

    /** 本步验收裁决：证据缺项列表，空=本步通过。 */
    fun missingEvidence(
        step: ModuleSplitStep,
        evidence: Set<SplitGateEvidence>,
    ): List<SplitGateEvidence> =
        (step.requiredEvidence - evidence).sortedBy { it.ordinal }

    fun stepPassed(step: ModuleSplitStep, evidence: Set<SplitGateEvidence>): Boolean =
        missingEvidence(step, evidence).isEmpty()

    /**
     * 能否开始某一步：前一步未通过不得跳步（尤其阅读不得提前）。
     * completed 为已通过验收的模块集合。
     */
    fun canStart(module: BusinessModuleId, completed: Set<BusinessModuleId>): Boolean {
        val step = stepOf(module)
        return steps.filter { it.order < step.order }.all { it.module in completed }
    }

    /** 下一步应拆哪个模块：按顺序第一个未完成的；全完成返回 null。 */
    fun nextModule(completed: Set<BusinessModuleId>): BusinessModuleId? =
        steps.sortedBy { it.order }.firstOrNull { it.module !in completed }?.module

    /** 顺序自检：四步齐全、order 连续、与描述符目录顺序一致。 */
    fun validateSequence(): List<String> {
        val errors = mutableListOf<String>()
        if (steps.map { it.module } != ModuleSplitCatalog.descriptors.map { it.module })
            errors += "拆分顺序与描述符目录顺序不一致"
        if (steps.map { it.order } != listOf(1, 2, 3, 4))
            errors += "拆分步序须为 1..4 连续"
        if (steps.last().module != BusinessModuleId.READING)
            errors += "阅读数据迁移最重，必须最后拆"
        steps.forEach { step ->
            if (step.requiredEvidence != commonEvidence)
                errors += "${step.module} 验收证据集不完整"
            if (step.moduleSpecificChecks.isEmpty())
                errors += "${step.module} 缺模块特有验收点"
            if (step.rollback.isBlank()) errors += "${step.module} 缺回滚方式"
        }
        return errors
    }
}
