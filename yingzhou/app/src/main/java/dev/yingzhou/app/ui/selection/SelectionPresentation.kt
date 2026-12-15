package dev.yingzhou.app.ui.selection

/** Presentation only: never changes source addresses or host content classification. */
internal object SelectionPresentation {
    fun displayUnit(unit: String, title: String): String =
        if (unit == "项" && (title.contains("漫画") || title.startsWith("话数"))) "话" else unit

    fun compactHeight(heightDp: Float, fontScale: Float): Boolean =
        heightDp < 360f || (fontScale >= 1.3f && heightDp < 480f)

    fun toolsBudget(heightDp: Float): Float = (heightDp * .30f).coerceIn(0f, 156f)

    fun preferTitleList(preferList: Boolean, names: List<String>, widthDp: Float, fontScale: Float): Boolean =
        preferList || (widthDp < 480f && names.take(24).count { it.length > if (fontScale >= 1.3f) 10 else 18 } >= 3)
}
