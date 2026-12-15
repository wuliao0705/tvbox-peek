package dev.yingzhou.app.reader.legado.runtime;

/** A wall-clock limit plus time spent outside the blocking transport. Same clock for JS and Java. */
final class RuleClock {
    private static final long MS = 1_000_000L;
    private final long started, wall, active;
    private long waited;
    RuleClock(long start, boolean chapter) {
        started=start;
        active=20_000*MS;
        // Wall stays at the current line's 55s for chapter and non-chapter alike:
        // the bundle's 42s/20s would eat the 30s per-request cap (Fanqie) and
        // truncate deep nextPageUrl walks. Script runaway is bounded by the
        // 20s active (non-transport) budget instead. `chapter` is kept for the
        // caller's timeout wording and future tuning.
        wall=55_000*MS;
    }
    void transport(long before, long after) {
        waited=Math.min(wall, waited+Math.max(0L,after-before));
    }
    boolean expired(long now){return now-started>=wall || now-started-waited>=active;}
    boolean wallExpired(long now){return now-started>=wall && waited>0;}
    int remainingMillis(long now){return (int)Math.max(0L,(wall-(now-started))/MS);}
}
