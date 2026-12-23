package dev.yingzhou.app.plugin

import org.json.JSONArray
import org.json.JSONObject

// 作者：无聊
// 优化25 示例插件：阅读功能型插件，验证 导入→权限确认→启用→插槽出现→停用消失 全链路。
// 只声明 storage 权限（无网络），open()/action() 返回页面描述 JSON，宿主原生渲染。
// 路5：四宿主位全声明（底栏/首页卡/设置项/播放功能区），action 演示页面内交互。
// 玩功能扩展示例（单插槽、最小权限）：玩功能不内置堆、靠插件扩展长出来——
// 观影挑战卡只挂 player_action、随机选片只挂 home_card，证明插件可只扩展
// 一个宿主位、不带区块也不污染其它位置；两者声明 minAppVersion=0.16.38，
// 低版本宿主按版本协商拒装并说明。可安装单 JSON 同步导出在
// examples/plugins/，与本文件同 id/同插槽/同脚本口径。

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
            .put("capabilities", JSONArray(listOf("open", "action", "shelf", "on_event")))
            .put("permissions", JSONArray(listOf("storage", "inter_plugin")))
            // 优化34：声明阅读区块，启用后底栏动态多一个「阅读」区块入口。
            .put("zone", JSONObject().put("id", "yz-reading").put("title", "阅读")
                .put("icon", "book").put("order", 50))
            // 扩展点：共享阅读进度 + 发布/订阅事件，与玩功能插件互通。
            .put("sharedKeys", JSONArray(listOf("reading.progress")))
            .put("publishes", JSONArray(listOf("reading.opened")))
            .put("subscribes", JSONArray(listOf("play.score")))
            .put("slots", JSONArray(listOf(
                JSONObject().put("slot", "bottom_bar").put("title", "阅读")
                    .put("icon", "book").put("order", 50),
                JSONObject().put("slot", "home_card").put("title", "继续阅读")
                    .put("icon", "book").put("order", 50),
                JSONObject().put("slot", "settings").put("title", "阅读插件")
                    .put("icon", "book").put("order", 50),
                JSONObject().put("slot", "player_action").put("title", "阅读伴侣")
                    .put("icon", "book").put("order", 50),
                JSONObject().put("slot", "home_shelf").put("title", "继续阅读货架")
                    .put("icon", "book").put("order", 50),
                JSONObject().put("slot", "detail_action").put("title", "找原著")
                    .put("icon", "book").put("order", 50),
            )))
        val script = """
            function page(count, note) {
              return JSON.stringify({
                title: "示例阅读",
                body: "这是插件返回的页面描述，宿主原生渲染。第 " + count + " 次打开。" + note,
                items: [
                  { title: "示例书目", subtitle: "插件条目由宿主原生排版", badge: "在读" },
                  { title: "停用插件后入口消失", subtitle: "底栏/首页/设置/播放功能区同步" }
                ],
                actions: [
                  { id: "shelf", label: "打开书架", primary: true },
                  { id: "again", label: "再打开一次" }
                ]
              });
            }
            function open(argsJson) {
              var args = JSON.parse(argsJson || "{}");
              var count = parseInt(yz.storage.get("openCount") || "0", 10) + 1;
              yz.storage.set("openCount", String(count));
              yz.shared.set("reading.progress", String(count));
              yz.events.publish("reading.opened", { count: count, slot: args.slot || "" });
              var note = args.context && args.context.title
                ? "（详情条目：" + args.context.title + "）" : "";
              return page(count, note);
            }
            function shelf(argsJson) {
              return JSON.stringify({ items: [
                { id: "demo-book-1", title: "示例书目", subtitle: "插件货架条目", badge: "在读" },
                { id: "demo-book-2", title: "停用即消失", subtitle: "货架随启停增删" }
              ]});
            }
            function on_event(argsJson) {
              var args = JSON.parse(argsJson || "{}");
              yz.storage.set("lastPlayScore",
                String((args.payload && args.payload.score) || ""));
              return JSON.stringify({ ok: true });
            }
            function action(argsJson) {
              var args = JSON.parse(argsJson || "{}");
              var count = parseInt(yz.storage.get("openCount") || "0", 10);
              if (args.action === "again") {
                count += 1;
                yz.storage.set("openCount", String(count));
                return page(count, "（由 action 刷新）");
              }
              return page(count, "书架动作已收到（示例插件不接真书架）。");
            }
        """.trimIndent()
        return JSONObject().put("manifest", manifest).put("script", script).toString()
    }

    /** 单插槽玩功能示例的清单骨架：tool 型、open+action、只声明 storage。 */
    private fun extensionDemoJson(
        id: String, name: String, description: String,
        slot: String, slotTitle: String, icon: String, script: String,
    ): String {
        val manifest = JSONObject()
            .put("schema", 1)
            .put("id", id)
            .put("name", name)
            .put("version", "1.0.0").put("versionCode", 1)
            .put("author", "映舟")
            .put("type", "tool")
            .put("description", description)
            // 版本协商示例：低于 0.16.38 的宿主拒装并明示所需版本。
            .put("minAppVersion", "0.16.38")
            .put("entry", "main.js")
            .put("capabilities", JSONArray(listOf("open", "action", "shelf", "on_event")))
            .put("permissions", JSONArray(listOf("storage", "inter_plugin")))
            // 扩展点：共享阅读进度 + 发布/订阅事件，与玩功能插件互通。
            .put("sharedKeys", JSONArray(listOf("reading.progress")))
            .put("publishes", JSONArray(listOf("reading.opened")))
            .put("subscribes", JSONArray(listOf("play.score")))
            .put("slots", JSONArray(listOf(
                JSONObject().put("slot", slot).put("title", slotTitle)
                    .put("icon", icon).put("order", 50),
            )))
        return JSONObject().put("manifest", manifest).put("script", script).toString()
    }

    /**
     * 示例·观影挑战卡（玩功能）：只扩展播放动作（player_action）。
     * 启用后播放功能区多一行「观影挑战」，点开弹层不打断播放；
     * 抽卡/完成计分存插件私有 KV，停用入口消失数据保留、卸载删除。
     * 宿主 open() 只传 slot、不传片名/进度，示例不编造播放上下文。
     */
    fun watchChallengeDemoJson(): String = extensionDemoJson(
        id = "com.yingzhou.demo.watch_challenge",
        name = "示例·观影挑战卡",
        description = "玩功能插件：播放功能区抽观影挑战卡计分，停用即消失。",
        slot = "player_action", slotTitle = "观影挑战", icon = "favorite",
        script = """
            var CARDS = [
              "猜中下一句台词", "找出一个穿帮镜头", "认出一位客串演员",
              "猜中本集结尾反转", "听出背景音乐的乐器", "数清主角换了几套衣服",
              "预判下一个出场的人物", "记住一句最喜欢的台词"
            ];
            function num(key) { return parseInt(yz.storage.get(key) || "0", 10) || 0; }
            function page(note) {
              var card = yz.storage.get("card") || "";
              var score = num("score"), draws = num("draws");
              var items = card ? [{ title: card, subtitle: "做到就点完成计分",
                badge: "挑战中" }] : [{ title: "还没抽卡",
                subtitle: "点下方按钮抽一张观影挑战" }];
              items.push({ title: "战绩", subtitle: "已抽 " + draws +
                " 张 · 完成 " + score + " 张", badge: score + " 分" });
              return JSON.stringify({
                title: "观影挑战卡",
                body: "玩功能靠插件扩展长出来，不内置堆。宿主只传插槽名、" +
                  "不传片名与进度，计分存插件私有存储，停用入口消失、数据保留。" + note,
                items: items,
                actions: [
                  { id: "draw", label: "抽一张挑战卡", primary: true },
                  { id: "done", label: "完成了，计分" },
                  { id: "reset", label: "重置战绩" }
                ]
              });
            }
            function open(argsJson) { return page(""); }
            function action(argsJson) {
              var args = JSON.parse(argsJson || "{}");
              if (args.action === "draw") {
                var card = CARDS[Math.floor(Math.random() * CARDS.length)];
                yz.storage.set("card", card);
                yz.storage.set("draws", String(num("draws") + 1));
                return page("（抽到了）");
              }
              if (args.action === "done") {
                if (!yz.storage.get("card")) return page("（先抽卡再计分）");
                yz.storage.set("card", "");
                yz.storage.set("score", String(num("score") + 1));
                return page("（计分成功）");
              }
              if (args.action === "reset") {
                yz.storage.set("card", ""); yz.storage.set("score", "0");
                yz.storage.set("draws", "0");
                return page("（战绩已重置）");
              }
              return page("");
            }
        """.trimIndent(),
    )

    /**
     * 示例·今晚看什么（玩功能）：只扩展首页货架（home_card）。
     * 随机选片做成插件而非内置：启用后首页横滑卡多一张「今晚看什么」，
     * 点开从候选池随机选一部；候选/历史存插件私有 KV，
     * 停用卡片消失数据保留、卸载删除。候选是明确标注的示例数据，
     * 真实插件可换成自己的片单或声明 network 拉公开榜单。
     */
    fun randomPickDemoJson(): String = extensionDemoJson(
        id = "com.yingzhou.demo.random_pick",
        name = "示例·今晚看什么",
        description = "玩功能插件：首页货架随机选片，治选择困难，停用即消失。",
        slot = "home_card", slotTitle = "今晚看什么", icon = "carousel",
        script = """
            var POOL = [
              "示例·山海来信（剧情）", "示例·夜班便利店（喜剧）",
              "示例·雾桥侦探（悬疑）", "示例·夏日乐队（音乐）",
              "示例·星尘快递员（科幻）", "示例·老街茶馆（生活）",
              "示例·雪原列车（冒险）", "示例·纸飞机大赛（动画）"
            ];
            function history() {
              try { return JSON.parse(yz.storage.get("history") || "[]"); }
              catch (e) { return []; }
            }
            function page(note) {
              var pick = yz.storage.get("pick") || "";
              var hist = history();
              var items = pick ? [{ title: pick,
                subtitle: "随机选中的示例候选，不满意就再转一次", badge: "今晚看它" }]
                : [{ title: "还没选", subtitle: "点下方按钮随机选一部" }];
              items.push({ title: "候选池", subtitle: POOL.length +
                " 部示例候选 · 已选过 " + hist.length + " 次", badge: "货架" });
              return JSON.stringify({
                title: "今晚看什么",
                body: "随机选片是插件玩功能，不内置。候选为明确标注的示例数据，" +
                  "真实插件换自己的片单或声明 network 拉公开榜单；" +
                  "选择历史存插件私有存储，停用卡片消失、数据保留。" + note,
                items: items,
                actions: [
                  { id: "spin", label: "随机选一部", primary: true },
                  { id: "again", label: "不满意，再转一次" },
                  { id: "reset", label: "清空选择历史" }
                ]
              });
            }
            function spin() {
              var pick = POOL[Math.floor(Math.random() * POOL.length)];
              var hist = history(); hist.push(pick);
              if (hist.length > 20) hist = hist.slice(hist.length - 20);
              yz.storage.set("pick", pick);
              yz.storage.set("history", JSON.stringify(hist));
              return page("（选好了）");
            }
            function open(argsJson) { return page(""); }
            function action(argsJson) {
              var args = JSON.parse(argsJson || "{}");
              if (args.action === "spin" || args.action === "again") return spin();
              if (args.action === "reset") {
                yz.storage.set("pick", ""); yz.storage.set("history", "[]");
                return page("（历史已清空）");
              }
              return page("");
            }
        """.trimIndent(),
    )

    /**
     * 玩功能插件示例：玩法不内置堆，靠插件挂首页货架/播放动作/详情
     * 动作长出来；分数走共享数据、事件与阅读插件互通。仅示例包，
     * 不预装，用户在插件中心导入才出现，停用即消失。
     */
    fun playDemoJson(): String {
        val manifest = JSONObject()
            .put("schema", 1)
            .put("id", "com.yingzhou.demo.play")
            .put("name", "示例玩功能插件")
            .put("version", "1.0.0").put("versionCode", 1)
            .put("author", "映舟")
            .put("type", "tool")
            .put("description", "演示玩功能插件：挂首页货架与播放动作，分数共享、事件互通。")
            .put("entry", "main.js")
            .put("capabilities", JSONArray(listOf("open", "action", "shelf", "on_event")))
            .put("permissions", JSONArray(listOf("storage", "inter_plugin")))
            .put("sharedKeys", JSONArray(listOf("play.score", "reading.progress")))
            .put("publishes", JSONArray(listOf("play.score")))
            .put("subscribes", JSONArray(listOf("reading.opened")))
            .put("slots", JSONArray(listOf(
                JSONObject().put("slot", "home_shelf").put("title", "一起玩")
                    .put("icon", "plug").put("order", 60),
                JSONObject().put("slot", "player_action").put("title", "播放小游戏")
                    .put("icon", "plug").put("order", 60),
                JSONObject().put("slot", "detail_action").put("title", "猜剧情")
                    .put("icon", "plug").put("order", 60),
            )))
        val script = """
            function score() { return parseInt(yz.storage.get("score") || "0", 10); }
            function page(note) {
              return JSON.stringify({
                title: "一起玩",
                body: "当前分数 " + score() + "。" + note,
                items: [{ title: "点下方按钮得分", subtitle: "分数写入共享数据并发布事件" }],
                actions: [{ id: "hit", label: "得分 +1", primary: true }]
              });
            }
            function open(argsJson) {
              var args = JSON.parse(argsJson || "{}");
              var ctx = args.context || {};
              var note = ctx.title ? "（正在看：" + ctx.title + "）" : "";
              return page(note);
            }
            function action(argsJson) {
              var next = score() + 1;
              yz.storage.set("score", String(next));
              yz.shared.set("play.score", String(next));
              yz.events.publish("play.score", { score: next });
              return page("已得分。");
            }
            function shelf(argsJson) {
              return JSON.stringify({ items: [
                { id: "play-hit", title: "播放小游戏", subtitle: "当前分数 " + score(), badge: "玩法" },
                { id: "play-guess", title: "猜剧情", subtitle: "详情页也能挂玩法" }
              ]});
            }
            function on_event(argsJson) {
              var args = JSON.parse(argsJson || "{}");
              yz.storage.set("lastReading",
                String((args.payload && args.payload.count) || ""));
              return JSON.stringify({ ok: true });
            }
        """.trimIndent()
        return JSONObject().put("manifest", manifest).put("script", script).toString()
    }
}
