package dev.yingzhou.app.reader.legado

import dev.yingzhou.app.data.ContentKind

// 作者：无聊
// 书源兼容矩阵：小说/漫画/视频/音频判定顺序、登录形态识别、失效恢复动作。
// 判定原则：章节实际内容 > 声明类型 > 书源类型标签；标签从不决定已解析章节。

enum class LoginForm { NONE, LOGIN_UI, LOGIN_URL, COOKIE, TOKEN_LOCALSTORAGE, MIXED }

object SourceCompatRules {
    /**
     * 媒体类型判定顺序：
     * 1) 章节 URL/内容形态（novel://、pics://、扩展名、mime）最可信；
     * 2) 章节声明 contentType；
     * 3) 书源 bookSourceType 标签兜底（0文字1音频2图片4视频）。
     */
    fun mediaKind(
        chapterUrl: String,
        declaredContentType: String = "",
        bookSourceType: String = "",
    ): ContentKind {
        ReadingMediaTypes.urlKind(chapterUrl)?.let { return it }
        ReadingMediaTypes.declaredKind(declaredContentType)?.let { return it }
        return when (bookSourceType.trim()) {
            "1", "4" -> ContentKind.VIDEO   // 音频/视频都走播放器
            "2" -> ContentKind.IMAGES
            else -> ContentKind.TEXT
        }
    }

    /** 是否走播放器（视频/音频）而非阅读器。 */
    fun playsInPlayer(kind: ContentKind): Boolean = kind == ContentKind.VIDEO

    /**
     * 登录形态识别：loginUi（表单控件）/ loginUrl（网页登录）/
     * Cookie 注入 / localStorage token（爱丽丝类）可并存。
     * 恢复动作：AUTH 失效时按形态引导，token 类必须同源捕获不能只存 Cookie。
     */
    fun loginForm(
        hasLoginUi: Boolean,
        hasLoginUrl: Boolean,
        usesCookie: Boolean,
        usesLocalStorageToken: Boolean,
    ): LoginForm {
        val forms = listOf(hasLoginUi, hasLoginUrl, usesCookie, usesLocalStorageToken).count { it }
        return when {
            forms == 0 -> LoginForm.NONE
            forms > 1 -> LoginForm.MIXED
            hasLoginUi -> LoginForm.LOGIN_UI
            hasLoginUrl -> LoginForm.LOGIN_URL
            usesLocalStorageToken -> LoginForm.TOKEN_LOCALSTORAGE
            else -> LoginForm.COOKIE
        }
    }

    fun loginRecoveryAdvice(form: LoginForm): String = when (form) {
        LoginForm.NONE -> "此书源未声明登录，换书源或稍后再试"
        LoginForm.LOGIN_UI -> "在登录表单重新登录后重试本章"
        LoginForm.LOGIN_URL -> "打开登录页完成登录，回到阅读自动续上"
        LoginForm.COOKIE -> "Cookie 可能已过期，重新登录刷新"
        LoginForm.TOKEN_LOCALSTORAGE -> "登录 token 已失效，同源重新登录捕获"
        LoginForm.MIXED -> "重新登录刷新 Cookie 与 token 后重试"
    }

    /** 发现页空/错时动作顺序：登录优先于重试，搜索兜底，换源最后。 */
    fun discoveryActions(
        error: String,
        hasLogin: Boolean,
        searchable: Boolean,
        hasCategories: Boolean,
    ): List<DiscoveryAction> {
        val facts = DiscoveryFacts(
            menuCount = if (hasCategories) 1 else 0,
            menuUrlCount = if (hasCategories) 1 else 0,
            hasLogin = hasLogin, searchable = searchable, menuError = error,
        )
        return DiscoveryVisibilityRules.diagnose(facts).actions
    }
}
