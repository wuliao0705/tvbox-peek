package dev.yingzhou.app.player

import java.time.LocalDate

/** 弹幕 API 公共实例预置与自部署教程。公共实例可能失效，使用前请探活。 */
object DanmakuPresets {
    data class Preset(
        val name: String,
        val url: String,
        val token: String = "",
        val validUntil: String = "",
        val note: String = "",
    ) {
        val base: String get() = url
    }

    const val GITHUB_REPO = "https://github.com/huangxd-/danmu_api"
    const val DOCKER_CMD =
        "docker run -d --name danmu-api -p 9321:9321 --restart unless-stopped logvar/danmu-api:latest"

    val TUTORIAL: List<Pair<String, String>> = listOf(
        "怎么选" to "先选一个公共实例并点探活；能返回结果再保存。公共实例随时可能失效或限流，长期使用建议自部署。",
        "自部署（Docker）" to "在一台有 Docker 的机器上执行下方复制的 Docker 命令，部署后把服务地址（http://你的IP:9321）填到上方保存。",
        "一键部署" to "danmu_api 支持 Vercel / Cloudflare / Netlify / EdgeOne 一键部署，打开下方 GitHub 仓库按说明操作，部署后把地址填到上方保存。",
        "TOKEN" to "自部署时如设置了访问 TOKEN，保存地址时一并填写；公共实例一般留空或使用其说明中的 TOKEN。",
    )

    val ALL: List<Preset> = listOf(
        Preset("公共实例 api.danmu.icu", "https://api.danmu.icu", note = "公共实例，使用前探活"),
        Preset("本机自部署", "http://127.0.0.1:9321", note = "Docker 自部署默认端口 9321"),
    )

    fun valid(today: LocalDate = LocalDate.now()): List<Preset> =
        ALL.filter { it.validUntil.isBlank() || !LocalDate.parse(it.validUntil).isBefore(today) }
}
