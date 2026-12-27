package dev.yingzhou.app.reader

/**
 * 阅读偏好过滤纯逻辑。
 * 思路参考 samuelclay/NewsBlur（MIT，智能过滤/训练分类），只借鉴概念，不复制代码。
 * 只判定优先级，不删除文章、不改变已读状态。
 */
object StoryPreferenceEvaluator {
    enum class Verdict { PROTECTED, BOOSTED, NEUTRAL, DEMOTED }
    data class Story(val id: String, val feedId: String, val author: String?,
                     val tags: List<String>, val title: String,
                     val pinned: Boolean = false, val unread: Boolean = true)
    data class Rules(val likedFeeds: Set<String> = emptySet(),
                     val dislikedFeeds: Set<String> = emptySet(),
                     val likedAuthors: Set<String> = emptySet(),
                     val dislikedAuthors: Set<String> = emptySet(),
                     val likedTags: Set<String> = emptySet(),
                     val dislikedTags: Set<String> = emptySet(),
                     val mutedKeywords: List<String> = emptyList())
    data class Result(val storyId: String, val verdict: Verdict, val reasons: List<String>)

    private fun norm(v: String) = v.trim().lowercase()

    /** 规则：固定/未读保护优先于一切降权；喜欢与讨厌同现时保护不降权并记冲突；
     *  屏蔽词只降权不隐藏；空规则全中立。 */
    fun evaluate(story: Story, rules: Rules): Result {
        val reasons = mutableListOf<String>()
        var boost = false; var demote = false
        if (story.feedId in rules.likedFeeds) { boost = true; reasons += "liked_feed" }
        if (story.feedId in rules.dislikedFeeds) { demote = true; reasons += "disliked_feed" }
        story.author?.let { a ->
            if (rules.likedAuthors.any { norm(it) == norm(a) }) { boost = true; reasons += "liked_author" }
            if (rules.dislikedAuthors.any { norm(it) == norm(a) }) { demote = true; reasons += "disliked_author" }
        }
        val tags = story.tags.map { norm(it) }.toSet()
        if (tags.any { it in rules.likedTags.map { t -> norm(t) }.toSet() }) { boost = true; reasons += "liked_tag" }
        if (tags.any { it in rules.dislikedTags.map { t -> norm(t) }.toSet() }) { demote = true; reasons += "disliked_tag" }
        if (rules.mutedKeywords.any { it.isNotBlank() && story.title.contains(it, ignoreCase = true) }) {
            demote = true; reasons += "muted_keyword"
        }
        return when {
            story.pinned -> Result(story.id, Verdict.PROTECTED, reasons + "pinned")
            boost && demote -> Result(story.id, Verdict.PROTECTED, reasons + "conflict_protected")
            demote -> Result(story.id, Verdict.DEMOTED, reasons)
            boost -> Result(story.id, Verdict.BOOSTED, reasons)
            else -> Result(story.id, Verdict.NEUTRAL, reasons)
        }
    }

    fun evaluateAll(stories: List<Story>, rules: Rules): List<Result> =
        stories.map { evaluate(it, rules) }
}
