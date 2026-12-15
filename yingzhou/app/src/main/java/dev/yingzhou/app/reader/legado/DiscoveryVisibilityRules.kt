package dev.yingzhou.app.reader.legado

/**
 * 发现页可见性诊断（纯 Kotlin）：不同书源发现规则形态（分类/榜单/菜单/控件/纯搜索）
 * 都要可见可点；空发现给明确诊断与恢复动作，不白屏、不误报。
 */
enum class DiscoveryAction {
    RETRY_MENU, RETRY_LIST, OPEN_MENU, LOGIN, SEARCH, SWITCH_SOURCE, MANAGE_SOURCES, PICK_CATEGORY
}

enum class DiscoveryCode {
    OK, NO_SOURCES, EXPLORE_DISABLED, NO_EXPLORE_URL, NO_RULE_EXPLORE, MENU_EMPTY,
    CONTROLS_ONLY, CATEGORY_EMPTY, SEARCH_EMPTY, LOGIN_REQUIRED, MENU_ERROR, LIST_ERROR
}

data class DiscoveryDiagnosis(
    val code: DiscoveryCode,
    val message: String,
    val actions: List<DiscoveryAction>,
)

data class DiscoveryFacts(
    val hasSources: Boolean = true,
    val exploreDeclared: Boolean = true,   // 书源定义含 exploreUrl
    val exploreEnabled: Boolean = true,    // enabledExplore != false
    val ruleExploreDeclared: Boolean = true, // 含 ruleExplore（分类点开后解析书目）
    val menuCount: Int = 0,                // 发现菜单条目总数
    val menuUrlCount: Int = 0,             // 其中带 url 可点开分类的
    val menuControlCount: Int = 0,         // 其中 select/toggle/text/password/button 控件
    val classCount: Int = 0,               // classes 分类数
    val bookCount: Int = 0,
    val keyword: String = "",
    val hasLogin: Boolean = false,
    val searchable: Boolean = false,
    val menuError: String = "",
    val listError: String = "",
    val busy: Boolean = false,
)

object DiscoveryVisibilityRules {
    fun diagnose(facts: DiscoveryFacts): DiscoveryDiagnosis {
        if (!facts.hasSources) return DiscoveryDiagnosis(
            DiscoveryCode.NO_SOURCES, "导入书源，开始发现",
            listOf(DiscoveryAction.MANAGE_SOURCES))
        val error = facts.menuError.ifBlank { facts.listError }
        if (error.isNotBlank() && facts.bookCount == 0) {
            val auth = dev.yingzhou.app.reader.LegadoLoadRules.classify(error) ==
                dev.yingzhou.app.reader.LoadFailureKind.AUTH
            if (auth) return DiscoveryDiagnosis(
                DiscoveryCode.LOGIN_REQUIRED, "当前书源需要登录后才能显示发现内容",
                listOfNotNull(
                    if (facts.hasLogin) DiscoveryAction.LOGIN else null,
                    DiscoveryAction.RETRY_MENU, DiscoveryAction.SWITCH_SOURCE))
            return DiscoveryDiagnosis(
                if (facts.menuError.isNotBlank()) DiscoveryCode.MENU_ERROR else DiscoveryCode.LIST_ERROR,
                error,
                listOfNotNull(
                    DiscoveryAction.RETRY_MENU,
                    if (facts.hasLogin) DiscoveryAction.LOGIN else null,
                    if (facts.searchable) DiscoveryAction.SEARCH else null,
                    DiscoveryAction.SWITCH_SOURCE))
        }
        if (facts.bookCount > 0) return DiscoveryDiagnosis(DiscoveryCode.OK, "", emptyList())
        if (facts.keyword.isNotBlank()) return DiscoveryDiagnosis(
            DiscoveryCode.SEARCH_EMPTY, "当前书源没有匹配结果",
            listOfNotNull(DiscoveryAction.RETRY_LIST, DiscoveryAction.SWITCH_SOURCE))
        if (!facts.exploreEnabled) return DiscoveryDiagnosis(
            DiscoveryCode.EXPLORE_DISABLED, "此书源关闭了发现页（enabledExplore=false），可用搜索找书",
            listOfNotNull(
                if (facts.searchable) DiscoveryAction.SEARCH else null,
                DiscoveryAction.SWITCH_SOURCE, DiscoveryAction.MANAGE_SOURCES))
        if (!facts.exploreDeclared && facts.classCount == 0) return DiscoveryDiagnosis(
            DiscoveryCode.NO_EXPLORE_URL, "此书源未提供发现菜单（无 exploreUrl），可用搜索找书",
            listOfNotNull(
                if (facts.searchable) DiscoveryAction.SEARCH else null,
                if (facts.hasLogin) DiscoveryAction.LOGIN else null,
                DiscoveryAction.SWITCH_SOURCE))
        if (facts.menuCount == 0 && facts.classCount == 0) return DiscoveryDiagnosis(
            DiscoveryCode.MENU_EMPTY, "发现菜单为空，可能是书源规则已失效或需登录后才返回菜单",
            listOfNotNull(
                DiscoveryAction.RETRY_MENU,
                if (facts.hasLogin) DiscoveryAction.LOGIN else null,
                if (facts.searchable) DiscoveryAction.SEARCH else null,
                DiscoveryAction.SWITCH_SOURCE))
        if (facts.menuUrlCount == 0 && facts.classCount == 0 && facts.menuControlCount > 0)
            return DiscoveryDiagnosis(
                DiscoveryCode.CONTROLS_ONLY, "此书源发现页只有设置/操作项，点上方操作或切换书源",
                listOfNotNull(
                    DiscoveryAction.OPEN_MENU,
                    if (facts.searchable) DiscoveryAction.SEARCH else null,
                    DiscoveryAction.SWITCH_SOURCE))
        if (!facts.ruleExploreDeclared && facts.menuUrlCount > 0) return DiscoveryDiagnosis(
            DiscoveryCode.NO_RULE_EXPLORE, "此书源有发现分类但缺少书目解析规则（ruleExplore），点分类可能无书目",
            listOfNotNull(
                DiscoveryAction.PICK_CATEGORY,
                if (facts.searchable) DiscoveryAction.SEARCH else null,
                DiscoveryAction.SWITCH_SOURCE))
        return DiscoveryDiagnosis(
            DiscoveryCode.CATEGORY_EMPTY, "当前栏目暂无书目，换个分类试试",
            listOfNotNull(
                if (facts.menuCount > 0 || facts.classCount > 0) DiscoveryAction.PICK_CATEGORY else null,
                if (facts.hasLogin) DiscoveryAction.LOGIN else null,
                if (facts.searchable) DiscoveryAction.SEARCH else null,
                DiscoveryAction.SWITCH_SOURCE))
    }
}
