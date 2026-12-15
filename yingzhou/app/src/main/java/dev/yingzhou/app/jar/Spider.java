package com.github.catvod.crawler;

import android.content.Context;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import okhttp3.OkHttpClient;
import okhttp3.Dns;

/** Binary descriptors verified against BieCuiLe 1.2.0 and both real subscription DEX files. */
public class Spider {
    public String siteKey = "";
    protected SpiderApi spiderApi;
    public Spider() {}
    public void initApi(SpiderApi api) { this.spiderApi = api; }
    public void init(Context context) throws Exception {}
    public void init(Context context, String extend) throws Exception { init(context); }
    public static OkHttpClient client() { return HostNetwork.CLIENT; }
    public static Dns safeDns() { return Dns.SYSTEM; }
    private UnsupportedOperationException unsupported(String method) { return new UnsupportedOperationException("源未实现 " + method); }
    public String homeContent(boolean filter) throws Exception { throw unsupported("homeContent"); }
    public String homeVideoContent() throws Exception { throw unsupported("homeVideoContent"); }
    public String categoryContent(String tid,String pg,boolean filter,HashMap<String,String> extend) throws Exception { throw unsupported("categoryContent"); }
    public String detailContent(List<String> ids) throws Exception { throw unsupported("detailContent"); }
    public String searchContent(String key,boolean quick) throws Exception { throw unsupported("searchContent"); }
    public String searchContent(String key,boolean quick,String pg) throws Exception { if ("1".equals(pg)) return searchContent(key,quick); throw unsupported("searchContent pagination"); }
    public String playerContent(String flag,String id,List<String> vipFlags) throws Exception { throw unsupported("playerContent"); }
    public String liveContent(String url) throws Exception { throw unsupported("liveContent"); }
    public String action(String action) throws Exception { throw unsupported("action"); }
    public Object[] proxy(Map<String,String> params) throws Exception { throw unsupported("proxy"); }
    public Object[] proxyLocal(Map<String,String> params) throws Exception { return proxy(params); }
    public boolean isVideoFormat(String url) { return false; }
    public boolean manualVideoCheck() { return false; }
    public void cancelByTag() {}
    public void destroy() {}
    private static final class HostNetwork { static final OkHttpClient CLIENT = new OkHttpClient.Builder().build(); }
}
