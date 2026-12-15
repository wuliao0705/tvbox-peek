package com.github.catvod.crawler;

/** Do not leak plugin URLs, query credentials or response bodies into system logs. */
public class SpiderDebug {
    public SpiderDebug() {}
    public static void log(String message) { android.util.Log.d("CatVod", "plugin diagnostic (redacted)"); }
    public static void log(Throwable error) { android.util.Log.w("CatVod", error == null ? "plugin error" : error.getClass().getSimpleName()); }
    public static void log(String tag, String format, Object... args) { log(format); }
}
