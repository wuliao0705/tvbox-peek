package dev.yingzhou.app.plugin

import org.json.JSONArray
import org.json.JSONObject

// 作者：无聊
// 优化25 示例插件：阅读功能型插件，验证 导入→权限确认→启用→插槽出现→停用消失 全链路。
// 只声明 storage 权限（无网络），open() 返回页面描述 JSON，宿主原生渲染。

object PluginExamples {
    fun readingDemoJson(): String {
        val manifest = JSONObject()
            .put("schema", 1)
            .put("id", "com.yingzhou.demo.reader")
            .put("name", "示例阅读插件")
            .put("version", "1.0.0").put("versionCode", 1)
            .put("author", "映舟")
            .put("type", "feature")
            .put("description", "演示自由插件：导入后底栏与首页出现阅读入口，停用即消失。")
            .put("entry", "main.js")
            .put("capabilities", JSONArray(listOf("open")))
            .put("permissions", JSONArray(listOf("storage")))
            .put("slots", JSONArray(listOf(
                JSONObject().put("slot", "bottom_bar").put("title", "阅读")
                    .put("icon", "book").put("order", 50),
                JSONObject().put("slot", "home_card").put("title", "继续阅读")
                    .put("icon", "book").put("order", 50),
            )))
        val script = """
            function open(argsJson) {
              var count = parseInt(yz.storage.get("openCount") || "0", 10) + 1;
              yz.storage.set("openCount", String(count));
              return JSON.stringify({
                title: "示例阅读",
                body: "这是插件返回的页面描述，宿主原生渲染。第 " + count + " 次打开。",
                actions: [{ id: "shelf", label: "打开书架" }]
              });
            }
        """.trimIndent()
        return JSONObject().put("manifest", manifest).put("script", script).toString()
    }
}
