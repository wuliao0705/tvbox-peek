package dev.yingzhou.app.reader.legado

import com.google.gson.JsonObject
import com.google.gson.JsonParser

// 作者：无聊
// 288 书源兼容矩阵的诊断标注：导入/详情时把结构性缺口说在前面，
// 避免用户把"源本身要登录/要网页验证/只有搜索"误判成 App 坏了。
// 纯函数，只读定义 JSON，不执行源内 JS、不联网。

object SourceMatrixDiagnostics {

    private fun JsonObject.text(name: String): String =
        get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString.orEmpty()

    private fun JsonObject.ruleField(rule: String, field: String): String =
        (get(rule)?.takeIf { it.isJsonObject }?.asJsonObject)?.text(field).orEmpty()

    /** 返回诊断标签列表；空列表表示结构上基础兼容。 */
    fun diagnose(definitionJson: String): List<String> {
        val obj = runCatching { JsonParser.parseString(definitionJson).asJsonObject }
            .getOrNull() ?: return listOf("书源定义无法解析")
        val out = ArrayList<String>()
        val type = ReadingMediaTypes.sourceType(obj.get("bookSourceType")) ?: ""
        val name = obj.text("bookSourceName")

        if (type == "3") out += "下载源 · 文件阅读尚未适配"
        if (AggregateSourceRules.looksAggregate(name, definitionJson))
            out += "聚合源 · 按条目/章节动态判定类型，混合列表分组展示"

        val exploreUrl = obj.text("exploreUrl")
        when {
            exploreUrl.isBlank() -> out += "无发现页 · 只能搜索"
            obj.ruleField("ruleExplore", "bookList").isBlank() ->
                out += "发现页借用搜索规则解析"
        }
        if (obj.text("searchUrl").isBlank()) out += "无搜索规则"
        val hasInfo = obj.get("ruleBookInfo")?.takeIf { it.isJsonObject }?.asJsonObject
            ?.entrySet()?.any { it.value.isJsonPrimitive && it.value.asString.isNotBlank() } == true
        if (!hasInfo) out += "无详情规则 · 以列表条目充当详情"
        else if (obj.ruleField("ruleBookInfo", "tocUrl").isBlank())
            out += "目录即详情页"
        if (obj.ruleField("ruleToc", "chapterList").isNotBlank() &&
            obj.ruleField("ruleToc", "chapterUrl").isBlank())
            out += "单章/整页型目录"
        if (type == "1" && obj.ruleField("ruleContent", "content").isBlank())
            out += "音频目录直链播放（无正文规则）"
        if (obj.ruleField("ruleContent", "sourceRegex").isNotBlank())
            out += "媒体直链靠页面正则提取"

        val hasLogin = listOf("loginUrl", "loginUi", "loginCheckJs")
            .any { obj.text(it).isNotBlank() }
        // 有登录配置不等于必须登录（互审）：措辞保留余地，实际拦截时再引导。
        if (hasLogin) out += "配置了登录 · 部分内容可能需要登录"
        if (Regex("startBrowserAwait|webView\\s*\\(").containsMatchIn(definitionJson))
            out += "含网页验证 · 可能需在浏览器完成验证"
        val dynamicHeader = obj.text("header").let { it.contains("@js:") || it.contains("<js>") }
        val dynamicLoginUi = obj.text("loginUi").let { it.contains("@js:") || it.contains("<js>") }
        if (dynamicHeader) out += "请求头由 JS 动态生成"
        if (dynamicLoginUi) out += "登录表单由 JS 动态生成"
        // 环境探针故意不提供：源按安卓分支运行，避免被误判为 iOS/轻阅读/阅读Σ。
        if (Regex("""java\.(deviceID|qread|getAppVariant|readBookConfig)\b""")
                .containsMatchIn(definitionJson))
            out += "含环境探针 · 按安卓阅读分支运行"
        if (Regex("""@XPath:|^\s*//""", RegexOption.MULTILINE).containsMatchIn(definitionJson))
            out += "含 XPath 规则 · 仅常用子集"
        if ("%%" in definitionJson || "children." in definitionJson)
            out += "含交错/子元素选择器 · 部分兼容"
        return out
    }
}
