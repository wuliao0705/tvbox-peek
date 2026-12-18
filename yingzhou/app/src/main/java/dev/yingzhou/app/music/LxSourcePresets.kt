package dev.yingzhou.app.music

// 作者：无聊
// 洛雪音源可选预置（2026-12-16 整理自 https://awaw.cc/post/lx-music-source）。
// 只保存公开链接、不内置脚本本体；用户点选后才下载导入，可用性以上游每日检测与真机导入为准。
// 每种音源两个链接：GitHub 原始链接 + gh-proxy 加速链接；加速失效时可换备用加速域名重试。
// 10 条复核（2026-12-19）：17 条原始链接逐个探活均 206 可达，无证据删除任何一条；
// 推荐序把有实测取链记录的排前（星澜/长青/幻音/星海），其余标注未实测播放，
// 导入后用音源卡「检测」+播放健康统计判可用，不再写死状态。

object LxSourcePresets {
    data class Preset(val name: String, val slug: String, val note: String) {
        val rawUrl: String
            get() = "https://raw.githubusercontent.com/pdone/lx-music-source/main/$slug/latest.js"
        val mirrorUrl: String
            get() = "https://gh-proxy.org/raw.githubusercontent.com/pdone/lx-music-source/main/$slug/latest.js"

        /** 导入候选顺序：原始 -> 默认加速 -> 备用加速域名（页面列出的其他加速站点）。 */
        fun candidates(preferMirror: Boolean = false): List<String> {
            val mirrors = FALLBACK_MIRRORS.map { prefix ->
                prefix + "raw.githubusercontent.com/pdone/lx-music-source/main/$slug/latest.js"
            }
            return if (preferMirror) listOf(mirrorUrl) + mirrors + rawUrl
            else listOf(rawUrl, mirrorUrl) + mirrors
        }
    }

    const val SOURCE_PAGE = "https://awaw.cc/post/lx-music-source"

    val FALLBACK_MIRRORS: List<String> = listOf(
        "https://gh.llkk.cc/",
        "https://github.moeyy.xyz/",
        "https://ghproxy.cn/",
        "https://gh.api.99988866.xyz/",
        "https://ghp.ci/",
        "https://ghproxy.net/",
    )

    val ALL: List<Preset> = listOf(
        Preset("XingLan 星澜", "xinglan", "推荐 · 星澜聚合音源 by 星澜团队"),
        Preset("ChangQing 长青", "changqing", "推荐 · 长青SVIP音源 · 实测取到直链"),
        Preset("HuanYin 幻音", "huanyin", "推荐 · 幻音音源 · 实测取到直链"),
        Preset("XingHai 星海", "xinghai", "推荐 · 星海音乐源 · 2026-12-16 实测取流通（206 audio/mpeg）"),
        Preset("Fish", "fish", "fish_music by 大鱼吃小鱼 · 未实测播放"),
        Preset("HelloWorld", "helloworld", "by hello world · 未实测播放"),
        Preset("FeiChangDao 非常刀", "feichangdao", "非常刀 by 群主要进去 · 未实测播放"),
        Preset("Flower", "flower", "pdone/lx-music-source 收录 · 未实测播放"),
        Preset("Grass", "grass", "pdone/lx-music-source 收录 · 未实测播放"),
        Preset("Huibq", "huibq", "Huibq/keep-alive · 未实测播放"),
        Preset("HYW", "hyw", "HYWmusic 公益版 · 未实测播放"),
        Preset("JieXiang", "jiexiang", "JieXiang · 未实测播放"),
        Preset("JuheApi 聚合", "juhe", "聚合 API 音源 · 未实测播放"),
        Preset("QDY", "qdy", "pdone/lx-music-source 收录 · 未实测播放"),
        Preset("QingLiang 轻量", "qingliang", "轻量音源（四平台多源并行）by 本地定制 · 未实测播放"),
        Preset("SuYin 溯音", "suyin", "溯音音源 by 竹佀 · 未实测播放"),
        Preset("YuNingXi 玉宁熙", "yuningxi", "lx-玉宁熙-Pro by ynx · 未实测播放"),
    )

    fun valid(): List<Preset> = ALL.filter { preset ->
        preset.slug.isNotBlank() && preset.candidates().all {
            it.startsWith("https://") && it.endsWith("/latest.js")
        }
    }
}
