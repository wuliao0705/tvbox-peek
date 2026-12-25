package dev.yingzhou.app.ui.player

import android.content.Context
import android.content.Intent
import android.widget.Toast

// 作者：无聊
/**
 * 分享影片（详情/播放一式二式共用同一真路径）：带映舟口令 +
 * yingzhou:// 深链，整段过脱敏（备注混入带 token 链接会被剥离）；
 * 对方复制整段到快捷导入粘贴即可按片名找片。无可分享应用时
 * 明说，不摆假键不静默失败。
 */
internal fun shareTitle(
    context: Context,
    title: String,
    remarks: String,
    typeName: String,
) {
    val name = title.trim()
    if (name.isBlank()) {
        Toast.makeText(context, "片名为空，无法分享", Toast.LENGTH_SHORT).show()
        return
    }
    val text = dev.yingzhou.app.convenience.ShareSanitizer
        .titleShareText(name, remarks, typeName).text
    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, name)
        .putExtra(Intent.EXTRA_TEXT, text)
    runCatching {
        context.startActivity(Intent.createChooser(send, "分享影片"))
    }.onFailure {
        Toast.makeText(context, "没找到能分享的应用", Toast.LENGTH_SHORT).show()
    }
}
