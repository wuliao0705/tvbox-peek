package dev.yingzhou.app.reader.legado.runtime;

/** A wall-clock limit plus time spent outside the blocking transport. Same clock for JS and Java. */
final class RuleClock {
    private static final long MS = 1_000_000L;
    private final long started, wall, active;
    private long waited;
    // Time blocked waiting for the user (startBrowserAwait / webView /
    // verification code) is neither wall nor active budget: a human solving
    // a captcha must not eat the script's 55s/20s allowance. The await
    // handler itself is time-bounded, so this cannot hang forever.
    private long uiWaited;
    private long uiPauseStart;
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
    synchronized void pauseForUi(long now) {
        if (uiPauseStart==0L) uiPauseStart=now;
    }
    synchronized void resumeFromUi(long now) {
        if (uiPauseStart!=0L) {
            uiWaited+=Math.max(0L,now-uiPauseStart);
            uiPauseStart=0L;
        }
    }
    private long effective(long now) {
        long paused=uiWaited+(uiPauseStart!=0L?Math.max(0L,now-uiPauseStart):0L);
        return now-started-paused;
    }
    boolean expired(long now){long e=effective(now);return e>=wall || e-waited>=active;}
    boolean wallExpired(long now){return effective(now)>=wall && waited>0;}
    int remainingMillis(long now){return (int)Math.max(0L,(wall-effective(now))/MS);}
}
