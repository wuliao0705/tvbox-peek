package io.nekohasekai.sagernet.ui

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.SwitchCompat
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.SagerNet
import java.util.Locale

/**
 * 澄流外观中心（规格 §10）：3 预设卡（澄夜/澄昼/极客，布局真变）+ 我的预设 +
 * 全部维度控件（明暗/强调色+自定义取色/节点布局/底栏/状态卡/字体/壁纸+模糊/
 * 密度/减少动效/延迟显示）+ 预设 JSON 导出（复制剪贴板）/导入（粘贴）。
 * 每次改动写 [ChengliuAppearance] 后 recreate，让底栏/首页布局真变。
 */
class ChengliuAppearanceFragment : ToolbarFragment(R.layout.fragment_chengliu_appearance) {

    private val pickWallpaper =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null && isAdded) {
                runCatching {
                    requireContext().contentResolver.takePersistableUriPermission(
                        uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
                ChengliuAppearance.setWallpaperUri(requireContext(), uri.toString())
                recreate()
            }
        }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ctx = requireContext()
        val p = ChengliuAppearance.palette(ctx)

        // 预设卡：点选套预设（全部维度一起变）后 recreate
        val presets = listOf(
            R.id.cla_preset_night to ChengliuAppearance.PRESET_NIGHT,
            R.id.cla_preset_day to ChengliuAppearance.PRESET_DAY,
            R.id.cla_preset_geek to ChengliuAppearance.PRESET_GEEK,
        )
        val currentPreset = ChengliuAppearance.preset(ctx)
        presets.forEach { (id, name) ->
            val card = view.findViewById<MaterialCardView>(id)
            if (name == currentPreset) {
                card.strokeColor = p.accent
                card.strokeWidth = dp(2)
            }
            card.setOnClickListener {
                ChengliuAppearance.applyPreset(ctx, name)
                recreate()
            }
        }

        // 我的预设：保存当前 / 套用已保存
        val hasSaved = ChengliuAppearance.hasSavedCustom(ctx)
        view.findViewById<TextView>(R.id.cla_my_state).setText(
            if (hasSaved) R.string.cla_saved else R.string.cla_my_none
        )
        view.findViewById<View>(R.id.cla_save_my).setOnClickListener {
            ChengliuAppearance.saveCustomPreset(ctx)
            toast(getString(R.string.cla_saved))
            recreate()
        }
        view.findViewById<View>(R.id.cla_apply_my).apply {
            isEnabled = hasSaved
            alpha = if (hasSaved) 1f else 0.45f
            setOnClickListener {
                if (ChengliuAppearance.applySavedCustom(ctx)) recreate()
            }
        }

        buildControls(view.findViewById(R.id.cla_controls))

        view.findViewById<View>(R.id.cla_export).setOnClickListener {
            val ok = SagerNet.trySetPrimaryClip(ChengliuAppearance.exportJson(ctx))
            toast(
                getString(
                    if (ok) R.string.cla_exported else R.string.cla_export_failed
                )
            )
        }
        view.findViewById<View>(R.id.cla_import).setOnClickListener { showImportDialog() }

        ChengliuAppearance.paint(view)
    }

    private fun buildControls(root: LinearLayout) {
        val ctx = requireContext()

        segmentSection(
            root, R.string.cla_mode,
            listOf(
                ChengliuAppearance.MODE_DARK to R.string.cla_mode_dark,
                ChengliuAppearance.MODE_LIGHT to R.string.cla_mode_light,
                ChengliuAppearance.MODE_SYSTEM to R.string.cla_mode_system,
            ),
            ChengliuAppearance.mode(ctx),
        ) { ChengliuAppearance.setMode(ctx, it); recreate() }

        accentSection(root)

        segmentSection(
            root, R.string.cla_node_layout,
            listOf(
                ChengliuAppearance.NODE_GRID2 to R.string.cla_node_grid2,
                ChengliuAppearance.NODE_SINGLE to R.string.cla_node_single,
                ChengliuAppearance.NODE_COMPACT to R.string.cla_node_compact,
            ),
            ChengliuAppearance.nodeLayout(ctx),
        ) { ChengliuAppearance.setNodeLayout(ctx, it); recreate() }

        segmentSection(
            root, R.string.cla_bottom_bar,
            listOf(
                ChengliuAppearance.BAR_CAPSULE to R.string.cla_bar_capsule,
                ChengliuAppearance.BAR_DOCKED to R.string.cla_bar_docked,
                ChengliuAppearance.BAR_HIDDEN to R.string.cla_bar_hidden,
            ),
            ChengliuAppearance.bottomBar(ctx),
        ) { ChengliuAppearance.setBottomBar(ctx, it); recreate() }

        segmentSection(
            root, R.string.cla_status_card,
            listOf(
                ChengliuAppearance.CARD_STANDARD to R.string.cla_card_standard,
                ChengliuAppearance.CARD_MINI to R.string.cla_card_mini,
                ChengliuAppearance.CARD_BIG to R.string.cla_card_big,
            ),
            ChengliuAppearance.statusCard(ctx),
        ) { ChengliuAppearance.setStatusCard(ctx, it); recreate() }

        sliderSection(
            root, R.string.cla_font_size,
            min = 85, max = 125,
            value = (ChengliuAppearance.fontScale(ctx) * 100).toInt(),
            format = { String.format(Locale.US, "%.2f×", it / 100f) },
        ) { ChengliuAppearance.setFontScale(ctx, it / 100f); recreate() }

        segmentSection(
            root, R.string.cla_wallpaper,
            listOf(
                ChengliuAppearance.WALL_NONE to R.string.cla_wall_none,
                ChengliuAppearance.WALL_AURORA to R.string.cla_wall_aurora,
                ChengliuAppearance.WALL_SUNSET to R.string.cla_wall_sunset,
                ChengliuAppearance.WALL_CUSTOM to R.string.cla_wall_custom,
            ),
            ChengliuAppearance.wallpaper(ctx),
        ) { value ->
            if (value == ChengliuAppearance.WALL_CUSTOM) {
                pickWallpaper.launch(arrayOf("image/*"))
            } else {
                ChengliuAppearance.setWallpaper(ctx, value)
                recreate()
            }
        }

        sliderSection(
            root, R.string.cla_blur,
            min = 0, max = 100,
            value = ChengliuAppearance.blur(ctx),
            format = { it.toString() },
        ) { ChengliuAppearance.setBlur(ctx, it); recreate() }

        sliderSection(
            root, R.string.cla_density,
            min = 70, max = 130,
            value = (ChengliuAppearance.density(ctx) * 100).toInt(),
            format = { String.format(Locale.US, "%.2f×", it / 100f) },
        ) { ChengliuAppearance.setDensity(ctx, it / 100f); recreate() }

        switchSection(root)

        segmentSection(
            root, R.string.cla_latency_style,
            listOf(
                ChengliuAppearance.LATENCY_NUMBER to R.string.cla_latency_number,
                ChengliuAppearance.LATENCY_SIGNAL to R.string.cla_latency_signal,
            ),
            ChengliuAppearance.latencyStyle(ctx),
        ) { ChengliuAppearance.setLatencyStyle(ctx, it); recreate() }
    }

    // ---- 控件生成（颜色走 palette token，选中态 accentSoft + accent 字） ----

    private fun card(root: LinearLayout, titleRes: Int): LinearLayout {
        val ctx = requireContext()
        val p = ChengliuAppearance.palette(ctx)
        val card = MaterialCardView(ctx).apply {
            setCardBackgroundColor(p.card)
            radius = dp(18).toFloat()
            cardElevation = 0f
            strokeColor = p.border
            strokeWidth = dp(1)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(12) }
        }
        val inner = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        inner.addView(TextView(ctx).apply {
            setText(titleRes)
            setTextColor(p.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        card.addView(inner)
        root.addView(card)
        return inner
    }

    private fun segmentSection(
        root: LinearLayout,
        titleRes: Int,
        options: List<Pair<String, Int>>,
        current: String,
        onPick: (String) -> Unit,
    ) {
        val ctx = requireContext()
        val p = ChengliuAppearance.palette(ctx)
        val inner = card(root, titleRes)
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(12) }
        }
        options.forEachIndexed { index, (value, labelRes) ->
            val selected = value == current
            val chip = TextView(ctx).apply {
                setText(labelRes)
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                if (selected) setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(if (selected) p.accent else p.muted)
                setPadding(dp(6), dp(10), dp(6), dp(10))
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(if (selected) p.accentSoft else p.card2)
                    setStroke(dp(1), if (selected) p.accent else p.border)
                }
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
                ).apply { if (index > 0) marginStart = dp(8) }
                setOnClickListener { if (!selected) onPick(value) }
            }
            row.addView(chip)
        }
        inner.addView(row)
    }

    private fun accentSection(root: LinearLayout) {
        val ctx = requireContext()
        val p = ChengliuAppearance.palette(ctx)
        val inner = card(root, R.string.cla_accent)
        val labels = mapOf(
            "teal" to R.string.cla_accent_teal,
            "blue" to R.string.cla_accent_blue,
            "purple" to R.string.cla_accent_purple,
            "pink" to R.string.cla_accent_pink,
            "orange" to R.string.cla_accent_orange,
        )
        val current = ChengliuAppearance.accentKey(ctx)
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(12) }
        }
        // 5 个预置强调色（ACCENTS 真色值）+ 自定义取色
        val entries = ChengliuAppearance.ACCENTS.entries.map { it.key to it.value } +
            ("custom" to ChengliuAppearance.customAccent(ctx).takeIf { it != 0 })
        entries.forEach { (key, color) ->
            val selected = key == current
            val column = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
                )
            }
            val dotBox = FrameLayout(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
            }
            dotBox.addView(View(ctx).apply {
                layoutParams = FrameLayout.LayoutParams(dp(38), dp(38), Gravity.CENTER)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color ?: p.card2)
                    setStroke(
                        if (selected) dp(3) else dp(1),
                        if (selected) p.text else p.border,
                    )
                }
            })
            if (key == "custom") {
                dotBox.addView(TextView(ctx).apply {
                    text = "+"
                    gravity = Gravity.CENTER
                    setTextColor(if (color != null) p.onAccent else p.muted)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                })
            }
            column.addView(dotBox)
            column.addView(TextView(ctx).apply {
                setText(labels[key] ?: R.string.cla_accent_custom)
                gravity = Gravity.CENTER
                setTextColor(if (selected) p.accent else p.muted)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(5) }
            })
            column.setOnClickListener {
                if (key == "custom") {
                    showCustomColorDialog()
                } else if (!selected) {
                    ChengliuAppearance.setAccent(ctx, key)
                    recreate()
                }
            }
            row.addView(column)
        }
        inner.addView(row)
    }

    private fun sliderSection(
        root: LinearLayout,
        titleRes: Int,
        min: Int,
        max: Int,
        value: Int,
        format: (Int) -> String,
        onCommit: (Int) -> Unit,
    ) {
        val ctx = requireContext()
        val p = ChengliuAppearance.palette(ctx)
        val inner = card(root, titleRes)
        val valueText = TextView(ctx).apply {
            text = format(value.coerceIn(min, max))
            setTextColor(p.accent)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        // 标题行右侧放当前值
        val title = inner.getChildAt(0) as TextView
        inner.removeView(title)
        inner.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                title,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(valueText)
        })
        inner.addView(SeekBar(ctx).apply {
            this.max = max - min
            progress = value.coerceIn(min, max) - min
            progressTintList = ColorStateList.valueOf(p.accent)
            thumbTintList = ColorStateList.valueOf(p.accent)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                    valueText.text = format(progress + min)
                }

                override fun onStartTrackingTouch(bar: SeekBar) = Unit

                override fun onStopTrackingTouch(bar: SeekBar) {
                    onCommit(bar.progress + min)
                }
            })
        })
    }

    private fun switchSection(root: LinearLayout) {
        val ctx = requireContext()
        val p = ChengliuAppearance.palette(ctx)
        val inner = card(root, R.string.cla_reduce_motion)
        val title = inner.getChildAt(0) as TextView
        inner.removeView(title)
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val texts = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
            )
            addView(title)
            addView(TextView(ctx).apply {
                setText(R.string.cla_reduce_motion_sub)
                setTextColor(p.faint)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(2) }
            })
        }
        row.addView(texts)
        row.addView(SwitchCompat(ctx).apply {
            // 红线：SwitchCompat 必须关 showText 并给空 textOn/textOff（0.1.0 崩溃根因）
            showText = false
            textOn = ""
            textOff = ""
            isChecked = ChengliuAppearance.reduceMotion(ctx)
            setOnCheckedChangeListener { _, checked ->
                ChengliuAppearance.setReduceMotion(ctx, checked)
                recreate()
            }
        })
        inner.addView(row)
    }

    private fun showCustomColorDialog() {
        val ctx = requireContext()
        val p = ChengliuAppearance.palette(ctx)
        // 预置 12 色网格选（简单取色，不引入第三方取色器）
        val colors = listOf(
            0xFF2EE6A8.toInt(), 0xFF35D0BA.toInt(), 0xFF4D7CFE.toInt(), 0xFF38BDF8.toInt(),
            0xFF9B6BFF.toInt(), 0xFFC084FC.toInt(), 0xFFFF5C8A.toInt(), 0xFFF43F5E.toInt(),
            0xFFFF9F43.toInt(), 0xFFF5B84C.toInt(), 0xFFB7E62E.toInt(), 0xFF94A3B8.toInt(),
        )
        val grid = GridLayout(ctx).apply {
            columnCount = 4
            setPadding(dp(20), dp(12), dp(20), dp(4))
        }
        val dialog = MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.cla_custom_color_title)
            .setView(grid)
            .setNegativeButton(R.string.assistant_cancel, null)
            .create()
        colors.forEach { color ->
            grid.addView(View(ctx).apply {
                layoutParams = GridLayout.LayoutParams().apply {
                    width = dp(52)
                    height = dp(52)
                    setMargins(dp(6), dp(6), dp(6), dp(6))
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color)
                    setStroke(dp(1), p.border)
                }
                setOnClickListener {
                    ChengliuAppearance.setCustomAccent(ctx, color)
                    dialog.dismiss()
                    recreate()
                }
            })
        }
        dialog.show()
    }

    private fun showImportDialog() {
        val ctx = requireContext()
        val input = EditText(ctx).apply {
            hint = getString(R.string.cla_import_hint)
            minLines = 5
            maxLines = 10
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.cla_import_title)
            .setView(input)
            .setPositiveButton(R.string.confirm) { _, _ ->
                val json = input.text?.toString().orEmpty().trim()
                if (json.isNotEmpty() && ChengliuAppearance.importJson(ctx, json)) {
                    toast(getString(R.string.cla_import_ok))
                    recreate()
                } else {
                    toast(getString(R.string.cla_import_fail))
                }
            }
            .setNegativeButton(R.string.assistant_cancel, null)
            .show()
    }

    private fun recreate() {
        if (isAdded) activity?.recreate()
    }

    private fun toast(text: String) {
        Toast.makeText(requireContext(), text, Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density + 0.5f).toInt()
}
