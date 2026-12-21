package io.nekohasekai.sagernet.ui;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.URL;
import java.util.Collections;
import java.util.Enumeration;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.HttpsURLConnection;

/**
 * 澄流第一版真实网络体检入口。作者：无聊。
 * 代理核心仍由原始 NekoBox service 提供；本 Activity 只负责 UI 与诊断。
 */
public final class ChengliuDiagnosticsActivity extends Activity {
    private WebView webView;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private Future<?> running;

    @Override
    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        webView = new WebView(this);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(false);
        settings.setAllowFileAccess(true);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowContentAccess(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setTextZoom(100);
        webView.setWebViewClient(new WebViewClient());
        webView.addJavascriptInterface(new DiagnosticBridge(this), "AndroidDiag");
        setContentView(webView);
        webView.loadUrl("file:///android_asset/chengliu.html");
    }

    @Override
    protected void onDestroy() {
        if (running != null) running.cancel(true);
        executor.shutdownNow();
        if (webView != null) {
            webView.removeJavascriptInterface("AndroidDiag");
            webView.destroy();
        }
        super.onDestroy();
    }

    private void openOriginalCore() {
        try {
            Intent intent = new Intent(this, MainActivity.class);
            startActivity(intent);
        } catch (Throwable t) {
            sendEvent("core", "原代理核心入口不可用：" + safeMessage(t));
        }
    }

    private void startDiagnostics() {
        if (running != null && !running.isDone()) {
            sendEvent("status", "检测正在进行中");
            return;
        }
        sendEvent("status", "正在采集网络路径、出口和 DNS 状态…");
        running = executor.submit(new Runnable() {
            @Override public void run() {
                JSONObject result = collectDiagnostics();
                sendResult(result);
            }
        });
    }

    private JSONObject collectDiagnostics() {
        JSONObject out = new JSONObject();
        long started = SystemClock.elapsedRealtime();
        try {
            JSONObject net = collectNetwork();
            out.put("network", net);
            sendEvent("status", "网络接口已读取，正在检测出口地址…");

            HttpResult v4 = get("https://api.ipify.org?format=json", 8000, 4096);
            HttpResult v6 = get("https://api6.ipify.org?format=json", 7000, 4096);
            out.put("ipv4", publicIp(v4));
            out.put("ipv6", publicIp(v6));
            sendEvent("status", "出口已读取，正在采样 HTTPS 延迟…");

            HttpResult latency = get("https://www.google.com/generate_204", 8000, 1024);
            JSONObject latencyJson = new JSONObject();
            latencyJson.put("status", latency.error == null ? "ok" : "failed");
            latencyJson.put("code", latency.code);
            latencyJson.put("ms", latency.elapsedMs);
            latencyJson.put("error", latency.error == null ? JSONObject.NULL : latency.error);
            out.put("latency", latencyJson);
            sendEvent("status", "正在进行轻量吞吐采样…");

            out.put("speed", speedSample());
            sendEvent("status", "正在核对 IP 风险来源与解析路径…");
            out.put("reputation", reputation(v4));
            out.put("dns", dnsAssessment(net));
            out.put("elapsedMs", SystemClock.elapsedRealtime() - started);
            out.put("schemaVersion", 1);
            out.put("source", "chengliu-native-diagnostic-v1");
        } catch (Throwable t) {
            try {
                out.put("fatal", safeMessage(t));
                out.put("schemaVersion", 1);
            } catch (Throwable ignored) { }
        }
        return out;
    }

    private JSONObject collectNetwork() throws org.json.JSONException {
        JSONObject o = new JSONObject();
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        Network active = Build.VERSION.SDK_INT >= 23 && cm != null ? cm.getActiveNetwork() : null;
        try {
            NetworkCapabilities caps = Build.VERSION.SDK_INT >= 21 && active != null && cm != null ? cm.getNetworkCapabilities(active) : null;
            String transport = "unknown";
            if (caps != null) {
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) transport = "VPN";
                else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) transport = "Wi-Fi";
                else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) transport = "移动网络";
                else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) transport = "以太网";
                o.put("validated", caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED));
                o.put("metered", !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED));
            }
            o.put("transport", transport);
        } catch (Throwable t) { o.put("transport", "unknown"); }

        JSONArray dns = new JSONArray();
        LinkProperties lp = active == null || cm == null ? null : cm.getLinkProperties(active);
        if (lp != null) {
            for (InetAddress address : lp.getDnsServers()) dns.put(address.getHostAddress());
            if (Build.VERSION.SDK_INT >= 28) {
                o.put("privateDnsActive", lp.isPrivateDnsActive());
                String name = lp.getPrivateDnsServerName();
                o.put("privateDnsName", name == null ? JSONObject.NULL : name);
            }
            o.put("domains", lp.getDomains() == null ? JSONObject.NULL : lp.getDomains());
        }
        o.put("dnsServers", dns);
        JSONArray local = new JSONArray();
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            if (interfaces != null) for (NetworkInterface ni : Collections.list(interfaces)) {
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a.isLoopbackAddress() || a.isLinkLocalAddress()) continue;
                    boolean v6 = a instanceof Inet6Address;
                    JSONObject item = new JSONObject();
                    item.put("family", v6 ? "IPv6" : "IPv4");
                    item.put("address", v6 ? "present" : "present");
                    item.put("interface", ni.getName());
                    local.put(item);
                }
            }
        } catch (Throwable ignored) { }
        o.put("localAddresses", local);
        return o;
    }

    private JSONObject dnsAssessment(JSONObject network) throws org.json.JSONException {
        JSONObject o = new JSONObject();
        try {
            JSONArray servers = network.optJSONArray("dnsServers");
            boolean privateDns = network.optBoolean("privateDnsActive", false);
            o.put("status", "inconclusive");
            o.put("label", "证据不足");
            o.put("reason", privateDns
                    ? "系统 Private DNS 已启用；应用无法仅凭本地字段证明所有应用解析都经过代理。"
                    : "已读取系统解析器，但未部署权威 nonce 探针；不能把解析器地址差异当作泄露结论。");
            o.put("authoritativeProbe", false);
            o.put("observedDnsServers", servers == null ? new JSONArray() : servers);
            o.put("querySample", resolveSample());
        } catch (Throwable t) {
            o.put("status", "unknown");
            o.put("label", "未读取");
            o.put("reason", safeMessage(t));
        }
        return o;
    }

    private JSONObject resolveSample() throws org.json.JSONException {
        JSONObject o = new JSONObject();
        long t = SystemClock.elapsedRealtime();
        try {
            InetAddress.getAllByName("connectivitycheck.gstatic.com");
            o.put("status", "resolved");
            o.put("ms", SystemClock.elapsedRealtime() - t);
        } catch (Throwable e) {
            o.put("status", "failed");
            o.put("ms", SystemClock.elapsedRealtime() - t);
            o.put("error", safeMessage(e));
        }
        return o;
    }

    private JSONObject publicIp(HttpResult r) throws org.json.JSONException {
        JSONObject o = new JSONObject();
        try {
            o.put("status", r.error == null ? "ok" : "failed");
            o.put("value", r.error == null ? extractIp(r.body) : JSONObject.NULL);
            o.put("code", r.code);
            o.put("ms", r.elapsedMs);
            if (r.error != null) o.put("error", r.error);
        } catch (Throwable ignored) { }
        return o;
    }

    private String extractIp(String body) {
        if (body == null) return "";
        Matcher m = Pattern.compile("\\b(?:[0-9]{1,3}\\.){3}[0-9]{1,3}\\b|[0-9a-fA-F:]{3,}").matcher(body);
        return m.find() ? m.group() : body.trim();
    }

    private JSONObject speedSample() throws org.json.JSONException {
        JSONObject o = new JSONObject();
        HttpResult r = get("https://speed.cloudflare.com/__down?bytes=1048576", 10000, 1048576);
        try {
            o.put("downloadStatus", r.error == null ? "sampled" : "failed");
            o.put("downloadBytes", r.bytes);
            o.put("downloadMbps", mbps(r.bytes, r.elapsedMs));
            o.put("downloadMs", r.elapsedMs);
            o.put("downloadError", r.error == null ? JSONObject.NULL : r.error);
            o.put("uploadStatus", "skipped");
            o.put("uploadReason", "第一版默认不自动上传数据，避免移动网络产生隐性流量；可在设置中显式开启。");
        } catch (Throwable ignored) { }
        return o;
    }

    private double mbps(long bytes, long ms) {
        if (bytes <= 0 || ms <= 0) return 0.0;
        return Math.round((bytes * 8.0 / (ms / 1000.0) / 1000000.0) * 10.0) / 10.0;
    }

    private JSONObject reputation(HttpResult knownIp) throws org.json.JSONException {
        JSONObject o = new JSONObject();
        String source = "my.ippure.com";
        HttpResult r = get("https://my.ippure.com/v1/info", 10000, 262144);
        try {
            o.put("source", source);
            o.put("status", r.error == null ? "ok" : "failed");
            if (r.error != null) {
                o.put("label", "未获取");
                o.put("error", r.error);
                return o;
            }
            JSONObject j = new JSONObject(r.body == null ? "{}" : r.body);
            o.put("ip", j.optString("ip", extractIp(knownIp.body)));
            o.put("asn", j.opt("asn"));
            o.put("country", j.optString("country", ""));
            o.put("isResidential", j.opt("isResidential"));
            o.put("fraudScore", j.opt("fraudScore"));
            o.put("label", "来源结果");
            o.put("disclaimer", "单一来源风险字段，不是100%纯净保证。");
        } catch (Throwable t) {
            o.put("status", "failed");
            o.put("label", "响应无法解析");
            o.put("error", safeMessage(t));
        }
        return o;
    }

    private HttpResult get(String address, int timeout, int maxBytes) {
        HttpURLConnection c = null;
        long start = SystemClock.elapsedRealtime();
        try {
            URL url = new URL(address);
            c = (HttpURLConnection) url.openConnection();
            c.setConnectTimeout(timeout);
            c.setReadTimeout(timeout);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("Accept", "application/json,text/plain,*/*");
            c.setRequestProperty("User-Agent", "Chengliu/0.1 Android network diagnostic");
            int code = c.getResponseCode();
            InputStream input = code >= 400 ? c.getErrorStream() : c.getInputStream();
            byte[] data = readLimited(input, maxBytes);
            return new HttpResult(code, SystemClock.elapsedRealtime() - start, data.length, new String(data, "UTF-8"), null);
        } catch (Throwable e) {
            return new HttpResult(-1, SystemClock.elapsedRealtime() - start, 0, "", safeMessage(e));
        } finally { if (c != null) c.disconnect(); }
    }

    private byte[] readLimited(InputStream input, int max) throws Exception {
        if (input == null) return new byte[0];
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192]; int total = 0; int n;
        while ((n = input.read(buf)) != -1 && total < max) { int take = Math.min(n, max - total); out.write(buf, 0, take); total += take; }
        input.close(); return out.toByteArray();
    }

    private String safeMessage(Throwable t) { String s = t.getMessage(); return t.getClass().getSimpleName() + (s == null ? "" : ": " + s); }

    private void sendEvent(final String kind, final String message) {
        if (webView == null) return;
        final String json = JSONObject.quote(message);
        webView.post(new Runnable() { @Override public void run() { webView.evaluateJavascript("window.NativeDiag&&NativeDiag.onEvent(" + JSONObject.quote(kind) + "," + json + ")", null); } });
    }

    private void sendResult(final JSONObject result) {
        if (webView == null) return;
        final String json = JSONObject.quote(result.toString());
        webView.post(new Runnable() { @Override public void run() { webView.evaluateJavascript("window.NativeDiag&&NativeDiag.onResult(" + json + ")", null); } });
    }

    private static final class HttpResult {
        final int code; final long elapsedMs; final long bytes; final String body; final String error;
        HttpResult(int code, long elapsedMs, long bytes, String body, String error) { this.code=code;this.elapsedMs=elapsedMs;this.bytes=bytes;this.body=body;this.error=error; }
    }

    public final class DiagnosticBridge {
        private final Context context;
        DiagnosticBridge(Context c) { context=c; }
        @JavascriptInterface public void run() { startDiagnostics(); }
        @JavascriptInterface public void cancel() { if (running != null) running.cancel(true); sendEvent("status", "检测已取消"); }
        @JavascriptInterface public void openCore() { runOnUiThread(new Runnable() { @Override public void run() { openOriginalCore(); } }); }
        @JavascriptInterface public String version() { return "native-diagnostic-v1"; }
    }
}
