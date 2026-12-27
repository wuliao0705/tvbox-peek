package com.github.catvod.crawler;

import android.content.Context;
import java.io.ByteArrayInputStream;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import okhttp3.OkHttpClient;
import okhttp3.Dns;
import com.google.gson.JsonArray;

/**
 * Host side of the CatVod spider contract, with FongMi CatVodSpider semantics:
 * a spider that does not override a content method yields an empty result,
 * it does not fail. Guard-packaged jars (e.g. the aiwex config) delegate every
 * call to an inner spider; sites whose inner spider leaves detailContent (or
 * home/category/search/player) unimplemented must surface as "empty", exactly
 * as in PeekPro/FongMi, instead of UnsupportedOperationException.
 * Binary descriptors verified against BieCuiLe 1.2.0 and both real subscription DEX files.
 */
public class Spider {
    public String siteKey = "";
    /** FongMi host ABI: spiders read the application context from here. */
    public static Context mContext;
    /** FongMi host ABI: empty-result marker some spiders return/compare. */
    public static String empty = "";
    protected SpiderApi spiderApi;
    public Spider() {}
    public void initApi(SpiderApi api) { this.spiderApi = api; }
    // Host-service delegators: some jars call these on the Spider base instead of
    // spiderApi.*; without them such jars die with NoSuchMethodError.
    public String multiReq(JsonArray requests) { return spiderApi.multiReq(requests); }
    public String webParse(String url, String headers) { return spiderApi.webParse(url, headers); }
    public String getAddress(boolean local) { return spiderApi.getAddress(local); }
    public String getPort() { return spiderApi.getPort(); }
    public void init(Context context) throws Exception {}
    public void init(Context context, String extend) throws Exception { init(context); }
    public static OkHttpClient client() { return HostNetwork.CLIENT; }
    public static Dns safeDns() { return Dns.SYSTEM; }
    /** Proxy URL in the shape JarProxyRegistry.normalize rewrites to the local gateway. */
    public String proxyUrl() { return proxyUrl(Collections.emptyMap(), true); }
    public String proxyUrl(Map<String, String> params) { return proxyUrl(params, true); }
    public String proxyUrl(Map<String, String> params, boolean local) {
        StringBuilder url = new StringBuilder("proxy://?do=jar");
        if (params != null) {
            for (Map.Entry<String, String> entry : params.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) continue;
                if (entry.getKey().equals("do") || entry.getKey().equals("siteKey")) continue;
                url.append('&').append(encode(entry.getKey())).append('=').append(encode(entry.getValue()));
            }
        }
        return url.toString();
    }
    private static String encode(String value) {
        try { return URLEncoder.encode(value, "UTF-8"); }
        catch (UnsupportedEncodingException e) { return value; }
    }
    public String homeContent(boolean filter) throws Exception { return "{\"class\":[]}"; }
    public String homeVideoContent() throws Exception { return "{\"list\":[]}"; }
    public String categoryContent(String tid, String pg, boolean filter, HashMap<String, String> extend) throws Exception { return "{\"list\":[]}"; }
    public String detailContent(List<String> ids) throws Exception { return "{\"list\":[]}"; }
    public String searchContent(String key, boolean quick) throws Exception { return "{\"list\":[]}"; }
    /** Paged search falls back to the unpaged override, as in classic CatVodSpider. */
    public String searchContent(String key, boolean quick, String pg) throws Exception { return searchContent(key, quick); }
    public String playerContent(String flag, String id, List<String> vipFlags) throws Exception { return "{}"; }
    public String liveContent(String url) throws Exception { return ""; }
    public String action(String action) throws Exception { return "{}"; }
    public Object[] proxy(Map<String, String> params) throws Exception {
        return new Object[]{404, "text/plain", new ByteArrayInputStream(new byte[0])};
    }
    public Object[] proxyLocal(Map<String, String> params) throws Exception { return proxy(params); }
    public boolean isVideoFormat(String url) { return false; }
    public boolean manualVideoCheck() { return false; }
    public void cancelByTag() {}
    public void destroy() {}
    private static final class HostNetwork { static final OkHttpClient CLIENT = new OkHttpClient.Builder().build(); }
}
