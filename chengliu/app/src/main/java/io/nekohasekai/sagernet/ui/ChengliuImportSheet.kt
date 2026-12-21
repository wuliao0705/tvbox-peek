package io.nekohasekai.sagernet.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.SagerDatabase
import io.nekohasekai.sagernet.fmt.AbstractBean
import io.nekohasekai.sagernet.group.RawUpdater
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.SubscriptionFoundException
import io.nekohasekai.sagernet.ktx.onMainDispatcher
import io.nekohasekai.sagernet.ktx.readableMessage
import io.nekohasekai.sagernet.ktx.runOnDefaultDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 澄流导入 sheet（P2，设计规格 §4.5/§7）。
 *
 * 四入口：粘贴链接 / 扫码（[ScannerActivity]）/ 文件
 * （[ActivityResultContracts.OpenDocument] 读文本）/ 订阅链接；
 * 剪贴板像节点/订阅链接时显示检测横幅。
 *
 * 导入路与首页既有路一致：[RawUpdater.parseRaw] 识别 ->
 * [ProfileManager.createProfile] 落到 [DataStore.selectedGroupForImport]；
 * 订阅由 [SubscriptionFoundException] 识别后交
 * [MainActivity.importSubscription]（其内部有确认弹窗）。
 * 预览先行：节点数/重复数（名称+地址与现有库比对，重复导入时跳过）、
 * 失败逐行给原因不整批失败（整段解析失败且像多行链接时逐行重试）。
 */
class ChengliuImportSheet : BottomSheetDialogFragment() {

    private enum class InputMode { PASTE, SUBSCRIPTION }

    private var inputMode = InputMode.PASTE

    /** 预览结果：可导入的 bean（已剔重复）+ 订阅链接（二选一）。 */
    private var pendingBeans: List<AbstractBean> = emptyList()
    private var pendingDuplicates = 0
    private var pendingSubscription: String? = null
    private var busy = false

    private val openDocument = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        val ctx = context ?: return@registerForActivityResult
        lifecycleScope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
                }
            }
            val content = text.getOrNull()
            if (content.isNullOrBlank()) {
                toast(
                    getString(
                        R.string.clr_import_file_read_failed,
                        text.exceptionOrNull()?.readableMessage
                            ?: getString(R.string.clr_import_preview_empty)
                    )
                )
                return@launch
            }
            showInput(InputMode.PASTE, content)
            preview(content)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.layout_chengliu_import_sheet, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // 剪贴板检测：像节点链接（含 :// 且非普通网页）或订阅链接才显示横幅
        val clipboard = runCatching { SagerNet.getClipboardText() }.getOrDefault("")
        val banner = view.findViewById<TextView>(R.id.clr_import_clipboard_banner)
        if (looksLikeNodeOrSubscription(clipboard)) {
            banner.visibility = View.VISIBLE
            banner.setOnClickListener {
                showInput(InputMode.PASTE, clipboard)
                preview(clipboard)
            }
        }
        view.findViewById<View>(R.id.clr_import_paste).setOnClickListener {
            showInput(InputMode.PASTE, null)
        }
        view.findViewById<View>(R.id.clr_import_sub_link).setOnClickListener {
            showInput(InputMode.SUBSCRIPTION, null)
        }
        view.findViewById<View>(R.id.clr_import_scan).setOnClickListener {
            startActivity(Intent(requireContext(), ScannerActivity::class.java))
            dismiss()
        }
        view.findViewById<View>(R.id.clr_import_file).setOnClickListener {
            openDocument.launch(arrayOf("*/*"))
        }
        view.findViewById<View>(R.id.clr_import_preview_btn).setOnClickListener {
            val text = view.findViewById<EditText>(R.id.clr_import_input).text.toString()
            preview(text)
        }
        view.findViewById<View>(R.id.clr_import_confirm_btn).setOnClickListener {
            confirmImport()
        }
        ChengliuAppearance.paint(view)
    }

    private fun showInput(mode: InputMode, prefill: String?) {
        inputMode = mode
        val root = view ?: return
        root.findViewById<View>(R.id.clr_import_input_area).visibility = View.VISIBLE
        val input = root.findViewById<EditText>(R.id.clr_import_input)
        input.hint = getString(
            if (mode == InputMode.SUBSCRIPTION) R.string.clr_import_hint_sub
            else R.string.clr_import_hint_paste
        )
        if (prefill != null) input.setText(prefill)
        clearPending(root)
    }

    private fun clearPending(root: View) {
        pendingBeans = emptyList()
        pendingDuplicates = 0
        pendingSubscription = null
        root.findViewById<TextView>(R.id.clr_import_preview_text).visibility = View.GONE
        root.findViewById<View>(R.id.clr_import_confirm_btn).alpha = 0.45f
    }

    /** 像节点/订阅链接：含已知节点 scheme，或 http(s) 且带订阅特征参数/路径。 */
    private fun looksLikeNodeOrSubscription(text: String): Boolean {
        val t = text.trim()
        if (t.isBlank() || t.length > 200_000) return false
        val lower = t.lowercase()
        val nodeSchemes = listOf(
            "ss://", "ssr://", "vmess://", "vless://", "trojan://", "trojan-go://",
            "hysteria://", "hysteria2://", "hy2://", "tuic://", "juicity://",
            "socks://", "socks5://", "naive+", "sn://", "sing-box://", "clash://",
            "shadowrocket://", "quantumult-x://", "loon://", "oppa://",
        )
        if (nodeSchemes.any { lower.contains(it) }) return true
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            return listOf("sub", "subscribe", "token=", "clash", "sing-box", "profile")
                .any { lower.contains(it) }
        }
        return false
    }

    private data class Preview(
        val beans: List<AbstractBean>,
        val duplicates: Int,
        val subscription: String?,
        val errors: List<String>,
        val targetGroupName: String?,
    )

    private fun preview(rawText: String) {
        val root = view ?: return
        val text = rawText.trim()
        if (text.isBlank() || busy) return
        busy = true
        val previewText = root.findViewById<TextView>(R.id.clr_import_preview_text)
        previewText.visibility = View.VISIBLE
        previewText.text = getString(R.string.clr_import_parsing)
        // 后台线程里不能调 Fragment.getString（detach 后会抛），先在主线程取好文案
        val lineErrorFmt = getString(R.string.clr_import_line_error)
        val emptyText = getString(R.string.clr_import_preview_empty)
        val subText = getString(R.string.clr_import_preview_sub)
        runOnDefaultDispatcher {
            val result = try {
                buildPreview(text, lineErrorFmt, emptyText, subText)
            } catch (e: Exception) {
                Logs.w(e)
                Preview(
                    emptyList(), 0, null,
                    listOf(e.readableMessage), null
                )
            }
            onMainDispatcher {
                busy = false
                if (view !== root) return@onMainDispatcher
                pendingBeans = result.beans
                pendingDuplicates = result.duplicates
                pendingSubscription = result.subscription
                previewText.text = renderPreview(result)
                val canConfirm = result.beans.isNotEmpty() || result.subscription != null
                root.findViewById<View>(R.id.clr_import_confirm_btn).alpha =
                    if (canConfirm) 1f else 0.45f
            }
        }
    }

    /** 整段解析；失败且像多行链接时逐行重试，逐行收集失败原因（§7）。 */
    private suspend fun buildPreview(
        text: String,
        lineErrorFmt: String,
        emptyText: String,
        subText: String
    ): Preview {
        val errors = mutableListOf<String>()
        var beans: List<AbstractBean> = emptyList()
        try {
            beans = RawUpdater.parseRaw(text).orEmpty()
        } catch (e: SubscriptionFoundException) {
            return Preview(emptyList(), 0, e.link, errors, null)
        } catch (e: Exception) {
            val lines = text.lines().map { it.trim() }.filter { it.isNotBlank() }
            if (lines.size <= 1 || lines.none { it.contains("://") }) {
                errors.add(e.readableMessage)
                return Preview(emptyList(), 0, null, errors, null)
            }
            val collected = mutableListOf<AbstractBean>()
            lines.forEachIndexed { index, line ->
                try {
                    val parsed = RawUpdater.parseRaw(line).orEmpty()
                    if (parsed.isEmpty()) {
                        errors.add(String.format(lineErrorFmt, index + 1, emptyText))
                    } else {
                        collected.addAll(parsed)
                    }
                } catch (lineError: SubscriptionFoundException) {
                    // 多行里混订阅链接：整批按订阅走会丢其余行，如实报行错
                    errors.add(String.format(lineErrorFmt, index + 1, subText))
                } catch (lineError: Exception) {
                    errors.add(
                        String.format(lineErrorFmt, index + 1, lineError.readableMessage)
                    )
                }
            }
            beans = collected
        }
        if (beans.isEmpty()) return Preview(emptyList(), 0, null, errors, null)
        // 与现有库比对重复（名称+地址），重复的预览标数、导入跳过
        val existing = SagerDatabase.proxyDao.getAll()
            .mapNotNull { profile ->
                runCatching {
                    profile.displayName() + "|" + profile.displayAddress()
                }.getOrNull()
            }
            .toHashSet()
        val fresh = mutableListOf<AbstractBean>()
        var duplicates = 0
        for (bean in beans) {
            val key = runCatching {
                bean.displayName() + "|" + bean.displayAddress()
            }.getOrDefault("")
            if (key in existing) duplicates++ else fresh.add(bean)
        }
        val targetName = runCatching {
            val targetId = DataStore.selectedGroupForImport()
            SagerDatabase.groupDao.getById(targetId)?.displayName()
        }.getOrNull()
        return Preview(fresh, duplicates, null, errors, targetName)
    }

    private fun renderPreview(result: Preview): String {
        val lines = mutableListOf<String>()
        when {
            result.subscription != null ->
                lines.add(getString(R.string.clr_import_preview_sub))
            result.beans.isEmpty() && result.duplicates == 0 ->
                lines.add(getString(R.string.clr_import_preview_empty))
            else -> {
                lines.add(
                    getString(
                        R.string.clr_import_preview_nodes,
                        result.beans.size + result.duplicates,
                        result.duplicates
                    )
                )
                result.targetGroupName?.let {
                    lines.add(getString(R.string.clr_import_target, it))
                }
                result.beans.take(PREVIEW_LIST_LIMIT).forEach { bean ->
                    lines.add(
                        "· " + runCatching {
                            bean.displayName() + "  " + bean.displayAddress()
                        }.getOrDefault("")
                    )
                }
                if (result.beans.size > PREVIEW_LIST_LIMIT) {
                    lines.add(
                        getString(
                            R.string.clr_import_preview_more,
                            result.beans.size - PREVIEW_LIST_LIMIT
                        )
                    )
                }
            }
        }
        lines.addAll(result.errors)
        return lines.joinToString("\n")
    }

    private fun confirmImport() {
        if (busy) return
        val subscription = pendingSubscription
        val beans = pendingBeans
        if (subscription == null && beans.isEmpty()) return
        busy = true
        val duplicates = pendingDuplicates
        runOnDefaultDispatcher {
            try {
                if (subscription != null) {
                    val uri: Uri = if (subscription.startsWith("sn://")) {
                        subscription.toUri()
                    } else {
                        Uri.parse(subscription)
                    }
                    val main = activity as? MainActivity
                    if (main != null) {
                        // importSubscription 内部导航分组页 + 弹确认框
                        main.importSubscription(uri)
                        onMainDispatcher {
                            busy = false
                            toast(getString(R.string.clr_import_sub_confirm))
                            dismissAllowingStateLoss()
                        }
                    } else {
                        onMainDispatcher {
                            busy = false
                            toast(getString(R.string.clr_import_failed, subscription))
                        }
                    }
                } else {
                    val targetId = DataStore.selectedGroupForImport()
                    for (bean in beans) ProfileManager.createProfile(targetId, bean)
                    onMainDispatcher {
                        busy = false
                        toast(
                            if (duplicates > 0) {
                                getString(
                                    R.string.clr_import_done_dup, beans.size, duplicates
                                )
                            } else {
                                getString(R.string.clr_import_done, beans.size)
                            }
                        )
                        dismissAllowingStateLoss()
                    }
                }
            } catch (e: Exception) {
                Logs.w(e)
                onMainDispatcher {
                    busy = false
                    toast(getString(R.string.clr_import_failed, e.readableMessage))
                }
            }
        }
    }

    private fun toast(text: String) {
        val main = activity as? MainActivity
        if (main != null) main.snackbar(text).show()
        else context?.let { Toast.makeText(it, text, Toast.LENGTH_SHORT).show() }
    }

    companion object {
        private const val PREVIEW_LIST_LIMIT = 8
    }
}
