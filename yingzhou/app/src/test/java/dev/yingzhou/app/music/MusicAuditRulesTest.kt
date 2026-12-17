// app/src/test/java/dev/yingzhou/app/music/MusicAuditRulesTest.kt
package dev.yingzhou.app.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * MusicAuditRules 的 10 个纯 JVM 测试。
 *
 * 覆盖 D-Y01 至 D-Y21。
 * 断言已按实现分支逐项核对。
 * 当前会话未提供 Kotlin 编译器及 JUnit 执行工具，未实际运行。
 */
class MusicAuditRulesTest {

    /**
     * D-Y01、D-Y02
     * 队列版本、稳定 key、重复目标、当前歌曲、越界快照。
     */
    @Test
    fun removalIndex_rejectsStaleAndAmbiguousRemoval() {
        val keys = listOf("A", "B", "C")

        assertEquals(
            2,
            MusicAuditRules.removalIndex(
                keys, 0, "C", 7L, 7L
            )
        )

        // 插入歌曲后旧操作已过期，不能继续删除原下标。
        assertEquals(
            -1,
            MusicAuditRules.removalIndex(
                listOf("X", "A", "B", "C"),
                1, "C", 7L, 8L
            )
        )

        // 即便列表内容恢复原样，旧版本也不能重新生效。
        assertEquals(
            -1,
            MusicAuditRules.removalIndex(
                keys, 0, "C", 7L, 9L
            )
        )

        assertEquals(
            -1,
            MusicAuditRules.removalIndex(
                keys, 0, "A", 7L, 7L
            )
        )

        assertEquals(
            -1,
            MusicAuditRules.removalIndex(
                listOf("A", "B", "B"),
                0, "B", 7L, 7L
            )
        )

        assertEquals(
            -1,
            MusicAuditRules.removalIndex(
                keys, 0, "missing", 7L, 7L
            )
        )

        assertEquals(
            -1,
            MusicAuditRules.removalIndex(
                listOf("A", ""),
                0, "", 7L, 7L
            )
        )

        assertEquals(
            -1,
            MusicAuditRules.removalIndex(
                emptyList(), Int.MAX_VALUE, "A", 0L, 0L
            )
        )

        assertEquals(
            -1,
            MusicAuditRules.removalIndex(
                keys, -1, "B", -1L, -1L
            )
        )
    }

    /**
     * D-Y03、D-Y04
     * 随机防重复、失败 key 重映射及最近历史耗尽。
     */
    @Test
    fun shuffleExclusions_respectsHistoryFailuresAndDuplicateKeys() {
        val keys = listOf("A", "B", "C", "B", "D", "", "A")

        // A 为当前歌曲，C 已失败，B 近期播放过。
        // D 是唯一近期未播放的可用歌曲。
        assertEquals(
            setOf(0, 1, 2, 3, 5, 6),
            MusicAuditRules.shuffleExclusions(
                queueKeys = keys,
                currentIndex = 0,
                failedKeys = setOf("C"),
                recentKeys = listOf("B", "A")
            )
        )

        // B、D 都播放过。
        // 历史中的最后一次 B 比最后一次 D 更早，因此恢复 B。
        assertEquals(
            setOf(0, 2, 3, 4, 5, 6),
            MusicAuditRules.shuffleExclusions(
                queueKeys = keys,
                currentIndex = 0,
                failedKeys = setOf("C"),
                recentKeys = listOf("D", "B", "D")
            )
        )

        // 无历史时保留所有不同 key 的可用候选。
        assertEquals(
            setOf(0, 2, 3, 5, 6),
            MusicAuditRules.shuffleExclusions(
                keys, 0, setOf("C"), emptyList()
            )
        )

        // C 重排到首位后仍按 key 排除。
        assertEquals(
            setOf(0, 1),
            MusicAuditRules.shuffleExclusions(
                listOf("C", "A", "B"),
                1,
                setOf("C"),
                emptyList()
            )
        )

        // 所有候选失败，不允许冷却恢复失败歌曲。
        assertEquals(
            setOf(0, 1, 2),
            MusicAuditRules.shuffleExclusions(
                listOf("A", "A", "B"),
                0,
                setOf("B"),
                listOf("A", "B")
            )
        )

        assertEquals(
            setOf(0, 1, 2),
            MusicAuditRules.shuffleExclusions(
                listOf("A", "B", "C"),
                Int.MIN_VALUE,
                emptySet(),
                emptyList()
            )
        )

        assertEquals(
            emptySet<Int>(),
            MusicAuditRules.shuffleExclusions(
                emptyList(), -1, emptySet(), emptyList()
            )
        )
    }

    /**
     * D-Y05、D-Y06、D-Y07
     * 失败代次、重复回调、暂停意图、换链次数及三首连败。
     */
    @Test
    fun failureAction_enforcesGenerationAndFailureBudgets() {
        fun action(
            event: Long = 7L,
            consumed: Long = 6L,
            wantPlay: Boolean = true,
            failed: Set<String> = emptySet(),
            retries: Int = 0,
            stream: Boolean = true,
            next: String? = "B"
        ): String {
            return MusicAuditRules.failureAction(
                eventAttempt = event,
                activeAttempt = 7L,
                consumedThrough = consumed,
                wantPlay = wantPlay,
                currentKey = "A",
                failedKeys = failed,
                retriesUsed = retries,
                retryableStream = stream,
                nextKey = next
            )
        }

        // 旧请求回调。
        assertEquals(
            "IGNORE",
            action(event = 6L, consumed = 5L)
        )

        // 同一次错误重复到达。
        assertEquals(
            "IGNORE",
            action(consumed = 7L)
        )

        // 用户已暂停，不能重试后自行出声。
        assertEquals(
            "STOP",
            action(wantPlay = false)
        )

        assertEquals("RETRY", action(retries = 0))
        assertEquals("RETRY", action(retries = 1))

        // 两次重试已经用尽，转入歌曲级失败处理。
        assertEquals("SKIP", action(retries = 2))

        // 第三首仍可在自身预算内进行最后一次合法换链。
        assertEquals(
            "RETRY",
            action(
                retries = 1,
                failed = setOf("C", "D")
            )
        )

        // 当前歌曲最终失败后累计三首，必须停止。
        assertEquals(
            "STOP",
            action(
                retries = 2,
                failed = setOf("C", "D")
            )
        )

        // 取链失败，无可重试直链。
        assertEquals(
            "SKIP",
            action(stream = false, failed = setOf("C"))
        )

        assertEquals(
            "STOP",
            action(stream = false, next = null)
        )

        assertEquals(
            "STOP",
            action(stream = false, next = "A")
        )

        assertEquals(
            "STOP",
            action(stream = false, failed = setOf("B"))
        )

        assertEquals(
            "STOP",
            action(failed = setOf("A"))
        )

        assertEquals("STOP", action(retries = -1))
        assertEquals("STOP", action(retries = Int.MAX_VALUE))
    }

    /**
     * D-Y08
     * 未知时长、负时长、有效时长优先级及秒转毫秒溢出。
     */
    @Test
    fun durationMs_handlesUnknownNegativeAndExtremeDurations() {
        assertEquals(
            0L,
            MusicAuditRules.durationMs(
                declaredSec = -1,
                observedMs = -1L
            )
        )

        assertEquals(
            0L,
            MusicAuditRules.durationMs(
                declaredSec = 0,
                observedMs = 0L
            )
        )

        assertEquals(
            185_000L,
            MusicAuditRules.durationMs(
                declaredSec = 185,
                observedMs = Long.MIN_VALUE
            )
        )

        // 播放器实测时长优先。
        assertEquals(
            184_321L,
            MusicAuditRules.durationMs(
                declaredSec = 185,
                observedMs = 184_321L,
                lastKnownMs = 183_000L
            )
        )

        // 暂时拿不到时长时保留同次播放已确认值。
        assertEquals(
            184_321L,
            MusicAuditRules.durationMs(
                declaredSec = 185,
                observedMs = 0L,
                lastKnownMs = 184_321L
            )
        )

        assertEquals(
            12_000L,
            MusicAuditRules.durationMs(
                declaredSec = 12,
                observedMs = Long.MAX_VALUE,
                lastKnownMs = Long.MAX_VALUE
            )
        )

        // 必须先转换为 Long 再乘 1000。
        assertEquals(
            2_147_483_647_000L,
            MusicAuditRules.durationMs(
                declaredSec = Int.MAX_VALUE,
                observedMs = -1L
            )
        )

        assertEquals(
            0L,
            MusicAuditRules.durationMs(
                declaredSec = Int.MIN_VALUE,
                observedMs = Long.MIN_VALUE,
                lastKnownMs = -100L
            )
        )
    }

    /**
     * D-Y09、D-Y10、D-Y11、D-Y12
     * 歌词乱序、重复、非法时间、全局偏移及展开预算。
     */
    @Test
    fun auditedLrc_sanitizesSortsDeduplicatesAndBoundsExpansion() {
        val raw = listOf(
            "[ti:测试歌曲]",
            "[00:03.2][00:01.20]<00:03.2>甲",
            "[00:01.2] 甲 ",
            "[00:01.20]",
            "[00:01:200]乙",
            "[00:00.10]偏移后为负",
            "[-01:00][00:60][1234:00]非法",
            "[00:01.1234]精度非法",
            "[00:03.7]恰好到达歌曲结尾",
            "[00:02]" + "X".repeat(2_048),
            "[00:02]".repeat(17) + "单行标签过多",
            "[offset:-200]"
        ).joinToString("\n")

        assertEquals(
            "[00:01.000]甲\n" +
                "[00:01.000]乙\n" +
                "[00:03.000]甲",
            MusicAuditRules.auditedLrc(
                raw = raw,
                durationMs = 3_500L
            )
        )

        // offset 位于末尾，对全文统一生效。
        // 超出 Long 范围的最后一条声明不覆盖有效偏移。
        assertEquals(
            "[00:02.000]歌词",
            MusicAuditRules.auditedLrc(
                "[offset:500]\n" +
                    "[00:01]歌词\n" +
                    "[OFFSET:+1000]\n" +
                    "[offset:999999999999999999999999]"
            )
        )

        // 极端但能够解析的 offset 被限制到正 60 秒。
        assertEquals(
            "[01:01.001]歌词",
            MusicAuditRules.auditedLrc(
                "[00:01.001]歌词\n" +
                    "[offset:9223372036854775807]"
            )
        )

        // 同刻纯空行只保留一条。
        assertEquals(
            "[00:02.000]\n[00:03.000]间奏结束",
            MusicAuditRules.auditedLrc(
                "[00:02]\n[00:02.000]\n[00:03]间奏结束"
            )
        )

        // 未知时长不错误删除有效长歌词。
        assertEquals(
            "[999:59.999]末行",
            MusicAuditRules.auditedLrc(
                "[999:59.999]末行",
                durationMs = -1L
            )
        )

        // 超出三位分钟可表达范围。
        assertEquals(
            "",
            MusicAuditRules.auditedLrc(
                "[999:59.999]末行\n[offset:1]"
            )
        )

        assertEquals("", MusicAuditRules.auditedLrc(null))
        assertEquals("", MusicAuditRules.auditedLrc(""))
        assertEquals("", MusicAuditRules.auditedLrc("[ti:仅标题]"))

        // 原文输入预算。
        assertEquals(
            "",
            MusicAuditRules.auditedLrc("X".repeat(262_145))
        )

        // 单行标签数量超过限制。
        assertEquals(
            "",
            MusicAuditRules.auditedLrc(
                "[00:01]".repeat(17) + "歌词"
            )
        )

        // 展开去重后的有效正文超过 4096 条。
        val tooManyRows = (0..4_096).joinToString("\n") {
            "[00:01]歌词$it"
        }

        assertEquals(
            "",
            MusicAuditRules.auditedLrc(tooManyRows)
        )

        // 300 行原文，每行 16 个不同时间点。
        // 前 256 行展开后达到 4096 个唯一时间点。
        val expandedText = (0 until 300).joinToString("\n") { row ->
            val tags = (0 until 16).joinToString("") { column ->
                val totalSeconds = row * 16 + column
                val min = totalSeconds / 60
                val sec = (totalSeconds % 60)
                    .toString()
                    .padStart(2, '0')

                "[$min:$sec]"
            }

            tags + "正文$row"
        }

        assertEquals(
            "",
            MusicAuditRules.auditedLrc(expandedText)
        )
    }

    /**
     * D-Y13、D-Y14
     * 音质未知声明、未声明、大小写、别名及首次拼写保留。
     */
    @Test
    fun qualityTokens_distinguishesMissingAndUnsupportedDeclarations() {
        assertEquals(
            emptyMap<String, String>(),
            MusicAuditRules.qualityTokens(emptyList())
        )

        // 声明过音质但全部无法识别，不得退化为空 Map。
        assertNull(
            MusicAuditRules.qualityTokens(
                listOf("future_ultra", "9999k", "unknown")
            )
        )

        assertNull(
            MusicAuditRules.qualityTokens(
                listOf(null, "", "　", "X".repeat(65))
            )
        )

        assertEquals(
            mapOf(
                "flac24bit" to "24-Bit",
                "320k" to "320K",
                "flac" to "FlAc",
                "atmos_plus" to "Atmos_Plus",
                "dolby" to "DOLBY",
                "spatial" to "Spatial"
            ),
            MusicAuditRules.qualityTokens(
                listOf(
                    " 24-Bit ",
                    "flac24",
                    "FLAC24BIT",
                    "320K",
                    "320k",
                    "FlAc",
                    "Atmos_Plus",
                    "DOLBY",
                    "Spatial",
                    "unknown",
                    null
                )
            )
        )

        // 可识别声明与未知声明混合时，仅保留明确可识别档位。
        assertEquals(
            mapOf(
                "128k" to "128K",
                "hires" to "HIRES",
                "master" to "Master"
            ),
            MusicAuditRules.qualityTokens(
                listOf(
                    "128K",
                    "HIRES",
                    "Master",
                    "unknown-lossless"
                )
            )
        )
    }

    /**
     * D-Y15、D-Y16
     * 搜索空白规整、歌单同名处理及重命名自身排除。
     */
    @Test
    fun libraryText_foldsSearchSpacesAndAvoidsPlaylistCollisions() {
        assertEquals(
            "周杰伦 晴天",
            MusicAuditRules.libraryText(
                "　周杰伦\u3000\u00A0\t晴天　"
            )
        )

        assertEquals(
            "A B C",
            MusicAuditRules.libraryText(
                "\uFEFFA\u200BB\n\tC\uFEFF"
            )
        )

        assertEquals(
            "Live + Remix",
            MusicAuditRules.libraryText(" Live　+　Remix ")
        )

        assertNull(MusicAuditRules.libraryText(null))
        assertNull(MusicAuditRules.libraryText(""))
        assertNull(
            MusicAuditRules.libraryText(
                "　\u00A0\u200B\uFEFF\t\n"
            )
        )

        val titles = mapOf(
            "1" to "MiX　Tape",
            "2" to "mix tape（2）",
            "3" to "其他歌单"
        )

        // 规整空格并忽略大小写后，基础名称与第二个名称均占用。
        assertEquals(
            "mix Tape（3）",
            MusicAuditRules.libraryText(
                raw = "  mix   Tape ",
                playlistTitlesById = titles
            )
        )

        // 编辑自身时不能把原名称当成冲突。
        assertEquals(
            "mix Tape",
            MusicAuditRules.libraryText(
                raw = "mix Tape",
                playlistTitlesById = titles,
                editingId = "1"
            )
        )

        assertEquals(
            "新歌单",
            MusicAuditRules.libraryText(
                raw = " 新歌单 ",
                playlistTitlesById = titles
            )
        )

        // 不通过截断制造新的名称碰撞。
        val maxLengthName = "A".repeat(128)

        assertEquals(
            maxLengthName,
            MusicAuditRules.libraryText(maxLengthName)
        )

        assertNull(
            MusicAuditRules.libraryText(
                maxLengthName,
                mapOf("occupied" to maxLengthName)
            )
        )

        assertNull(
            MusicAuditRules.libraryText("A".repeat(129))
        )

        assertNull(
            MusicAuditRules.libraryText(" ".repeat(4_097))
        )
    }

    /**
     * D-Y17、D-Y18
     * 空封面、非法 URL、签名参数保留及异步补图失败去重。
     */
    @Test
    fun coverCandidates_filtersInvalidAndPreviouslyFailedUrls() {
        val actual = MusicAuditRules.coverCandidates(
            incoming = listOf(
                null,
                "",
                "　",
                "not-a-url",
                "file:///local/cover.jpg",
                "https:///missing-host.jpg",
                "https://bad..example/cover.jpg",
                "https://img.example:65536/cover.jpg",
                "https://img.example/a b.jpg",
                "https://img.example/\ncover.jpg",
                "https://user@img.example/cover.jpg",
                "HTTPS://IMG.EXAMPLE:443/a?Sig=Ab#first",
                "https://img.example/gone#new"
            ),
            existing = listOf(
                "https://img.example/a?Sig=Ab",
                "https://img.example/b",
                "http://IMG.example:80/c",
                "https://img.example:8443/d",
                "https://img.example/gone"
            ),
            failed = setOf(
                "https://IMG.EXAMPLE/gone#old"
            )
        )

        assertEquals(
            listOf(
                "https://img.example/a?Sig=Ab",
                "https://img.example/b",
                "http://img.example/c",
                "https://img.example:8443/d"
            ),
            actual
        )

        // 签名参数区分大小写，不能误合并。
        assertEquals(
            listOf(
                "https://img.example/a?Sig=Ab",
                "https://img.example/a?Sig=ab"
            ),
            MusicAuditRules.coverCandidates(
                incoming = listOf(
                    "https://img.example/a?Sig=Ab",
                    "https://img.example/a?Sig=ab"
                ),
                existing = emptyList(),
                failed = emptySet()
            )
        )

        // 所有图片均失效时返回空候选链。
        assertEquals(
            emptyList<String>(),
            MusicAuditRules.coverCandidates(
                incoming = listOf(null, "", "https://img.example/a"),
                existing = listOf("https://img.example/a"),
                failed = setOf("https://img.example/a")
            )
        )
    }

    /**
     * D-Y17、D-Y19
     * 用户自备脚本、公开免费权限、会员限制与空播放地址。
     */
    @Test
    fun mediaBlockReason_rejectsRestrictedUnknownAndEmptyMedia() {
        val validUrl = "https://media.example/free/music.mp3"

        assertNull(
            MusicAuditRules.mediaBlockReason(
                userProvidedScript = true,
                verifiedPublicFree = true,
                restricted = false,
                url = validUrl
            )
        )

        assertEquals(
            "仅支持用户自行导入的音源脚本",
            MusicAuditRules.mediaBlockReason(
                false, true, false, validUrl
            )
        )

        // 即使插件声称公开免费，明确的会员限制仍优先拦截。
        assertEquals(
            "该内容存在付费或会员限制，暂不支持播放",
            MusicAuditRules.mediaBlockReason(
                true, true, true, validUrl
            )
        )

        assertEquals(
            "未能确认该内容公开免费，已停止播放请求",
            MusicAuditRules.mediaBlockReason(
                true, null, false, validUrl
            )
        )

        assertEquals(
            "未能确认该内容公开免费，已停止播放请求",
            MusicAuditRules.mediaBlockReason(
                true, false, false, validUrl
            )
        )

        assertEquals(
            "未能确认该内容公开免费，已停止播放请求",
            MusicAuditRules.mediaBlockReason(
                true, true, null, validUrl
            )
        )

        assertEquals(
            "音源未返回播放地址，请选择其他公开免费内容",
            MusicAuditRules.mediaBlockReason(
                true, true, false, null
            )
        )

        assertEquals(
            "音源未返回播放地址，请选择其他公开免费内容",
            MusicAuditRules.mediaBlockReason(
                true, true, false, "　 \t"
            )
        )

        val invalidUrls = listOf(
            "null",
            "undefined",
            "https://",
            "https:///empty",
            "https://media.example:0/song",
            "https://media.example:99999/song",
            "https://media.example/a b.mp3",
            "file:///music.mp3",
            "content://music/1",
            "https://media.example/" + "a".repeat(8_193)
        )

        for (url in invalidUrls) {
            assertEquals(
                "音源返回的播放地址格式无效",
                MusicAuditRules.mediaBlockReason(
                    true, true, false, url
                )
            )
        }
    }

    /**
     * D-Y20、D-Y21
     * 跨零点、同刻到期、任务取消、旧代次及单调时钟极端值。
     */
    @Test
    fun sleepRemainingMs_handlesMidnightCancellationAndClockExtremes() {
        fun remaining(
            timerId: Long = 8L,
            activeId: Long? = 8L,
            armedDay: Long = 86_399_500L,
            targetDay: Long = 500L,
            armedElapsed: Long = 10_000L,
            nowElapsed: Long = 10_250L
        ): Long? {
            return MusicAuditRules.sleepRemainingMs(
                timerId = timerId,
                activeTimerId = activeId,
                armedMsOfDay = armedDay,
                targetMsOfDay = targetDay,
                armedElapsedMs = armedElapsed,
                nowElapsedMs = nowElapsed
            )
        }

        // 23:59:59.500 至次日 00:00:00.500 共 1000ms。
        // 已经过 250ms，因此剩余 750ms。
        assertEquals(
            750L,
            remaining() ?: -1L
        )

        assertEquals(
            1_000L,
            remaining(nowElapsed = 10_000L) ?: -1L
        )

        assertEquals(
            0L,
            remaining(nowElapsed = 11_000L) ?: -1L
        )

        assertEquals(
            0L,
            remaining(nowElapsed = Long.MAX_VALUE) ?: -1L
        )

        // 当天同刻立即到期。
        assertEquals(
            0L,
            remaining(
                armedDay = 30_000L,
                targetDay = 30_000L,
                nowElapsed = 10_000L
            ) ?: -1L
        )

        // 同一天内尚未到期。
        assertEquals(
            59_750L,
            remaining(
                armedDay = 60_000L,
                targetDay = 120_000L
            ) ?: -1L
        )

        // 23:59 至次日 00:10，共 11 分钟。
        assertEquals(
            660_000L,
            remaining(
                armedDay = 86_340_000L,
                targetDay = 600_000L,
                nowElapsed = 10_000L
            ) ?: -1L
        )

        // 已重新设置，旧任务失效。
        assertNull(remaining(timerId = 7L))

        // 已取消。
        assertNull(remaining(activeId = null))

        // 非法日内时间。
        assertNull(remaining(armedDay = -1L))
        assertNull(remaining(targetDay = 86_400_000L))
        assertNull(remaining(targetDay = Long.MAX_VALUE))

        // 单调时钟倒退或使用了非法基准。
        assertNull(remaining(nowElapsed = 9_999L))
        assertNull(remaining(armedElapsed = -1L))

        // 极端单调时钟值不能通过加法溢出造成误判。
        assertEquals(
            900L,
            remaining(
                armedElapsed = Long.MAX_VALUE - 100L,
                nowElapsed = Long.MAX_VALUE
            ) ?: -1L
        )
    }
}
