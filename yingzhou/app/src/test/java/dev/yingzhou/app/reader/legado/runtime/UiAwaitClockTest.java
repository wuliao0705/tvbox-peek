package dev.yingzhou.app.reader.legado.runtime;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** G组：用户验证等待不吃脚本预算（RuleClock 暂停计费）。 */
public class UiAwaitClockTest {
    private static final long MS = 1_000_000L;

    @Test public void uiWaitDoesNotEatBudget() {
        RuleClock clock = new RuleClock(0L, false);
        // 10s 脚本运行后开始等用户，等了 5 分钟。
        clock.pauseForUi(10_000L * MS);
        assertFalse(clock.expired(310_000L * MS));
        clock.resumeFromUi(310_000L * MS);
        // 恢复后有效时间仍是 10s，未超 20s 活跃预算。
        assertFalse(clock.expired(315_000L * MS));
        // 再跑 15s 有效时间（共 25s > 20s 活跃）应过期。
        assertTrue(clock.expired(325_000L * MS));
    }

    @Test public void doublePauseResumeIsIdempotent() {
        RuleClock clock = new RuleClock(0L, false);
        clock.pauseForUi(1_000L * MS);
        clock.pauseForUi(2_000L * MS);
        clock.resumeFromUi(61_000L * MS);
        clock.resumeFromUi(62_000L * MS);
        assertFalse(clock.expired(62_000L * MS));
        assertTrue(clock.remainingMillis(62_000L * MS) > 50_000);
    }
}
