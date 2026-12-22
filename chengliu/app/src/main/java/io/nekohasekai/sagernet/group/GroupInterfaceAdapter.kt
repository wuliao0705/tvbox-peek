package io.nekohasekai.sagernet.group

import android.graphics.drawable.ColorDrawable
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.chengliu.ui.ChengliuActivity
import io.nekohasekai.sagernet.chengliu.ui.theme.ClTheme
import io.nekohasekai.sagernet.database.GroupManager
import io.nekohasekai.sagernet.database.ProxyGroup
import io.nekohasekai.sagernet.ktx.onMainDispatcher
import io.nekohasekai.sagernet.ktx.runOnMainDispatcher
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume

/**
 * 订阅更新的用户界面桥。
 *
 * 存活守卫（0.4.0 重构）：本适配器被挂在 [GroupManager.userInterface] 静态引用上，
 * Activity 销毁后引用不会被自动清除（ChengliuActivity 侧未做清理），所以这里：
 * - 只弱引用 Activity，不阻止其回收；
 * - 每次弹 dialog / toast 前检查 isFinishing/isDestroyed，死了直接放弃
 *   （confirm 返回 false，绝不把更新流程挂死）；
 * - confirm/alert 用可取消挂起 + 超时兜底：调用方协程取消、Activity 销毁导致
 *   dialog 被 dismiss、或长时间无人应答时，都保证 resume，不会永不返回。
 */
class GroupInterfaceAdapter(context: ChengliuActivity) : GroupManager.Interface {

    private val activityRef = WeakReference(context)

    private fun aliveActivity(): ChengliuActivity? =
        activityRef.get()?.takeIf { !it.isFinishing && !it.isDestroyed }

    override suspend fun confirm(message: String): Boolean {
        if (aliveActivity() == null) return false
        return withTimeoutOrNull(CONFIRM_TIMEOUT_MS) {
            suspendCancellableCoroutine { cont ->
                showDialog(
                    cont = cont,
                    titleRes = R.string.confirm,
                    message = message,
                    positiveRes = R.string.yes,
                    negativeRes = R.string.no,
                    onPositive = { resumeOnce(cont, true) },
                    onNegativeOrCancel = { resumeOnce(cont, false) },
                )
            }
        } ?: false
    }

    override suspend fun alert(message: String) {
        if (aliveActivity() == null) return
        withTimeoutOrNull(CONFIRM_TIMEOUT_MS) {
            suspendCancellableCoroutine { cont ->
                showDialog(
                    cont = cont,
                    titleRes = R.string.ooc_warning,
                    message = message,
                    positiveRes = android.R.string.ok,
                    negativeRes = null,
                    onPositive = { resumeOnce(cont, Unit) },
                    onNegativeOrCancel = { resumeOnce(cont, Unit) },
                )
            }
        }
    }

    private fun <T> resumeOnce(cont: CancellableContinuation<T>, value: T) {
        if (cont.isActive) cont.resume(value)
    }

    /**
     * 在主线程安全地弹 dialog。任何一步失败（Activity 已死、窗口 token 失效、
     * 协程已取消）都走 [onNegativeOrCancel] 兜底 resume，调用方不会挂死。
     */
    private fun <T> showDialog(
        cont: CancellableContinuation<T>,
        titleRes: Int,
        message: String,
        positiveRes: Int,
        negativeRes: Int?,
        onPositive: () -> Unit,
        onNegativeOrCancel: () -> Unit,
    ) {
        val dialogRef = AtomicReference<AlertDialog?>(null)
        cont.invokeOnCancellation {
            runOnMainDispatcher {
                runCatching { dialogRef.get()?.dismiss() }
            }
        }
        runOnMainDispatcher {
            val activity = aliveActivity()
            if (activity == null || !cont.isActive) {
                onNegativeOrCancel()
                return@runOnMainDispatcher
            }
            try {
                val builder = MaterialAlertDialogBuilder(activity)
                    .setTitle(titleRes)
                    .setMessage(message)
                    .setPositiveButton(positiveRes) { _, _ -> onPositive() }
                    .setOnCancelListener { onNegativeOrCancel() }
                    // dismiss 是最后一道兜底：Activity 销毁带走 dialog 时也会触发，
                    // 已 resume 过则 resumeOnce 自动忽略。
                    .setOnDismissListener { onNegativeOrCancel() }
                if (negativeRes != null) {
                    builder.setNegativeButton(negativeRes) { _, _ -> onNegativeOrCancel() }
                }
                val dialog = builder.create()
                dialogRef.set(dialog)
                // show 前再查一次存活，避免 BadTokenException / 窗口泄漏。
                if (aliveActivity() == null || !cont.isActive) {
                    onNegativeOrCancel()
                    return@runOnMainDispatcher
                }
                dialog.show()
                applyThemeColors(activity, dialog)
            } catch (e: Exception) {
                // BadTokenException 等：当作用户拒绝，绝不让挂起永不 resume。
                onNegativeOrCancel()
            }
        }
    }

    /**
     * dialog 尽量跟随澄流主题：Activity 的 XML 主题是启动主题（Theme.Start），
     * Material dialog 默认浅色，与深色界面割裂；这里按当前 ClTheme token
     * 给窗口底、标题、正文和按钮染色。失败不影响 dialog 本身。
     */
    private fun applyThemeColors(activity: ChengliuActivity, dialog: AlertDialog) {
        runCatching {
            val t = ClTheme.tokens(activity, ClTheme.load(activity))
            dialog.window?.setBackgroundDrawable(ColorDrawable(t.sheet))
            dialog.findViewById<TextView>(
                com.google.android.material.R.id.alertTitle
            )?.setTextColor(t.text)
            dialog.findViewById<TextView>(android.R.id.message)?.setTextColor(t.textSub)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(t.accent)
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(t.textSub)
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setTextColor(t.textSub)
        }
    }

    override suspend fun onUpdateSuccess(
        group: ProxyGroup,
        changed: Int,
        added: List<String>,
        updated: Map<String, String>,
        deleted: List<String>,
        duplicate: List<String>,
        byUser: Boolean
    ) {
        if (changed == 0 && duplicate.isEmpty()) {
            if (byUser) toast(
                aliveActivity()?.getString(R.string.group_no_difference, group.displayName())
            )
            return
        }

        val activity = aliveActivity() ?: return
        toast(activity.getString(R.string.group_updated, group.name, changed))

        var status = ""
        if (added.isNotEmpty()) {
            status += activity.getString(
                R.string.group_added, added.joinToString("\n", postfix = "\n\n")
            )
        }
        if (updated.isNotEmpty()) {
            status += activity.getString(
                R.string.group_changed,
                updated.map { it }.joinToString("\n", postfix = "\n\n") {
                    if (it.key == it.value) it.key else "${it.key} => ${it.value}"
                }
            )
        }
        if (deleted.isNotEmpty()) {
            status += activity.getString(
                R.string.group_deleted, deleted.joinToString("\n", postfix = "\n\n")
            )
        }
        if (duplicate.isNotEmpty()) {
            status += activity.getString(
                R.string.group_duplicate, duplicate.joinToString("\n", postfix = "\n\n")
            )
        }

        onMainDispatcher {
            delay(1000L)
            // 延迟期间 Activity 可能已销毁，弹之前再查存活。
            val act = aliveActivity() ?: return@onMainDispatcher
            try {
                val dialog = MaterialAlertDialogBuilder(act)
                    .setTitle(act.getString(R.string.group_diff, group.displayName()))
                    .setMessage(status.trim())
                    .setPositiveButton(android.R.string.ok, null)
                    .create()
                if (aliveActivity() == null) return@onMainDispatcher
                dialog.show()
                applyThemeColors(act, dialog)
            } catch (e: Exception) {
                // Activity 已死等情况下静默放弃，更新本身已经完成。
            }
        }
    }

    override suspend fun onUpdateFailure(group: ProxyGroup, message: String) {
        toast(message)
    }

    /** 主线程 + 存活守卫的 toast；Activity 已死或文案为空时静默放弃。 */
    private fun toast(message: String?) {
        if (message.isNullOrEmpty()) return
        runOnMainDispatcher {
            aliveActivity()?.snackbar(message)
        }
    }

    companion object {
        /** confirm/alert 无人应答的兜底超时：超时按拒绝（confirm）/关闭（alert）处理。 */
        private const val CONFIRM_TIMEOUT_MS = 5 * 60 * 1000L
    }
}
