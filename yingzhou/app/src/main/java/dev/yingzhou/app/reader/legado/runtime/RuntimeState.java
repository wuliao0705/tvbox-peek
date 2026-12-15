package dev.yingzhou.app.reader.legado.runtime;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Collections;

/** Injected account boundary. Implementations must key every value by source and cookies by origin. */
public interface RuntimeState {
    String get(String source, String key);
    void put(String source, String key, String value);
    String variable(String source);
    void setVariable(String source, String value);
    String loginInfo(String source);
    void putLoginInfo(String source, String json);
    String loginHeaders(String source);
    void putLoginHeader(String source, String json);
    String cookie(String source, String url);
    void setCookie(String source, String url, String value);
    void removeCookie(String source, String url);
    Map<String, String> headersFor(String source, String url);

    /** Test-only replacement; production supplies the encrypted account store adapter. */
    final class Memory implements RuntimeState {
        private final Map<String,String> data = new ConcurrentHashMap<>();
        private String key(String source,String name) { return source.length()+":"+source+":"+name; }
        public String get(String s,String k) { return data.getOrDefault(key(s,k), ""); }
        public void put(String s,String k,String v) { data.put(key(s,k),v == null ? "" : v); }
        public String variable(String s) { return get(s,"\u0000variable"); }
        public void setVariable(String s,String v) { put(s,"\u0000variable",v); }
        public String loginInfo(String s) { return get(s,"\u0000login"); }
        public void putLoginInfo(String s,String v) { put(s,"\u0000login",v); }
        public String loginHeaders(String s) { return get(s,"\u0000headers"); }
        public void putLoginHeader(String s,String v) { put(s,"\u0000headers",v); }
        public String cookie(String s,String u) { return get(s,"\u0000cookie:"+RuntimeHttp.origin(u)); }
        public void setCookie(String s,String u,String v) { put(s,"\u0000cookie:"+RuntimeHttp.origin(u),v); }
        public void removeCookie(String s,String u) { setCookie(s,u,""); }
        public Map<String,String> headersFor(String s,String u) { return Collections.emptyMap(); }
    }
}
