package io.nekohasekai.sagernet.ui

import androidx.annotation.ColorRes
import androidx.annotation.StringRes
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.assistant.AssistantLink
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** 助手界面层共用小工具：连接状态映射与时间格式化。 */
internal object AssistantUi {

    class ConnectionUi(
        @StringRes val textRes: Int,
        @ColorRes val colorRes: Int,
    )

    fun connectionUi(state: AssistantLink.ConnectionState, paired: Boolean): ConnectionUi {
        if (!paired || state == AssistantLink.ConnectionState.UNPAIRED) {
            return ConnectionUi(
                R.string.assistant_connection_unpaired,
                R.color.material_red_500,
            )
        }
        return when (state) {
            AssistantLink.ConnectionState.CONNECTED -> ConnectionUi(
                R.string.assistant_connection_connected,
                R.color.material_green_500,
            )
            AssistantLink.ConnectionState.CONNECTING,
            AssistantLink.ConnectionState.RECONNECTING -> ConnectionUi(
                R.string.assistant_connection_connecting,
                R.color.material_amber_700,
            )
            AssistantLink.ConnectionState.DISCONNECTED -> ConnectionUi(
                R.string.assistant_connection_disconnected,
                R.color.material_red_500,
            )
            AssistantLink.ConnectionState.UNPAIRED -> ConnectionUi(
                R.string.assistant_connection_unpaired,
                R.color.material_red_500,
            )
        }
    }

    fun formatTime(ts: Long): String {
        if (ts <= 0) return ""
        val date = Date(ts)
        val now = Calendar.getInstance()
        val then = Calendar.getInstance().apply { time = date }
        val sameDay = now.get(Calendar.YEAR) == then.get(Calendar.YEAR) &&
            now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR)
        val pattern = if (sameDay) "HH:mm" else "MM-dd HH:mm"
        return SimpleDateFormat(pattern, Locale.getDefault()).format(date)
    }
}
