package dev.yingzhou.app.reader.legado.runtime;

/**
 * Synchronous UI bridge for source scripts (Archive java.startBrowserAwait /
 * java.webView / java.getVerificationCode semantics, independently written).
 *
 * The Rhino call blocks on its IO thread until the user finishes the page;
 * the returned value becomes the JS call's return value in the SAME script
 * invocation, so verification flows resume instead of dying with UiRequired.
 * Implementations must be single-flight, time-bounded and interruptible:
 * thread interruption (coroutine cancellation) must abort the wait.
 *
 * Return contract by type:
 *   startBrowserAwait   -> Boolean (true = user completed/saved, false = cancelled)
 *   webView / webview   -> String  (page JS result, "" when cancelled)
 *   getVerificationCode -> String  (code typed by the user, "" when cancelled)
 */
public interface UiAwaitHandler {
    Object await(String sourceId, String type, String url, String title,
                 String html, String webJs, String config) throws Exception;
}
