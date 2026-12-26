package io.legado.app.ui.book.read

import android.content.Context
import io.legado.app.constant.PreferKey
import io.legado.app.utils.GSON
import io.legado.app.utils.getPrefString
import io.legado.app.utils.putPrefString
import io.legado.app.utils.fromJsonSafe

object ReadMenuButtonConfig {

    const val TYPE_BUILTIN = "builtin"
    const val TYPE_CUSTOM = "custom"

    object Builtin {
        const val SEARCH = "search"
        const val AUTO_PAGE = "autoPage"
        const val REPLACE_RULE = "replaceRule"
        const val NIGHT_THEME = "nightTheme"
        const val CATALOG = "catalog"
        const val READ_ALOUD = "readAloud"
        const val READ_STYLE = "readStyle"
        const val SETTING = "setting"
        const val READ_ASSISTANT = "readAssistant"
        const val AI_SUMMARY = "aiSummary"
        const val PARAGRAPH_RULES = "paragraphRules"
        const val CHARACTERS = "characters"
        const val BUBBLE = "bubble"

        val ids = setOf(
            SEARCH,
            AUTO_PAGE,
            REPLACE_RULE,
            NIGHT_THEME,
            CATALOG,
            READ_ALOUD,
            READ_STYLE,
            SETTING,
            READ_ASSISTANT,
            AI_SUMMARY,
            PARAGRAPH_RULES,
            CHARACTERS,
            BUBBLE
        )
    }

    data class ButtonRef(
        val type: String = TYPE_BUILTIN,
        val id: String = "",
        val titleOverride: String = "",
        val iconPath: String = "",
        val nightIconPath: String = ""
    )

    data class ButtonLayout(
        val firstRow: List<ButtonRef> = emptyList(),
        val secondRow: List<ButtonRef> = emptyList()
    )

    fun load(context: Context): ButtonLayout {
        val raw = context.getPrefString(PreferKey.readMenuButtonLayout).orEmpty()
        val parsed = if (raw.isBlank()) null else {
            GSON.fromJsonSafe(raw, ButtonLayout::class.java)
        }
        val layout = sanitize(parsed ?: defaultLayout())
        return when {
            layout.isMisplacedAiDefault() -> defaultLayout()
            parsed != null && layout.isLegacyDefaultBeforeBubble() -> defaultLayout()
            parsed != null && layout.isDefaultWithBubbleInSecondRow() -> defaultLayout()
            // 17 瘦身：仍是旧出厂默认（9+4 分页键）才换新核心布局，
            // 用户在菜单编辑里自排过的布局原样保留。
            parsed != null && layout.isLegacyFullDefault() -> defaultLayout()
            parsed != null && layout.isPreviousSlimDefault() -> defaultLayout()
            else -> layout
        }
    }

    fun save(context: Context, layout: ButtonLayout) {
        context.putPrefString(PreferKey.readMenuButtonLayout, GSON.toJson(sanitize(layout)))
    }

    fun defaultLayout(): ButtonLayout {
        return ButtonLayout(defaultFirstRow(), defaultSecondRow())
    }

    // 默认 3+3：界面/搜索/朗读 + 目录/夜间/设置（目录与界面已互换位置）。
    // 自动翻页/替换/角色/段落/气泡/助手/AI 入口删出默认面板，
    // 内部实现保留，用户仍可在菜单编辑里加回。
    private fun defaultFirstRow(): List<ButtonRef> {
        return listOf(
            builtin(Builtin.READ_STYLE),
            builtin(Builtin.SEARCH),
            builtin(Builtin.READ_ALOUD)
        )
    }

    private fun defaultSecondRow(): List<ButtonRef> {
        return listOf(
            builtin(Builtin.CATALOG),
            builtin(Builtin.NIGHT_THEME),
            builtin(Builtin.SETTING)
        )
    }

    private fun ButtonLayout.isPreviousSlimDefault(): Boolean {
        return firstRow.map { it.id } == listOf(Builtin.CATALOG, Builtin.SEARCH, Builtin.READ_ALOUD) &&
            secondRow.map { it.id } == listOf(Builtin.READ_STYLE, Builtin.NIGHT_THEME, Builtin.SETTING)
    }

    private fun ButtonLayout.isLegacyFullDefault(): Boolean {
        return firstRow.map { it.type to it.id } == listOf(
            builtin(Builtin.SEARCH),
            builtin(Builtin.AUTO_PAGE),
            builtin(Builtin.REPLACE_RULE),
            builtin(Builtin.NIGHT_THEME),
            builtin(Builtin.CHARACTERS),
            builtin(Builtin.PARAGRAPH_RULES),
            builtin(Builtin.BUBBLE),
            builtin(Builtin.READ_ASSISTANT),
            builtin(Builtin.AI_SUMMARY)
        ).map { it.type to it.id } &&
                secondRow.map { it.type to it.id } == listOf(
            builtin(Builtin.CATALOG),
            builtin(Builtin.READ_ALOUD),
            builtin(Builtin.READ_STYLE),
            builtin(Builtin.SETTING)
        ).map { it.type to it.id }
    }

    fun builtin(id: String): ButtonRef {
        return ButtonRef(type = TYPE_BUILTIN, id = id)
    }

    fun supportsReplaceRules(isEpub: Boolean, directReader: Boolean): Boolean =
        !isEpub || !directReader

    fun supportsDirectReader(
        ref: ButtonRef,
        allowReplaceRules: Boolean = false,
        templateOnly: Boolean = false
    ): Boolean =
        ref.type != TYPE_BUILTIN || when (ref.id) {
            Builtin.REPLACE_RULE -> allowReplaceRules
            Builtin.NIGHT_THEME -> !templateOnly
            Builtin.SEARCH, Builtin.PARAGRAPH_RULES, Builtin.BUBBLE -> false
            else -> true
        }

    fun forDirectReader(
        layout: ButtonLayout,
        allowReplaceRules: Boolean = false,
        templateOnly: Boolean = false
    ): ButtonLayout =
        ButtonLayout(
            layout.firstRow.filter { supportsDirectReader(it, allowReplaceRules, templateOnly) },
            layout.secondRow.filter { supportsDirectReader(it, allowReplaceRules, templateOnly) }
        )

    private fun sanitize(layout: ButtonLayout): ButtonLayout {
        val first = sanitizeRow(layout.firstRow)
        val second = sanitizeRow(layout.secondRow)
        return ButtonLayout(first, second)
    }

    private fun sanitizeRow(row: List<ButtonRef>): List<ButtonRef> {
        return row.filter { ref ->
            when (ref.type) {
                TYPE_BUILTIN -> ref.id in Builtin.ids
                TYPE_CUSTOM -> ref.id.toLongOrNull() != null
                else -> false
            }
        }
    }

    private fun ButtonLayout.isMisplacedAiDefault(): Boolean {
        return firstRow.map { it.type to it.id } == defaultLegacyFirstRow().map { it.type to it.id } &&
                secondRow.map { it.type to it.id } == defaultAiShortcutRow().map { it.type to it.id }
    }

    private fun defaultLegacyFirstRow(): List<ButtonRef> {
        return listOf(
            builtin(Builtin.SEARCH),
            builtin(Builtin.AUTO_PAGE),
            builtin(Builtin.REPLACE_RULE),
            builtin(Builtin.NIGHT_THEME)
        )
    }

    private fun defaultAiShortcutRow(): List<ButtonRef> {
        return listOf(
            builtin(Builtin.CHARACTERS),
            builtin(Builtin.PARAGRAPH_RULES),
            builtin(Builtin.READ_ASSISTANT),
            builtin(Builtin.AI_SUMMARY)
        )
    }

    private fun ButtonLayout.isLegacyDefaultBeforeBubble(): Boolean {
        return firstRow.map { it.type to it.id } == listOf(
            builtin(Builtin.SEARCH),
            builtin(Builtin.AUTO_PAGE),
            builtin(Builtin.REPLACE_RULE),
            builtin(Builtin.NIGHT_THEME),
            builtin(Builtin.CHARACTERS),
            builtin(Builtin.PARAGRAPH_RULES),
            builtin(Builtin.READ_ASSISTANT),
            builtin(Builtin.AI_SUMMARY)
        ).map { it.type to it.id } &&
                secondRow.map { it.type to it.id } == listOf(
            builtin(Builtin.CATALOG),
            builtin(Builtin.READ_ALOUD),
            builtin(Builtin.READ_STYLE),
            builtin(Builtin.SETTING)
        ).map { it.type to it.id }
    }

    private fun ButtonLayout.isDefaultWithBubbleInSecondRow(): Boolean {
        return firstRow.map { it.type to it.id } == listOf(
            builtin(Builtin.SEARCH),
            builtin(Builtin.AUTO_PAGE),
            builtin(Builtin.REPLACE_RULE),
            builtin(Builtin.NIGHT_THEME),
            builtin(Builtin.CHARACTERS),
            builtin(Builtin.PARAGRAPH_RULES),
            builtin(Builtin.READ_ASSISTANT),
            builtin(Builtin.AI_SUMMARY)
        ).map { it.type to it.id } &&
                secondRow.map { it.type to it.id } == listOf(
            builtin(Builtin.CATALOG),
            builtin(Builtin.READ_ALOUD),
            builtin(Builtin.READ_STYLE),
            builtin(Builtin.BUBBLE),
            builtin(Builtin.SETTING)
        ).map { it.type to it.id }
    }
}
