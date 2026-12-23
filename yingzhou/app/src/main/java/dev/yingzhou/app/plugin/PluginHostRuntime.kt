package dev.yingzhou.app.plugin

import org.json.JSONObject
import org.mozilla.javascript.BaseFunction
import org.mozilla.javascript.Context
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject

// 作者：无聊
// 宿主能力 API v2 的 JS 面：yz.host/playback/library/download/notify/
// theme/reading。方法统一收 JSON 字符串（或裸字符串/数字简写）、回
// JSON 字符串，与 capability 入参契约一致；每次调用先过版本+权限
// 门控（PluginHostApi.requireGranted），再交宿主服务执行。未注入
// 服务（试运行/后台）时明示不可用，插件可用 yz.host.supports 降级。

object PluginHostRuntime {

    /** 把 v2 宿主对象挂到 yz 上；v1 的 httpGet/storage/log/settings 不动。 */
    fun install(
        cx: Context,
        scope: Scriptable,
        yz: Scriptable,
        plugin: InstalledPlugin,
        host: PluginHostServices?,
        appVersion: String,
    ) {
        val manifest = plugin.manifest
        val negotiation = PluginHostApi.negotiate(manifest)

        fun fn(block: (Array<out Any?>) -> Any): BaseFunction =
            object : BaseFunction() {
                override fun call(c: Context, s: Scriptable,
                    thisObj: Scriptable, args: Array<out Any?>): Any = block(args)
            }

        fun argsObject(args: Array<out Any?>, plainKey: String = ""): JSONObject {
            val raw = args.getOrNull(0) ?: return JSONObject()
            if (raw is Number) return JSONObject().put(
                plainKey.ifBlank { "value" }, raw)
            val text = Context.toString(raw).trim()
            if (text.isBlank()) return JSONObject()
            return runCatching { JSONObject(text) }.getOrElse {
                JSONObject().put(plainKey.ifBlank { "value" }, text)
            }
        }

        fun execute(capability: String, args: JSONObject): String {
            PluginHostApi.requireGranted(manifest, capability)
            val services = host ?: throw IllegalStateException(
                "当前入口未提供宿主服务（试运行/后台调用），$capability 不可用；" +
                    "请在插件页面内使用，或用 yz.host.supports 走降级路")
            return services.execute(plugin, capability, args).toString()
        }

        fun obj(name: String, methods: Map<String, (Array<out Any?>) -> Any>) {
            val target = cx.newObject(scope)
            methods.forEach { (method, block) ->
                ScriptableObject.putProperty(target, method, fn(block))
            }
            ScriptableObject.putProperty(yz, name, target)
        }

        // yz.host：协商查询，无需权限、试运行也可用（降级决策依据）。
        val hostObj = cx.newObject(scope)
        ScriptableObject.putProperty(hostObj, "apiVersion", PluginHostApi.VERSION)
        ScriptableObject.putProperty(hostObj, "negotiatedVersion",
            negotiation.effectiveVersion)
        ScriptableObject.putProperty(hostObj, "info", fn {
            PluginHostApi.infoJson(manifest, appVersion).toString()
        })
        ScriptableObject.putProperty(hostObj, "supports", fn { args ->
            negotiation.supports(Context.toString(args.getOrNull(0)).trim())
        })
        ScriptableObject.putProperty(yz, "host", hostObj)

        obj("playback", mapOf(
            "playUrl" to { args: Array<out Any?> ->
                execute("playback.playUrl", argsObject(args, "url")) },
            "openDetail" to { args: Array<out Any?> ->
                execute("playback.openDetail", argsObject(args)) },
            "openSearch" to { args: Array<out Any?> ->
                execute("playback.openSearch", argsObject(args, "keyword")) },
            "continuePlay" to { _: Array<out Any?> ->
                execute("playback.continue", JSONObject()) },
        ))
        obj("library", mapOf(
            "favorites" to { args: Array<out Any?> ->
                execute("library.favorites", argsObject(args, "limit")) },
            "history" to { args: Array<out Any?> ->
                execute("library.history", argsObject(args, "limit")) },
            // 推荐池：收藏+历史合并去重，玩功能插件的候选来源。
            "pool" to { args: Array<out Any?> ->
                execute("library.pool", argsObject(args, "limit")) },
            "isFavorite" to { args: Array<out Any?> ->
                execute("library.write",
                    argsObject(args).put("op", "isFavorite")) },
            "setFavorite" to { args: Array<out Any?> ->
                execute("library.write",
                    argsObject(args).put("op", "setFavorite")) },
            "removeHistory" to { args: Array<out Any?> ->
                execute("library.write",
                    argsObject(args).put("op", "removeHistory")) },
            "openFavorites" to { _: Array<out Any?> ->
                execute("library.open", JSONObject().put("tab", "favorites")) },
            "openHistory" to { _: Array<out Any?> ->
                execute("library.open", JSONObject().put("tab", "history")) },
        ))
        obj("download", mapOf(
            "enqueue" to { args: Array<out Any?> ->
                execute("download.enqueue", argsObject(args, "url")) },
            "status" to { args: Array<out Any?> ->
                execute("download.status", argsObject(args, "id")) },
        ))
        obj("notify", mapOf(
            "send" to { args: Array<out Any?> ->
                execute("notify.send", argsObject(args, "body")) },
        ))
        obj("theme", mapOf(
            "info" to { _: Array<out Any?> ->
                execute("theme.read", JSONObject()) },
            "set" to { args: Array<out Any?> ->
                execute("theme.write", argsObject(args)) },
        ))
        obj("reading", mapOf(
            "open" to { _: Array<out Any?> ->
                execute("reading.open", JSONObject()) },
        ))
    }

    /**
     * Python 效果回放：桥收集的 hostEffects 逐项过门控后交服务执行。
     * 任一失败聚合抛出（调用方明示），不静默吞；已执行的先行生效。
     */
    fun replayEffects(
        plugin: InstalledPlugin,
        host: PluginHostServices?,
        effects: List<Pair<String, JSONObject>>,
    ) {
        if (effects.isEmpty()) return
        val failures = mutableListOf<String>()
        effects.forEach { (capability, args) ->
            runCatching {
                PluginHostApi.requireGranted(plugin.manifest, capability)
                val services = host ?: throw IllegalStateException(
                    "当前入口未提供宿主服务，$capability 不可用")
                services.execute(plugin, capability, args)
            }.onFailure { failures += "$capability：${it.message}" }
        }
        if (failures.isNotEmpty()) throw IllegalStateException(
            "宿主能力执行失败：${failures.joinToString("；")}")
    }
}
