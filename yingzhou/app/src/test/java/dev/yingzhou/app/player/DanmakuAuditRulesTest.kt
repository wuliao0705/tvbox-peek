// app/src/test/java/dev/yingzhou/app/player/DanmakuAuditRulesTest.kt
package dev.yingzhou.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * D-X01 至 D-X12 对应的 12 个 JUnit4 测试。
 *
 * 覆盖正常输入、空输入、非法输入、时间边界、重复记录及数值极值。
 *
 * 本次交付已逐项静态核对实现和断言预期。
 * 当前会话未提供工作区写入工具或 Kotlin/JUnit 执行环境，
 * 两个文件尚未落盘，未实际执行编译及测试。
 *
 * D-X05 使用确定性的同毫秒重复提交验证占用语义，
 * 未在本测试中额外引入线程类型进行并发压力测试。
 */
class DanmakuAuditRulesTest {

    private val rules = DanmakuAuditRules

    /**
     * D-X01 验证乱序恢复、稳定排序、负时间丢弃、
     * 正负偏移归一化及 Long 上限保护。
     */
    @Test
    fun timelineOrder_handlesDisorderNegativeTimesAndOverflow() {
        val times = listOf(
            2_000L,
            -1L,
            1_000L,
            2_000L,
            999L
        )

        assertEquals(
            listOf(
                2 to 0L,
                0 to 1_000L,
                3 to 1_000L
            ),
            rules.timelineOrder(times, -1)
        )

        // 原始负时间不能通过正偏移重新变成合法记录。
        assertEquals(
            listOf(
                1 to 1_000L,
                2 to 1_001L
            ),
            rules.timelineOrder(
                listOf(-1L, 0L, 1L),
                1
            )
        )

        // Int.MAX_VALUE 偏移归一化为 120 秒。
        // 第一条恰好到达 Long.MAX_VALUE，第二条发生溢出而丢弃。
        assertEquals(
            listOf(0 to Long.MAX_VALUE),
            rules.timelineOrder(
                listOf(
                    Long.MAX_VALUE - 120_000L,
                    Long.MAX_VALUE - 119_999L,
                    Long.MIN_VALUE
                ),
                Int.MAX_VALUE
            )
        )

        // Int.MIN_VALUE 偏移归一化为负 120 秒。
        assertEquals(
            listOf(1 to 0L),
            rules.timelineOrder(
                listOf(119_999L, 120_000L),
                Int.MIN_VALUE
            )
        )

        // 零偏移保留极大合法时间。
        assertEquals(
            listOf(
                1 to 0L,
                0 to Long.MAX_VALUE
            ),
            rules.timelineOrder(
                listOf(Long.MAX_VALUE, 0L),
                0
            )
        )

        assertTrue(rules.timelineOrder(emptyList(), 0).isEmpty())

        assertTrue(
            rules.timelineOrder(
                listOf(-1L, Long.MIN_VALUE),
                120
            ).isEmpty()
        )
    }

    /**
     * D-X02 验证 RGB 边界、格式限制及超长数字安全拒绝。
     */
    @Test
    fun parseRgb24_rejectsOverflowAndMalformedColors() {
        assertEquals(0, rules.parseRgb24("0"))
        assertEquals(255, rules.parseRgb24("255"))
        assertEquals(0xFFFFFF, rules.parseRgb24("16777215"))

        assertEquals(
            0x12ABEF,
            rules.parseRgb24("  #12abEF  ")
        )

        assertEquals(
            0x00FF00,
            rules.parseRgb24("0x00ff00")
        )

        assertEquals(
            0x0000FF,
            rules.parseRgb24("0X0000FF")
        )

        assertEquals(
            0,
            rules.parseRgb24("00000000")
        )

        assertNull(rules.parseRgb24(null))
        assertNull(rules.parseRgb24(""))
        assertNull(rules.parseRgb24("   "))

        // 超出 24 位范围，不能通过低位截断伪装为其他颜色。
        assertNull(rules.parseRgb24("16777216"))
        assertNull(rules.parseRgb24("2147483648"))
        assertNull(rules.parseRgb24("9223372036854775808"))
        assertNull(rules.parseRgb24("9".repeat(10_000)))

        assertNull(rules.parseRgb24("-1"))
        assertNull(rules.parseRgb24("+1"))
        assertNull(rules.parseRgb24("#FFF"))
        assertNull(rules.parseRgb24("#FFFFFFFF"))
        assertNull(rules.parseRgb24("0x1000000"))
        assertNull(rules.parseRgb24("0xGG0000"))
        assertNull(rules.parseRgb24("FF0000"))
        assertNull(rules.parseRgb24("１２３"))
    }

    /**
     * D-X03 验证代理对不被截断，孤立代理项得到替换。
     */
    @Test
    fun takeCodePoints_preservesPairsAndRepairsMalformedSurrogates() {
        val emoji = "\uD83D\uDE00"
        val text = "甲${emoji}乙"

        assertEquals("", rules.takeCodePoints(text, 0))
        assertEquals("", rules.takeCodePoints(text, -1))
        assertEquals("", rules.takeCodePoints("", 10))

        assertEquals(
            "甲",
            rules.takeCodePoints(text, 1)
        )

        assertEquals(
            "甲$emoji",
            rules.takeCodePoints(text, 2)
        )

        assertEquals(
            text,
            rules.takeCodePoints(text, 3)
        )

        assertEquals(
            text,
            rules.takeCodePoints(text, Int.MAX_VALUE)
        )

        // 单个 Emoji 的 UTF-16 长度为 2，但只占一个码点预算。
        assertEquals(
            emoji,
            rules.takeCodePoints(emoji + "X", 1)
        )

        assertEquals(
            2,
            rules.takeCodePoints(emoji, 1).length
        )

        // 孤立高代理项和低代理项分别替换。
        assertEquals(
            "\uFFFDX\uFFFD",
            rules.takeCodePoints("\uD800X\uDC00", 3)
        )

        // 尾部孤立高代理项不得直接进入输出。
        assertEquals(
            "A\uFFFD",
            rules.takeCodePoints("A\uD800", 2)
        )

        // 连续高代理项后仍能识别后续有效代理对。
        assertEquals(
            "\uFFFD$emoji",
            rules.takeCodePoints("\uD800$emoji", 2)
        )

        // 超长内容只需读取目标码点预算。
        assertEquals(
            "歌歌歌",
            rules.takeCodePoints("歌".repeat(50_000), 3)
        )
    }

    /**
     * D-X04 验证不可见字符、大小写、空白及补充平面字符比较键。
     */
    @Test
    fun messageKey_removesInvisibleCharactersWithoutDamagingEmoji() {
        assertEquals("", rules.messageKey(""))
        assertEquals("", rules.messageKey(" \n\t\r "))

        assertEquals(
            "",
            rules.messageKey(
                "\u200B\u200C\u200D\u2060\uFEFF\uFE0F"
            )
        )

        assertEquals(
            "hello",
            rules.messageKey(" H\u200BeL\u200DlO ")
        )

        assertEquals(
            "你好",
            rules.messageKey("你\u2060\uFEFF好")
        )

        assertEquals(
            "ab",
            rules.messageKey("A\u00A0B")
        )

        assertEquals(
            "ab",
            rules.messageKey("\u202EA\u202CB")
        )

        assertEquals(
            rules.messageKey("重 复"),
            rules.messageKey("重\u200B复")
        )

        // 零宽连接符只从比较键移除，两个真实 Emoji 必须保留。
        val woman = "\uD83D\uDC69"
        val computer = "\uD83D\uDCBB"

        assertEquals(
            woman + computer,
            rules.messageKey(woman + "\u200D" + computer)
        )

        // Emoji 变体选择符不应导致两个视觉近似文本拥有不同键。
        assertEquals(
            "\u2764",
            rules.messageKey("\u2764\uFE0F")
        )

        // 正常标点仍参与比较。
        assertEquals(
            "你好！",
            rules.messageKey(" 你好！ ")
        )

        // 孤立代理项不构成有效比较内容。
        assertEquals(
            "",
            rules.messageKey("\uD800")
        )
    }

    /**
     * D-X05 验证发送资格占用、同毫秒重复提交、
     * 窗口边界、拒绝不延长窗口和回拨保护。
     */
    @Test
    fun reserveSend_rejectsRepeatedClicksAndClockRollback() {
        val sentAt = HashMap<String, Long>()

        val accepted = (1..32).count {
            rules.reserveSend(
                sentAt,
                " Hello ",
                1_000L,
                500L
            )
        }

        assertEquals(1, accepted)
        assertEquals(1, sentAt.size)
        assertEquals(1_000L, sentAt["hello"])

        // 大小写、空格及零宽字符变化不能绕过同文检查。
        assertFalse(
            rules.reserveSend(
                sentAt,
                "H\u200BELLO",
                1_100L,
                500L
            )
        )

        // 窗口内被拒绝的提交不能刷新已接受时间。
        assertFalse(
            rules.reserveSend(
                sentAt,
                "hello",
                1_499L,
                500L
            )
        )

        assertEquals(1_000L, sentAt["hello"])

        // 恰好到达窗口边界允许再次提交。
        assertTrue(
            rules.reserveSend(
                sentAt,
                "hello",
                1_500L,
                500L
            )
        )

        assertEquals(1_500L, sentAt["hello"])

        // 不同文本可以在同一毫秒发送。
        assertTrue(
            rules.reserveSend(
                sentAt,
                "另一条",
                1_500L,
                500L
            )
        )

        assertEquals(2, sentAt.size)

        // 时钟回拨时，即使是新文本也不能提交。
        assertFalse(
            rules.reserveSend(
                sentAt,
                "新内容",
                1_499L,
                500L
            )
        )

        // 到达下一窗口后清理全部过期记录。
        assertTrue(
            rules.reserveSend(
                sentAt,
                "新内容",
                2_000L,
                500L
            )
        )

        assertEquals(1, sentAt.size)
        assertEquals(2_000L, sentAt["新内容"])

        assertFalse(
            rules.reserveSend(
                sentAt,
                "\u200B\uFEFF",
                2_001L,
                500L
            )
        )

        assertFalse(
            rules.reserveSend(
                sentAt,
                "A".repeat(4_097),
                2_001L,
                500L
            )
        )

        assertFalse(
            rules.reserveSend(
                sentAt,
                "内容",
                -1L,
                500L
            )
        )

        assertFalse(
            rules.reserveSend(
                sentAt,
                "内容",
                2_001L,
                -1L
            )
        )

        val zeroWindow = HashMap<String, Long>()

        assertTrue(
            rules.reserveSend(zeroWindow, "A", 0L, 0L)
        )

        assertFalse(
            rules.reserveSend(zeroWindow, "A", 0L, 0L)
        )

        assertTrue(
            rules.reserveSend(zeroWindow, "A", 1L, 0L)
        )

        // 最大时间差不应溢出。
        val extreme = HashMap<String, Long>()

        assertTrue(
            rules.reserveSend(extreme, "X", 0L, Long.MAX_VALUE)
        )

        assertFalse(
            rules.reserveSend(
                extreme,
                "X",
                Long.MAX_VALUE - 1L,
                Long.MAX_VALUE
            )
        )

        assertTrue(
            rules.reserveSend(
                extreme,
                "X",
                Long.MAX_VALUE,
                Long.MAX_VALUE
            )
        )
    }

    /**
     * D-X06 验证回退时重新定位到同时间戳第一条记录。
     */
    @Test
    fun seekIndex_returnsLowerBoundIncludingDuplicateTimestamps() {
        val times = listOf(
            0L,
            500L,
            500L,
            500L,
            900L,
            1_500L
        )

        assertEquals(
            0,
            rules.seekIndex(emptyList(), 500L)
        )

        assertEquals(
            0,
            rules.seekIndex(times, Long.MIN_VALUE)
        )

        assertEquals(
            0,
            rules.seekIndex(times, 0L)
        )

        assertEquals(
            1,
            rules.seekIndex(times, 1L)
        )

        // 必须定位到三条 500ms 记录中的第一条。
        assertEquals(
            1,
            rules.seekIndex(times, 500L)
        )

        assertEquals(
            4,
            rules.seekIndex(times, 501L)
        )

        assertEquals(
            4,
            rules.seekIndex(times, 900L)
        )

        assertEquals(
            5,
            rules.seekIndex(times, 1_500L)
        )

        assertEquals(
            times.size,
            rules.seekIndex(times, 1_501L)
        )

        assertEquals(
            times.size,
            rules.seekIndex(times, Long.MAX_VALUE)
        )

        // 模拟已经消费到末尾后，再次回退到 500ms。
        val endIndex = rules.seekIndex(times, 2_000L)
        val rewindIndex = rules.seekIndex(times, 500L)

        assertEquals(6, endIndex)
        assertEquals(1, rewindIndex)
        assertTrue(rewindIndex < endIndex)

        // 时间戳本身可以合法等于 Long.MAX_VALUE。
        assertEquals(
            1,
            rules.seekIndex(
                listOf(0L, Long.MAX_VALUE, Long.MAX_VALUE),
                Long.MAX_VALUE
            )
        )
    }

    /**
     * D-X07 验证倍速上下限、异常浮点、暂停、
     * 千分之一倍精度和 Long 饱和计算。
     */
    @Test
    fun projectMediaMs_handlesExtremeRatesAndSaturatesSafely() {
        assertEquals(
            1_975L,
            rules.projectMediaMs(100L, 1_500L, 1.25)
        )

        assertEquals(
            1_500L,
            rules.projectMediaMs(0L, 1_000L, 1.5)
        )

        assertEquals(
            100L,
            rules.projectMediaMs(100L, 1_000L, 0.0)
        )

        assertEquals(
            100L,
            rules.projectMediaMs(100L, 1_000L, -2.0)
        )

        assertEquals(
            100L,
            rules.projectMediaMs(100L, 1_000L, Double.NaN)
        )

        assertEquals(
            100L,
            rules.projectMediaMs(
                100L,
                1_000L,
                Double.POSITIVE_INFINITY
            )
        )

        assertEquals(
            100L,
            rules.projectMediaMs(
                100L,
                1_000L,
                Double.NEGATIVE_INFINITY
            )
        )

        assertEquals(
            100L,
            rules.projectMediaMs(100L, -1L, 2.0)
        )

        assertEquals(
            0L,
            rules.projectMediaMs(Long.MIN_VALUE, 0L, 1.0)
        )

        // 极小有限正倍速限制为 0.25 倍。
        assertEquals(
            250L,
            rules.projectMediaMs(0L, 1_000L, Double.MIN_VALUE)
        )

        // 极大有限正倍速限制为 4 倍。
        assertEquals(
            4_000L,
            rules.projectMediaMs(0L, 1_000L, Double.MAX_VALUE)
        )

        // 1.333 倍下，3000ms 对应 3999ms。
        assertEquals(
            3_999L,
            rules.projectMediaMs(0L, 3_000L, 1.333)
        )

        // 足够接近 Long 上限时不允许回绕为负值。
        assertEquals(
            Long.MAX_VALUE,
            rules.projectMediaMs(Long.MAX_VALUE - 3L, 1L, 4.0)
        )

        assertEquals(
            Long.MAX_VALUE,
            rules.projectMediaMs(0L, Long.MAX_VALUE, 4.0)
        )

        // 1 倍下的大时间值仍须保持整数精度。
        assertEquals(
            Long.MAX_VALUE - 1L,
            rules.projectMediaMs(0L, Long.MAX_VALUE - 1L, 1.0)
        )

        assertEquals(
            Long.MAX_VALUE / 2L,
            rules.projectMediaMs(0L, Long.MAX_VALUE, 0.5)
        )
    }

    /**
     * D-X08 验证七种聚合状态及极端计数。
     */
    @Test
    fun aggregateState_distinguishesEmptyPendingFailureAndPartialResults() {
        assertEquals(
            "NO_SOURCE",
            rules.aggregateState(emptyList())
        )

        assertEquals(
            "LOADING",
            rules.aggregateState(listOf(null))
        )

        assertEquals(
            "LOADING",
            rules.aggregateState(listOf(0, null, -1))
        )

        assertEquals(
            "EMPTY",
            rules.aggregateState(listOf(0, 0, 0))
        )

        assertEquals(
            "FAILED",
            rules.aggregateState(listOf(-1, -2, Int.MIN_VALUE))
        )

        assertEquals(
            "INCOMPLETE",
            rules.aggregateState(listOf(0, -1, 0))
        )

        assertEquals(
            "PARTIAL",
            rules.aggregateState(listOf(15, null, 0))
        )

        assertEquals(
            "PARTIAL",
            rules.aggregateState(listOf(-1, 2, 0))
        )

        assertEquals(
            "READY",
            rules.aggregateState(listOf(0, 10, 0))
        )

        // 不需要对结果数量求和，不会发生 Int 求和溢出。
        assertEquals(
            "READY",
            rules.aggregateState(
                listOf(Int.MAX_VALUE, Int.MAX_VALUE)
            )
        )

        // 输入来源顺序不影响最终聚合状态。
        assertEquals(
            rules.aggregateState(listOf(1, null, -1)),
            rules.aggregateState(listOf(-1, 1, null))
        )
    }

    /**
     * D-X09 验证全角标题、季集标记、数字和空格归一化。
     */
    @Test
    fun foldTitleWidth_normalizesFullWidthEpisodeMarkersAndDigits() {
        assertEquals(
            "",
            rules.foldTitleWidth("")
        )

        assertEquals(
            "第12集",
            rules.foldTitleWidth("第１２集")
        )

        assertEquals(
            "S02E005",
            rules.foldTitleWidth("Ｓ０２Ｅ００５")
        )

        assertEquals(
            "EP.09",
            rules.foldTitleWidth("ＥＰ．０９")
        )

        assertEquals(
            "剧名 S01E12 (1080p)",
            rules.foldTitleWidth("剧名　Ｓ０１Ｅ１２　（１０８０ｐ）")
        )

        assertEquals(
            "[05]",
            rules.foldTitleWidth("［０５］")
        )

        assertEquals(
            "第二季 第十二话",
            rules.foldTitleWidth("第二季　第十二话")
        )

        assertEquals(
            "ABC-123",
            rules.foldTitleWidth("ＡＢＣ－１２３")
        )

        assertEquals(
            "已归一化 S01E05",
            rules.foldTitleWidth("已归一化 S01E05")
        )

        val emoji = "\uD83D\uDE00"

        assertEquals(
            "短剧${emoji}12",
            rules.foldTitleWidth("短剧${emoji}１２")
        )

        // 重复归一化不应继续改变标题。
        val once = rules.foldTitleWidth("第０２季　ＥＰ０９")

        assertEquals(
            once,
            rules.foldTitleWidth(once)
        )

        assertEquals(
            "第02季 EP09",
            once
        )
    }

    /**
     * D-X10 验证 LRC 小数位换算、非法秒数及最大 Long 边界。
     */
    @Test
    fun parseLyricTimeMs_convertsFractionsAndRejectsOverflow() {
        assertEquals(
            0L,
            rules.parseLyricTimeMs("[00:00]")
        )

        assertEquals(
            0L,
            rules.parseLyricTimeMs("[0:00]")
        )

        assertEquals(
            62_000L,
            rules.parseLyricTimeMs("[01:02]")
        )

        assertEquals(
            62_300L,
            rules.parseLyricTimeMs("[01:02.3]")
        )

        assertEquals(
            62_030L,
            rules.parseLyricTimeMs("[01:02.03]")
        )

        assertEquals(
            62_003L,
            rules.parseLyricTimeMs("[01:02.003]")
        )

        assertEquals(
            59_999L,
            rules.parseLyricTimeMs("[00:59.999]")
        )

        assertEquals(
            3_600_000L,
            rules.parseLyricTimeMs("[60:00]")
        )

        assertNull(rules.parseLyricTimeMs(""))
        assertNull(rules.parseLyricTimeMs("00:01.00"))
        assertNull(rules.parseLyricTimeMs("[00:60]"))
        assertNull(rules.parseLyricTimeMs("[00:99.00]"))
        assertNull(rules.parseLyricTimeMs("[00:1.00]"))
        assertNull(rules.parseLyricTimeMs("[-1:00]"))
        assertNull(rules.parseLyricTimeMs("[00:00.]"))
        assertNull(rules.parseLyricTimeMs("[00:00.1234]"))
        assertNull(rules.parseLyricTimeMs("[offset:100]"))
        assertNull(rules.parseLyricTimeMs("[ar:歌手]"))
        assertNull(rules.parseLyricTimeMs("[00:01][00:02]"))
        assertNull(rules.parseLyricTimeMs("[00:01]歌词"))
        assertNull(rules.parseLyricTimeMs("[００:０１]"))

        // 153722867280912 * 60000 + 55807 恰好等于 Long.MAX_VALUE。
        assertEquals(
            Long.MAX_VALUE,
            rules.parseLyricTimeMs("[153722867280912:55.807]")
        )

        // 只多一毫秒也应拒绝。
        assertNull(
            rules.parseLyricTimeMs("[153722867280912:55.808]")
        )

        assertNull(
            rules.parseLyricTimeMs("[153722867280913:00]")
        )

        assertNull(
            rules.parseLyricTimeMs("[${"9".repeat(10_000)}:00]")
        )
    }

    /**
     * D-X11 验证同季唯一下一集选择、乱序、重集、缺集和集号溢出。
     */
    @Test
    fun nextDramaIndex_requiresUniqueImmediateEpisodeInSameSeason() {
        val rows = listOf(
            2 to 4,
            1 to 5,
            1 to 4,
            1 to 3,
            2 to 1
        )

        // 第一季第三集的下一集位于原始列表索引 2。
        assertEquals(
            2,
            rules.nextDramaIndex(1, 3, rows)
        )

        // 第一季第四集的下一集位于索引 1，不依赖原始排列位置。
        assertEquals(
            1,
            rules.nextDramaIndex(1, 4, rows)
        )

        // 第二季第三集只能选择第二季第四集。
        assertEquals(
            0,
            rules.nextDramaIndex(2, 3, rows)
        )

        // 第一季第五集不能自动串到第二季第一集。
        assertNull(
            rules.nextDramaIndex(1, 5, rows)
        )

        // 同季同集存在两个候选时停止自动选择。
        assertNull(
            rules.nextDramaIndex(
                1,
                3,
                rows + (1 to 4)
            )
        )

        // 缺少第四集时不能直接跳到第五集。
        assertNull(
            rules.nextDramaIndex(
                1,
                3,
                listOf(1 to 3, 1 to 5)
            )
        )

        // 其他季的同集号不可替代缺失的当前季集号。
        assertNull(
            rules.nextDramaIndex(
                1,
                3,
                listOf(2 to 4, 3 to 4)
            )
        )

        assertNull(rules.nextDramaIndex(0, 3, rows))
        assertNull(rules.nextDramaIndex(-1, 3, rows))
        assertNull(rules.nextDramaIndex(1, 0, rows))
        assertNull(rules.nextDramaIndex(1, -1, rows))
        assertNull(rules.nextDramaIndex(1, 3, emptyList()))

        // 禁止 Int.MAX_VALUE 加一后回绕。
        assertNull(
            rules.nextDramaIndex(
                1,
                Int.MAX_VALUE,
                listOf(1 to Int.MIN_VALUE)
            )
        )

        // 最大合法集号仍能被上一集选中。
        assertEquals(
            0,
            rules.nextDramaIndex(
                1,
                Int.MAX_VALUE - 1,
                listOf(1 to Int.MAX_VALUE)
            )
        )
    }

    /**
     * D-X12 验证三域来源准入、权限未知拦截及明确提示文案。
     */
    @Test
    fun sourceBlockReason_requiresConfirmedLegalPublicFreeSources() {
        // 合法公开免费短剧可以通过。
        assertNull(
            rules.sourceBlockReason(
                domain = "drama",
                legalPublic = true,
                free = true,
                restricted = false
            )
        )

        // 合法公开免费音乐必须由用户自备脚本提供。
        assertNull(
            rules.sourceBlockReason(
                domain = "music",
                legalPublic = true,
                free = true,
                restricted = false,
                userScript = true
            )
        )

        // 弹幕必须使用已确认的公开接口。
        assertNull(
            rules.sourceBlockReason(
                domain = "danmaku",
                legalPublic = true,
                free = true,
                restricted = false,
                publicApi = true
            )
        )

        assertEquals(
            "无法确认来源所属业务，已停止加载",
            rules.sourceBlockReason(
                domain = "unknown",
                legalPublic = true,
                free = true,
                restricted = false
            )
        )

        assertEquals(
            "未确认来源合法且公开，已停止加载",
            rules.sourceBlockReason(
                domain = "drama",
                legalPublic = null,
                free = true,
                restricted = false
            )
        )

        assertEquals(
            "仅支持已确认免费的公开内容",
            rules.sourceBlockReason(
                domain = "drama",
                legalPublic = true,
                free = false,
                restricted = false
            )
        )

        // 包括付费、会员及需要额外解密的短剧来源。
        assertEquals(
            "不支持付费、会员、需解密或访问条件不明的内容",
            rules.sourceBlockReason(
                domain = "drama",
                legalPublic = true,
                free = true,
                restricted = true
            )
        )

        assertEquals(
            "听歌仅支持用户自备脚本提供的公开免费内容",
            rules.sourceBlockReason(
                domain = "music",
                legalPublic = true,
                free = true,
                restricted = false,
                userScript = false
            )
        )

        assertEquals(
            "弹幕仅支持已确认的公开接口",
            rules.sourceBlockReason(
                domain = "danmaku",
                legalPublic = true,
                free = true,
                restricted = false,
                publicApi = false
            )
        )

        // 必须明确确认音乐脚本来源。
        assertNotNull(
            rules.sourceBlockReason(
                domain = "music",
                legalPublic = true,
                free = true,
                restricted = false,
                userScript = null
            )
        )

        // 必须明确确认弹幕接口公开。
        assertNotNull(
            rules.sourceBlockReason(
                domain = "danmaku",
                legalPublic = true,
                free = true,
                restricted = false,
                publicApi = null
            )
        )

        // 三域共同执行合法性、免费性和限制条件检查。
        for (domain in listOf("music", "drama", "danmaku")) {
            assertNotNull(
                rules.sourceBlockReason(
                    domain = domain,
                    legalPublic = false,
                    free = true,
                    restricted = false,
                    userScript = true,
                    publicApi = true
                )
            )

            assertNotNull(
                rules.sourceBlockReason(
                    domain = domain,
                    legalPublic = true,
                    free = null,
                    restricted = false,
                    userScript = true,
                    publicApi = true
                )
            )

            assertNotNull(
                rules.sourceBlockReason(
                    domain = domain,
                    legalPublic = true,
                    free = true,
                    restricted = null,
                    userScript = true,
                    publicApi = true
                )
            )

            assertNotNull(
                rules.sourceBlockReason(
                    domain = domain,
                    legalPublic = true,
                    free = true,
                    restricted = true,
                    userScript = true,
                    publicApi = true
                )
            )
        }
    }
}
