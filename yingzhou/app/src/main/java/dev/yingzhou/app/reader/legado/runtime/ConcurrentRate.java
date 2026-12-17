package dev.yingzhou.app.reader.legado.runtime;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * concurrentRate 节流（Archive 语义，独立实现）：
 * "1000" = 相邻请求最小间隔 1000ms；"10/60000" = 60 秒窗口内最多 10 次。
 * 纯逻辑：reserve(now) 返回须等待的毫秒并预占名额，调用方负责 sleep，
 * 等待超过自身预算时由调用方诚实失败，绝不无界排队。
 * 数值有界钳制：间隔/窗口 ≤60s、窗口次数 1..1000，坏格式视为不限流。
 */
final class ConcurrentRate {
    private final int maxInWindow;   // 1 = 纯间隔模式
    private final long windowMillis;
    private final Deque<Long> starts = new ArrayDeque<>();

    private ConcurrentRate(int maxInWindow, long windowMillis) {
        this.maxInWindow = maxInWindow;
        this.windowMillis = windowMillis;
    }

    /** 解析 concurrentRate（字符串或数字形态由调用方先转字符串）；无效返回 null。
     *  288 源长尾形态："1200ms"（爱丽丝全站）带单位后缀，旧解析整串失败=不限流，
     *  源站按无节流打容易触发风控；"2/60s" 窗口秒单位同理换算。 */
    static ConcurrentRate parse(String raw) {
        if (raw == null) return null;
        String value = raw.trim();
        if (value.isEmpty()) return null;
        try {
            int slash = value.indexOf('/');
            if (slash < 0) {
                long interval = millis(value);
                if (interval <= 0) return null;
                return new ConcurrentRate(1, Math.min(interval, 60_000L));
            }
            int count = Integer.parseInt(value.substring(0, slash).trim());
            long window = millis(value.substring(slash + 1).trim());
            if (count <= 0 || window <= 0) return null;
            return new ConcurrentRate(Math.min(count, 1000), Math.min(window, 60_000L));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 毫秒数解析：裸数字=毫秒，"1200ms"=毫秒，"60s"=秒×1000；坏格式抛 NumberFormatException。 */
    private static long millis(String value) {
        String v = value.trim().toLowerCase(java.util.Locale.ROOT);
        double factor = 1;
        if (v.endsWith("ms")) v = v.substring(0, v.length() - 2).trim();
        else if (v.endsWith("s")) { v = v.substring(0, v.length() - 1).trim(); factor = 1000; }
        return Math.round(Double.parseDouble(v) * factor);
    }

    /**
     * 预占一次请求名额，返回距可发时刻的等待毫秒（0=立即）。
     * 预占时刻按计划发出时刻记账，多线程并发预占自动排队不超发。
     */
    synchronized long reserve(long nowMillis) {
        while (!starts.isEmpty() && starts.peekFirst() <= nowMillis - windowMillis)
            starts.removeFirst();
        long start = nowMillis;
        if (starts.size() >= maxInWindow) {
            // 第 (size-max+1) 个旧请求滑出窗口后才有名额。
            int index = starts.size() - maxInWindow;
            long pivot = 0;
            int i = 0;
            for (long t : starts) { if (i++ == index) { pivot = t; break; } }
            start = Math.max(nowMillis, pivot + windowMillis);
        }
        starts.addLast(start);
        // 只保留窗口内与未来预占，避免长会话无界增长。
        while (starts.size() > maxInWindow + 64) starts.removeFirst();
        return start - nowMillis;
    }
}
