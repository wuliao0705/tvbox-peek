package io.nekohasekai.sagernet.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.util.Base64
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.SwitchCompat
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.nekohasekai.sagernet.BuildConfig
import io.nekohasekai.sagernet.Key
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.assistant.AssistantLink
import io.nekohasekai.sagernet.assistant.AssistantService
import io.nekohasekai.sagernet.assistant.AssistantStore
import io.nekohasekai.sagernet.assistant.UserNodeSync
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.database.SagerDatabase
import io.nekohasekai.sagernet.fmt.AbstractBean
import io.nekohasekai.sagernet.fmt.http.HttpBean
import io.nekohasekai.sagernet.fmt.hysteria.HysteriaBean
import io.nekohasekai.sagernet.fmt.shadowsocks.ShadowsocksBean
import io.nekohasekai.sagernet.fmt.socks.SOCKSBean
import io.nekohasekai.sagernet.fmt.trojan.TrojanBean
import io.nekohasekai.sagernet.fmt.tuic.TuicBean
import io.nekohasekai.sagernet.fmt.v2ray.StandardV2RayBean
import io.nekohasekai.sagernet.fmt.v2ray.VMessBean
import io.nekohasekai.sagernet.group.RawUpdater
import io.nekohasekai.sagernet.ktx.SubscriptionFoundException
import io.nekohasekai.sagernet.ktx.onMainDispatcher
import io.nekohasekai.sagernet.ktx.readableMessage
import io.nekohasekai.sagernet.ktx.runOnDefaultDispatcher
import io.nekohasekai.sagernet.ktx.snackbar
import io.nekohasekai.sagernet.ktx.startFilesForResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import okhttp3.internal.closeQuietly
import java.util.zip.ZipInputStream

/**
 * 澄流「我的」页（预览 page-mine）：品牌/版本卡、全格式导入六入口、
 * 导出三格式、助手区（配对状态/设置/日志/三开关/一键撤销）、代理设置入口。
 *
 * 导入复用现有解析路：[RawUpdater.parseRaw]（Clash YAML / sing-box JSON /
 * base64 订阅 / 单链）+ [ProfileManager.createProfile] 落到
 * [DataStore.selectedGroupForImport]；订阅链接走 [MainActivity.importSubscription]
 * 的既有确认流程；二维码走 [ScannerActivity]。导出到剪贴板：Clash YAML
 * （ss/vmess/vless/trojan/hysteria2/tuic/socks/http，不支持的协议计数明报）、
 * 单链合集、base64 通用订阅。撤销真接 [AssistantLink.revokeAssistant]。
 */
class ChengliuMineFragment : ToolbarFragment(R.layout.fragment_chengliu_mine) {

    private lateinit var poolSummary: TextView
    private lateinit var pairStateText: TextView
    private lateinit var perAppText: TextView
    private lateinit var tunText: TextView
    private lateinit var syncSwitch: SwitchCompat
    private lateinit var autoRepairSwitch: SwitchCompat
    private lateinit var pinnedSwitch: SwitchCompat
    private lateinit var revokeButton: MaterialButton

    private var revoking = false
    private var syncingSwitches = false

    private val stateListener = object : AssistantLink.StateListener {
        override fun onConnectionStateChanged(state: AssistantLink.ConnectionState) {
            view?.post {
                if (isAdded && view != null) refreshAssistant()
            }
        }
    }

    private val importFile =
        registerForActivityResult(ActivityResultContracts.GetContent()) { file ->
            if (file != null) importFromFile(file)
        }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        toolbar.setTitle(R.string.clm_mine_title)

        poolSummary = view.findViewById(R.id.clm_pool_summary)
        pairStateText = view.findViewById(R.id.clm_pair_state_text)
        perAppText = view.findViewById(R.id.clm_per_app_text)
        tunText = view.findViewById(R.id.clm_tun_text)
        syncSwitch = view.findViewById(R.id.clm_switch_sync)
        autoRepairSwitch = view.findViewById(R.id.clm_switch_auto_repair)
        pinnedSwitch = view.findViewById(R.id.clm_switch_pinned)
        revokeButton = view.findViewById(R.id.clm_revoke)

        view.findViewById<TextView>(R.id.clm_version).text =
            getString(R.string.clm_version, BuildConfig.VERSION_NAME)
        view.findViewById<TextView>(R.id.clm_footer).text =
            getString(R.string.clm_footer, BuildConfig.VERSION_NAME)

        // 外观中心首卡 + 测速榜/诊断入口（规格 §4.4/§10）
        view.findViewById<View>(R.id.clm_row_appearance).setOnClickListener {
            (activity as? MainActivity)?.displayFragmentWithId(R.id.nav_appearance)
        }
        view.findViewById<View>(R.id.clm_row_speed_rank).setOnClickListener {
            (activity as? MainActivity)?.displayFragmentWithId(R.id.nav_speed_rank)
        }
        view.findViewById<View>(R.id.clm_row_diagnostics).setOnClickListener {
            startActivity(Intent(requireContext(), ChengliuDiagnosticsActivity::class.java))
        }

        // 导入六入口
        view.findViewById<View>(R.id.clm_import_sub).setOnClickListener { showSubscriptionDialog() }
        view.findViewById<View>(R.id.clm_import_clipboard).setOnClickListener { importClipboard() }
        view.findViewById<View>(R.id.clm_import_qr).setOnClickListener {
            startActivity(Intent(requireContext(), ScannerActivity::class.java))
        }
        view.findViewById<View>(R.id.clm_import_file).setOnClickListener {
            startFilesForResult(importFile, "*/*")
        }
        view.findViewById<View>(R.id.clm_import_link).setOnClickListener { showPasteLinkDialog() }
        view.findViewById<View>(R.id.clm_import_deeplink).setOnClickListener { showDeepLinkDialog() }

        // 导出三格式（复制到剪贴板）
        view.findViewById<View>(R.id.clm_export_clash).setOnClickListener { export(ExportKind.CLASH) }
        view.findViewById<View>(R.id.clm_export_nekobox).setOnClickListener { export(ExportKind.LINKS) }
        view.findViewById<View>(R.id.clm_export_universal).setOnClickListener {
            export(ExportKind.BASE64)
        }

        // 助手区
        view.findViewById<View>(R.id.clm_row_pair).setOnClickListener { openAssistantSettings() }
        view.findViewById<View>(R.id.clm_row_assistant_settings).setOnClickListener {
            openAssistantSettings()
        }
        // 操作日志就在助手设置页内（配对/开关/日志/撤销同页），入口直达该页
        view.findViewById<View>(R.id.clm_row_assistant_log).setOnClickListener {
            openAssistantSettings()
        }
        syncSwitch.setOnCheckedChangeListener { _, checked ->
            if (!syncingSwitches) AssistantStore.syncUserNodes = checked
        }
        autoRepairSwitch.setOnCheckedChangeListener { _, checked ->
            if (!syncingSwitches) AssistantStore.autoRepair = checked
        }
        pinnedSwitch.setOnCheckedChangeListener { _, checked ->
            if (!syncingSwitches) {
                AssistantStore.pinned = checked
                snackbar(
                    if (checked) R.string.assistant_pinned_on else R.string.assistant_pinned_off
                ).show()
            }
        }
        revokeButton.setOnClickListener { confirmRevoke() }

        // 代理设置入口（跳现有 fragment/activity）
        view.findViewById<View>(R.id.clm_row_route).setOnClickListener {
            (activity as? MainActivity)?.displayFragment(RouteFragment())
        }
        view.findViewById<View>(R.id.clm_row_per_app).setOnClickListener {
            startActivity(Intent(requireContext(), AppManagerActivity::class.java))
        }
        view.findViewById<View>(R.id.clm_row_tun).setOnClickListener {
            (activity as? MainActivity)?.displayFragment(SettingsFragment())
        }
        view.findViewById<View>(R.id.clm_row_groups).setOnClickListener {
            (activity as? MainActivity)?.displayFragment(GroupFragment())
        }
        view.findViewById<View>(R.id.clm_row_general).setOnClickListener {
            (activity as? MainActivity)?.displayFragment(SettingsFragment())
        }
        view.findViewById<View>(R.id.clm_row_about).setOnClickListener {
            (activity as? MainActivity)?.displayFragment(AboutFragment())
        }

        AssistantLink.addStateListener(stateListener)
        refreshAll()
        ChengliuAppearance.paint(view)
    }

    override fun onResume() {
        super.onResume()
        if (::poolSummary.isInitialized) refreshAll()
    }

    override fun onDestroyView() {
        AssistantLink.removeStateListener(stateListener)
        super.onDestroyView()
    }

    private fun openAssistantSettings() {
        (activity as? MainActivity)?.displayFragment(AssistantSettingsFragment())
    }

    private fun refreshAll() {
        // 外观中心行副标题：当前预设名
        view?.findViewById<TextView>(R.id.clm_appearance_sub)?.text = getString(
            R.string.clm_appearance_sub,
            getString(
                when (ChengliuAppearance.preset(requireContext())) {
                    ChengliuAppearance.PRESET_DAY -> R.string.cla_preset_day
                    ChengliuAppearance.PRESET_GEEK -> R.string.cla_preset_geek
                    ChengliuAppearance.PRESET_CUSTOM -> R.string.cla_preset_custom
                    else -> R.string.cla_preset_night
                }
            ),
        )
        refreshAssistant()
        refreshSettingsRows()
        runOnDefaultDispatcher {
            val nodes = runCatching { SagerDatabase.proxyDao.getAll().size }.getOrDefault(0)
            val groups = runCatching { SagerDatabase.groupDao.allGroups().size }.getOrDefault(0)
            onMainDispatcher {
                if (isAdded && view != null) {
                    poolSummary.text = getString(R.string.clm_pool_summary, nodes, groups)
                }
            }
        }
    }

    private fun refreshAssistant() {
        if (!::pairStateText.isInitialized) return
        val paired = AssistantStore.paired
        pairStateText.text = if (paired) {
            val connection = getString(
                AssistantUi.connectionUi(AssistantLink.connectionState, paired).textRes
            )
            getString(R.string.clm_pair_state_paired, connection)
        } else {
            getString(R.string.clm_pair_state_unpaired)
        }
        syncingSwitches = true
        syncSwitch.isChecked = AssistantStore.syncUserNodes
        autoRepairSwitch.isChecked = AssistantStore.autoRepair
        pinnedSwitch.isChecked = AssistantStore.pinned
        syncingSwitches = false
        revokeButton.isEnabled = paired && !revoking
        revokeButton.setText(
            if (paired) R.string.clm_revoke_button else R.string.clm_revoke_unpaired
        )
    }

    private fun refreshSettingsRows() {
        if (!::perAppText.isInitialized) return
        perAppText.text = if (DataStore.proxyApps) {
            val count = DataStore.individual.split("\n").count { it.isNotBlank() }
            getString(R.string.clm_per_app_on, count)
        } else {
            getString(R.string.clm_per_app_off)
        }
        tunText.setText(
            if (DataStore.serviceMode == Key.MODE_VPN) R.string.clm_tun_vpn
            else R.string.clm_tun_proxy
        )
    }

    // ---------- 导入 ----------

    private fun showSubscriptionDialog() {
        val input = EditText(requireContext()).apply {
            hint = getString(R.string.clm_sub_dialog_hint)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(true)
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.clm_sub_dialog_title)
            .setView(input)
            .setPositiveButton(R.string.confirm) { _, _ ->
                val url = input.text?.toString().orEmpty().trim()
                if (!url.startsWith("http://") && !url.startsWith("https://")) {
                    snackbar(R.string.clm_sub_invalid).show()
                } else {
                    // 复用 MainActivity 订阅导入确认流程（clash 形态 uri）
                    val uri = Uri.Builder()
                        .scheme("clash")
                        .authority("install-config")
                        .appendQueryParameter("url", url)
                        .build()
                    runOnDefaultDispatcher {
                        (requireActivity() as MainActivity).importSubscription(uri)
                    }
                }
            }
            .setNegativeButton(R.string.assistant_cancel, null)
            .show()
    }

    private fun showPasteLinkDialog() {
        val input = EditText(requireContext()).apply {
            hint = getString(R.string.clm_link_dialog_hint)
            minLines = 3
            maxLines = 8
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.clm_link_dialog_title)
            .setView(input)
            .setPositiveButton(R.string.confirm) { _, _ ->
                val text = input.text?.toString().orEmpty().trim()
                if (text.isEmpty()) {
                    snackbar(R.string.clm_link_empty).show()
                } else {
                    importText(text)
                }
            }
            .setNegativeButton(R.string.assistant_cancel, null)
            .show()
    }

    private fun showDeepLinkDialog() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.clm_deeplink_title)
            .setMessage(R.string.clm_deeplink_body)
            .setPositiveButton(R.string.clm_deeplink_copy) { _, _ ->
                val example = "chengliu://import?url=" +
                    Uri.encode("https://example.com/subscription")
                if (SagerNet.trySetPrimaryClip(example)) {
                    snackbar(R.string.clm_copied).show()
                } else {
                    snackbar(R.string.clm_export_failed).show()
                }
            }
            .setNegativeButton(R.string.assistant_cancel, null)
            .show()
    }

    private fun importClipboard() {
        val text = SagerNet.getClipboardText()
        if (text.isBlank()) {
            snackbar(R.string.clipboard_empty).show()
        } else {
            importText(text)
        }
    }

    /** 剪贴板/粘贴文本导入：与 ConfigurationFragment 同一条解析路。 */
    private fun importText(text: String) {
        runOnDefaultDispatcher {
            try {
                val proxies = RawUpdater.parseRaw(text)
                if (proxies.isNullOrEmpty()) {
                    onMainDispatcher { snackbar(R.string.clm_no_proxies_found).show() }
                } else {
                    importProfiles(proxies)
                }
            } catch (e: SubscriptionFoundException) {
                onSubscriptionFound(e.link)
            } catch (e: Exception) {
                onMainDispatcher {
                    snackbar(getString(R.string.clm_import_failed, e.readableMessage)).show()
                }
            }
        }
    }

    private fun importFromFile(file: Uri) {
        runOnDefaultDispatcher {
            try {
                val fileName = requireContext().contentResolver
                    .query(file, null, null, null, null)?.use { cursor ->
                        cursor.moveToFirst()
                        cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)
                            .let(cursor::getString)
                    }
                val proxies = mutableListOf<AbstractBean>()
                if (fileName != null && fileName.endsWith(".zip")) {
                    // WireGuard zip，与 ConfigurationFragment 文件导入一致
                    val zip = ZipInputStream(
                        requireContext().contentResolver.openInputStream(file)!!
                    )
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        if (entry.isDirectory) continue
                        val fileText = zip.bufferedReader().readText()
                        RawUpdater.parseRaw(fileText, entry.name)
                            ?.let { proxies.addAll(it) }
                        zip.closeEntry()
                    }
                    zip.closeQuietly()
                } else {
                    val fileText = requireContext().contentResolver
                        .openInputStream(file)!!.use { it.bufferedReader().readText() }
                    RawUpdater.parseRaw(fileText, fileName ?: "")
                        ?.let { proxies.addAll(it) }
                }
                if (proxies.isEmpty()) {
                    onMainDispatcher { snackbar(R.string.no_proxies_found_in_file).show() }
                } else {
                    importProfiles(proxies)
                }
            } catch (e: SubscriptionFoundException) {
                onSubscriptionFound(e.link)
            } catch (e: Exception) {
                onMainDispatcher {
                    snackbar(getString(R.string.clm_import_failed, e.readableMessage)).show()
                }
            }
        }
    }

    /** 文本里是订阅链接而非节点时：sn:// 走订阅导入，其余打开分组订阅编辑页确认。 */
    private suspend fun onSubscriptionFound(link: String) {
        if (link.startsWith("sn://")) {
            (requireActivity() as MainActivity).importSubscription(link.toUri())
            return
        }
        val subscriptionUri = Uri.parse(link)
        val subscriptionLink = subscriptionUri.getQueryParameter("url") ?: link
        val name = subscriptionUri.getQueryParameter("name")?.takeIf { it.isNotBlank() }
        onMainDispatcher {
            startActivity(
                Intent(requireContext(), GroupSettingsActivity::class.java).apply {
                    putExtra(GroupSettingsActivity.EXTRA_FROM_CLIPBOARD, true)
                    putExtra(
                        GroupSettingsActivity.EXTRA_GROUP_SUBSCRIPTION_LINK, subscriptionLink
                    )
                    if (name != null) putExtra(GroupSettingsActivity.EXTRA_GROUP_NAME, name)
                }
            )
        }
    }

    private suspend fun importProfiles(proxies: List<AbstractBean>) {
        val targetId = DataStore.selectedGroupForImport()
        for (proxy in proxies) {
            ProfileManager.createProfile(targetId, proxy)
        }
        onMainDispatcher {
            DataStore.editingGroup = targetId
            snackbar(
                resources.getQuantityString(R.plurals.added, proxies.size, proxies.size)
            ).show()
            refreshAll()
        }
    }

    // ---------- 导出 ----------

    private enum class ExportKind { CLASH, LINKS, BASE64 }

    private fun export(kind: ExportKind) {
        runOnDefaultDispatcher {
            try {
                val profiles = SagerDatabase.proxyDao.getAll()
                if (profiles.isEmpty()) {
                    onMainDispatcher { snackbar(R.string.clm_export_empty).show() }
                    return@runOnDefaultDispatcher
                }
                var skipped = 0
                val text: String
                val count: Int
                when (kind) {
                    ExportKind.LINKS, ExportKind.BASE64 -> {
                        val links = profiles.map { UserNodeSync.exportLink(it) }
                            .filter { it.isNotBlank() }
                        skipped = profiles.size - links.size
                        count = links.size
                        val joined = links.joinToString("\n")
                        text = if (kind == ExportKind.BASE64) {
                            Base64.encodeToString(
                                joined.toByteArray(Charsets.UTF_8), Base64.NO_WRAP
                            )
                        } else {
                            joined
                        }
                    }
                    ExportKind.CLASH -> {
                        val yaml = buildClashYaml(profiles)
                        skipped = yaml.second
                        count = profiles.size - skipped
                        text = yaml.first
                    }
                }
                onMainDispatcher {
                    when {
                        count == 0 -> snackbar(R.string.clm_export_empty).show()
                        SagerNet.trySetPrimaryClip(text) -> snackbar(
                            if (skipped > 0) {
                                getString(R.string.clm_export_done_skipped, count, skipped)
                            } else {
                                getString(R.string.clm_export_done, count)
                            }
                        ).show()
                        else -> snackbar(R.string.clm_export_failed).show()
                    }
                }
            } catch (e: Exception) {
                onMainDispatcher {
                    snackbar(getString(R.string.clm_import_failed, e.readableMessage)).show()
                }
            }
        }
    }

    /**
     * 生成 Clash YAML（proxies 段）。覆盖 ss/vmess/vless/trojan/hysteria2/
     * tuic/socks/http 的常用字段；其余协议（wireguard/ssh/shadowtls/链式等）
     * 跳过并计数，由调用方明报，不静默丢。
     * @return YAML 文本 to 跳过数
     */
    private fun buildClashYaml(profiles: List<ProxyEntity>): Pair<String, Int> {
        val sb = StringBuilder("proxies:\n")
        var skipped = 0
        val usedNames = mutableSetOf<String>()
        for (profile in profiles) {
            val bean = runCatching { profile.requireBean() }.getOrNull()
            if (bean == null || bean.serverAddress.isNullOrBlank() ||
                (bean.serverPort ?: 0) <= 0
            ) {
                skipped++
                continue
            }
            var name = bean.displayName().ifBlank { profile.displayName() }
            if (!usedNames.add(name)) {
                var suffix = 2
                while (!usedNames.add("$name ($suffix)")) suffix++
                name = "$name ($suffix)"
            }
            val lines = mutableListOf(
                "name: ${yamlQuote(name)}",
            )
            when (bean) {
                is ShadowsocksBean -> {
                    lines += "type: ss"
                    lines += "cipher: ${yamlQuote(bean.method.orEmpty())}"
                    lines += "password: ${yamlQuote(bean.password.orEmpty())}"
                    lines += "udp: true"
                }
                is VMessBean -> {
                    lines += if (bean.isVLESS) "type: vless" else "type: vmess"
                    lines += "uuid: ${yamlQuote(bean.uuid.orEmpty())}"
                    if (!bean.isVLESS) {
                        lines += "alterId: ${bean.alterId ?: 0}"
                        lines += "cipher: ${yamlQuote(bean.encryption?.takeIf { it.isNotBlank() } ?: "auto")}"
                    } else if (!bean.encryption.isNullOrBlank() && bean.encryption != "none") {
                        lines += "flow: ${yamlQuote(bean.encryption)}"
                    }
                    lines += v2rayTransportLines(bean)
                }
                is TrojanBean -> {
                    lines += "type: trojan"
                    lines += "password: ${yamlQuote(bean.password.orEmpty())}"
                    if (!bean.sni.isNullOrBlank()) lines += "sni: ${yamlQuote(bean.sni)}"
                    if (bean.allowInsecure == true) lines += "skip-cert-verify: true"
                    lines += v2rayTransportLines(bean)
                }
                is HysteriaBean -> {
                    if ((bean.protocolVersion ?: 2) < 2) {
                        skipped++
                        continue
                    }
                    lines += "type: hysteria2"
                    lines += "password: ${yamlQuote(bean.authPayload.orEmpty())}"
                    if (!bean.sni.isNullOrBlank()) lines += "sni: ${yamlQuote(bean.sni)}"
                    if (!bean.obfuscation.isNullOrBlank()) {
                        lines += "obfs: salamander"
                        lines += "obfs-password: ${yamlQuote(bean.obfuscation)}"
                    }
                    if (bean.allowInsecure == true) lines += "skip-cert-verify: true"
                }
                is TuicBean -> {
                    lines += "type: tuic"
                    lines += "uuid: ${yamlQuote(bean.uuid.orEmpty())}"
                    lines += "password: ${yamlQuote(bean.token.orEmpty())}"
                    if (!bean.sni.isNullOrBlank()) lines += "sni: ${yamlQuote(bean.sni)}"
                    if (!bean.congestionController.isNullOrBlank()) {
                        lines += "congestion-controller: ${yamlQuote(bean.congestionController)}"
                    }
                    if (bean.allowInsecure == true) lines += "skip-cert-verify: true"
                }
                is SOCKSBean -> {
                    lines += "type: socks5"
                    if (!bean.username.isNullOrBlank()) {
                        lines += "username: ${yamlQuote(bean.username)}"
                    }
                    if (!bean.password.isNullOrBlank()) {
                        lines += "password: ${yamlQuote(bean.password)}"
                    }
                }
                is HttpBean -> {
                    lines += "type: http"
                    if (!bean.username.isNullOrBlank()) {
                        lines += "username: ${yamlQuote(bean.username)}"
                    }
                    if (!bean.password.isNullOrBlank()) {
                        lines += "password: ${yamlQuote(bean.password)}"
                    }
                    if (bean.security == "tls") {
                        lines += "tls: true"
                        if (!bean.sni.isNullOrBlank()) lines += "sni: ${yamlQuote(bean.sni)}"
                        if (bean.allowInsecure == true) lines += "skip-cert-verify: true"
                    }
                }
                else -> {
                    skipped++
                    continue
                }
            }
            // server/port 插到 name/type 之后，保持 Clash 习惯顺序
            lines.add(2, "server: ${yamlQuote(bean.serverAddress)}")
            lines.add(3, "port: ${bean.serverPort}")
            sb.append("  - ").append(lines.first()).append('\n')
            for (line in lines.drop(1)) {
                sb.append("    ").append(line).append('\n')
            }
        }
        return sb.toString() to skipped
    }

    /** vmess/vless/trojan 的 tls 与 ws/grpc 传输字段。 */
    private fun v2rayTransportLines(bean: StandardV2RayBean): List<String> {
        val lines = mutableListOf<String>()
        if (bean !is TrojanBean) {
            // trojan 本身即 TLS，Clash 侧不写 tls 开关
            if (bean.security == "tls" || bean.security == "reality") {
                lines += "tls: true"
                if (!bean.sni.isNullOrBlank()) lines += "servername: ${yamlQuote(bean.sni)}"
                if (bean.allowInsecure == true) lines += "skip-cert-verify: true"
                if (bean.security == "reality" && !bean.realityPubKey.isNullOrBlank()) {
                    lines += "reality-opts:"
                    lines += "  public-key: ${yamlQuote(bean.realityPubKey)}"
                    if (!bean.realityShortId.isNullOrBlank()) {
                        lines += "  short-id: ${yamlQuote(bean.realityShortId)}"
                    }
                }
            }
            lines += "udp: true"
        }
        when (bean.type) {
            "ws" -> {
                lines += "network: ws"
                lines += "ws-opts:"
                lines += "  path: ${yamlQuote(bean.path?.takeIf { it.isNotBlank() } ?: "/")}"
                if (!bean.host.isNullOrBlank()) {
                    lines += "  headers:"
                    lines += "    Host: ${yamlQuote(bean.host)}"
                }
            }
            "grpc" -> {
                lines += "network: grpc"
                lines += "grpc-opts:"
                lines += "  grpc-service-name: ${yamlQuote(bean.path.orEmpty())}"
            }
        }
        return lines
    }

    private fun yamlQuote(value: String?): String =
        "'" + value.orEmpty().replace("'", "''") + "'"

    // ---------- 一键撤销 ----------

    private fun confirmRevoke() {
        if (revoking) return
        if (!AssistantStore.paired) {
            snackbar(R.string.assistant_not_paired_title).show()
            return
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.assistant_revoke_confirm_title)
            .setMessage(R.string.assistant_revoke_confirm_message)
            .setPositiveButton(R.string.assistant_revoke_button) { _, _ -> revoke() }
            .setNegativeButton(R.string.assistant_cancel, null)
            .show()
    }

    private fun revoke() {
        revoking = true
        revokeButton.isEnabled = false
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val result = AssistantLink.revokeAssistant()
                // 本地撤销立即生效；停掉前台服务
                AssistantService.stop(requireContext())
                if (isAdded && view != null) {
                    if (result.error.isNullOrBlank()) {
                        snackbar(R.string.assistant_revoked).show()
                    } else {
                        snackbar(
                            getString(R.string.assistant_revoked_server_failed, result.error)
                        ).show()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isAdded && view != null) {
                    snackbar(getString(R.string.assistant_revoke_failed, e.readableMessage))
                        .show()
                }
            } finally {
                revoking = false
                if (isAdded && view != null) refreshAssistant()
            }
        }
    }
}
