package dev.yingzhou.app.reader.legado.runtime;

import org.json.JSONObject;
import java.net.*;
import java.io.*;
import java.nio.charset.Charset;
import java.util.*;

/** Bounded ordinary HTTP only. No WebView, device API, file URL, TLS bypass, or global cookie jar. */
public final class RuntimeHttp {
    public static final int MAX_BODY = 2 * 1024 * 1024;
    public interface Transport { Response execute(Request request) throws Exception; }
    public static final class Request {
        public final String url, method, body, charset;
        public final Map<String,String> headers;
        public final int timeoutMillis;
        public final Set<String> stopUrls;
        public Request(String u,String m,String b,String c,Map<String,String> h,int t,Set<String> stops) {
            url=checkedUrl(u); method=m; body=b; charset=c; headers=Collections.unmodifiableMap(new LinkedHashMap<>(h));
            timeoutMillis=Math.max(100,Math.min(30000,t)); stopUrls=stops;
        }
    }
    public static final class Response {
        public final String url, body;
        public final int code;
        public final Map<String,List<String>> headers;
        /** Exact response octets are retained for Legado UrlOption.type byte contracts. */
        public final byte[] bytes;
        public Response(String u,int c,String b,Map<String,List<String>> h) {
            this(u,c,b == null ? new byte[0] : b.getBytes(java.nio.charset.StandardCharsets.UTF_8),b,h);
        }
        public Response(String u,int c,byte[] raw,String decoded,Map<String,List<String>> h) {
            url=u != null && u.startsWith("data:") && u.length()<=4*MAX_BODY && u.indexOf('\n')<0 && u.indexOf('\r')<0 ? u : checkedUrl(u); code=c; body=decoded == null ? "" : decoded; headers=h == null ? Collections.emptyMap() : h;
            bytes=raw == null ? new byte[0] : raw.clone();
            if(body.length()>MAX_BODY || bytes.length>MAX_BODY) throw new IllegalArgumentException("响应正文过大");
        }
    }
    public static String origin(String value) {
        try { URI u=new URI(checkedUrl(value)); int p=u.getPort(); return u.getScheme().toLowerCase(Locale.ROOT)+"://"+u.getHost().toLowerCase(Locale.ROOT)+((p<0 || (p==80&&u.getScheme().equalsIgnoreCase("http")) || (p==443&&u.getScheme().equalsIgnoreCase("https"))) ? "" : ":"+p); }
        catch(Exception e) { throw new IllegalArgumentException("HTTP 地址无效"); }
    }
    public static String checkedUrl(String value) {
        try {
            if(value == null || value.length()>16384 || value.indexOf('\n')>=0 || value.indexOf('\r')>=0) throw new Exception();
            URI u=new URI(value.trim()); String s=u.getScheme();
            if(s==null || !(s.equalsIgnoreCase("http")||s.equalsIgnoreCase("https")) || u.getHost()==null || u.getRawUserInfo()!=null) throw new Exception();
            String host=u.getHost().toLowerCase(Locale.ROOT); if(host.startsWith("[")&&host.endsWith("]")) host=host.substring(1,host.length()-1);
            if(host.equals("localhost")||host.endsWith(".localhost")||host.equals("metadata.google.internal")||host.equals("0")) throw new Exception();
            // DNS resolution and address checks also happen in the actual network transport.
            if(host.matches("[0-9.]+") || host.indexOf(':')>=0) for(InetAddress a:InetAddress.getAllByName(host)) checkAddress(a);
            String ascii=u.toASCIIString();int hash=ascii.indexOf('#');return hash<0?ascii:ascii.substring(0,hash);
        } catch(Exception e) { throw new IllegalArgumentException("仅允许普通公开 HTTP 地址"); }
    }
    public static boolean isBlockedAddress(InetAddress a) {
        byte[] b=a.getAddress();
        return a.isAnyLocalAddress()||a.isLoopbackAddress()||a.isLinkLocalAddress()||a.isSiteLocalAddress()||a.isMulticastAddress() || (b.length==16&&(b[0]&254)==252) || (b.length==4&&((b[0]&255)==0 || (b[0]&255)>=224 || ((b[0]&255)==100 && (b[1]&255)>=64 && (b[1]&255)<=127)));
    }
    public static void checkAddress(InetAddress a) {
        if(isBlockedAddress(a)) throw new IllegalArgumentException("不允许访问本地或私有网络");
    }
    /** Phone DNS often returns a private/ULA address beside public ones; keep the public set instead of failing every source. */
    public static List<InetAddress> publicAddresses(List<InetAddress> addresses) {
        List<InetAddress> out=new ArrayList<>();
        for(InetAddress a:addresses) if(!isBlockedAddress(a)) out.add(a);
        // Phones often get a global IPv6 address with no working IPv6 route; OkHttp tries
        // addresses in order and one dead IPv6 connect can eat the whole request budget.
        out.sort(Comparator.comparingInt(a -> a.getAddress().length));
        if(out.isEmpty()) throw new IllegalArgumentException("不允许访问本地或私有网络");
        return out;
    }
    /** Inline Legado data envelope: data:;base64,... / data:application/json;base64,...
     *  and aggregate identity envelopes data:<token>;base64,... (gydetail/susan/...).
     *  The envelope carries book/toc/chapter identity; it is not a network URL and
     *  must be preserved verbatim, including beside a ,{options} suffix. */
    private static final java.util.regex.Pattern INLINE_DATA=java.util.regex.Pattern.compile(
        "(?is)data:(?:[A-Za-z0-9!#$&^_.+\\-/]+(?:;[A-Za-z0-9\\-]+=[^;,]+)*;base64"
        +"|(?:application/json|text/plain)?(?:;charset=[^;,]+)?(?:;base64)?),.*");
    public static boolean isInlineData(String ref) {
        if(ref==null) return false;
        String v=ref.trim();
        return v.length()<=4*MAX_BODY && v.indexOf('\n')<0 && v.indexOf('\r')<0
            && INLINE_DATA.matcher(v).matches();
    }
    /**
     * Loose URL-options parsing: strict JSON first, then a JS object literal
     * ({'method':'POST'}, {type:"x"}, trailing commas, bare-word values).
     * Returns null instead of throwing so callers can degrade to the pure URL.
     */
    public static JSONObject parseOptions(String text) {
        if(text==null) return null;
        String v=text.trim();
        if(!v.startsWith("{")||!v.endsWith("}")) return null;
        try { return new JSONObject(v); } catch(Exception ignored) { }
        try { return new JSONObject(looseJson(v)); } catch(Exception e) { return null; }
    }
    /** Rewrite a JS object literal into JSON text; strings keep JS escape semantics. */
    static String looseJson(String v) {
        StringBuilder out=new StringBuilder(v.length()+16);
        char prev=0;
        for(int i=0;i<v.length();i++) {
            char c=v.charAt(i);
            if(c=='"') { // copy double-quoted string verbatim
                out.append(c); i++;
                while(i<v.length()) { char d=v.charAt(i); out.append(d); i++;
                    if(d=='\\'&&i<v.length()) { out.append(v.charAt(i)); i++; }
                    else if(d=='"') break; }
                i--; prev='"'; continue;
            }
            if(c=='\'') { // single-quoted JS string -> JSON string
                out.append('"'); i++;
                while(i<v.length()) { char d=v.charAt(i); i++;
                    if(d=='\'') break;
                    if(d=='\\'&&i<v.length()) { char e=v.charAt(i); i++;
                        switch(e) { case '\'': out.append('\''); break;
                            case '"': out.append("\\\""); break;
                            case '\\': out.append("\\\\"); break;
                            case 'n': out.append("\\n"); break;
                            case 'r': out.append("\\r"); break;
                            case 't': out.append("\\t"); break;
                            case 'b': out.append("\\b"); break;
                            case 'f': out.append("\\f"); break;
                            case 'u': out.append("\\u"); break;
                            default: out.append(e); break; }
                    } else if(d=='"') out.append("\\\"");
                    else if(d<0x20) out.append(String.format(Locale.ROOT,"\\u%04x",(int)d));
                    else out.append(d); }
                out.append('"'); prev='"'; continue;
            }
            if(Character.isWhitespace(c)) { out.append(c); continue; }
            if(c==',') { // drop trailing commas before } or ]
                int j=i+1; while(j<v.length()&&Character.isWhitespace(v.charAt(j))) j++;
                if(j<v.length()&&(v.charAt(j)=='}'||v.charAt(j)==']')) continue;
                out.append(c); prev=c; continue;
            }
            if(Character.isLetter(c)||c=='_'||c=='$') {
                int j=i; while(j<v.length()&&(Character.isLetterOrDigit(v.charAt(j))
                        ||"_$.-/+".indexOf(v.charAt(j))>=0)) j++;
                String token=v.substring(i,j);
                int k=j; while(k<v.length()&&Character.isWhitespace(v.charAt(k))) k++;
                boolean key=k<v.length()&&v.charAt(k)==':'&&(prev=='{'||prev==',');
                boolean bareValue=(prev==':'||prev=='['||(prev==','&&!(k<v.length()&&v.charAt(k)==':')))
                    &&!token.equals("true")&&!token.equals("false")&&!token.equals("null");
                if(key||bareValue) out.append('"').append(token).append('"');
                else out.append(token);
                prev=token.charAt(token.length()-1); i=j-1; continue;
            }
            out.append(c); prev=c;
        }
        return out.toString();
    }
    /**
     * Split a Legado wire spec into {head, optionsJsonOrNull}. The options tail
     * must loose-parse to the end of the string; the earliest such ,{ wins, so a
     * ,{ inside an options body string or a data: JSON payload is not mistaken
     * for the options boundary. Options are returned normalized to strict JSON.
     */
    public static String[] splitSpec(String spec) {
        if(spec==null) return new String[]{"",null};
        String v=spec.trim();
        java.util.regex.Matcher m=java.util.regex.Pattern.compile(",\\s*\\{").matcher(v);
        while(m.find()) {
            String head=v.substring(0,m.start()).trim();
            // data:<meta>,{...} — the payload comma has not been reached yet.
            if(head.isEmpty()||head.matches("(?is)data:[^,]*")) continue;
            JSONObject options=parseOptions(v.substring(m.start()+1).trim());
            if(options!=null) return new String[]{head,options.toString()};
        }
        return new String[]{v,null};
    }
    public static String join(String base,String ref) {
        String r=ref==null?"":ref.trim();
        if(isInlineData(r)) return r;
        String[] refParts=splitSpec(r);
        if(refParts[1]!=null) r=refParts[0];
        if(isInlineData(r)) return r;
        try {
            String b=base==null?"":base.trim();
            String[] baseParts=splitSpec(b);
            if(baseParts[1]!=null) b=baseParts[0];
            if(isInlineData(b)) return checkedUrl(encodeRef(r));
            return checkedUrl(new URI(encodeRef(b)).resolve(encodeRef(r)).toString());
        }
        catch(Exception e) { throw new IllegalArgumentException("书源链接无效"); }
    }
    /**
     * Browsers/OkHttp percent-encode non-ASCII and URI-illegal characters in
     * references (cover paths with Chinese names are common); java.net.URI
     * rejects them outright, which silently emptied covers. Existing %XX
     * escapes and URL structure characters stay untouched.
     */
    static String encodeRef(String ref) {
        StringBuilder out=new StringBuilder(ref.length());
        for(int i=0;i<ref.length();){int c=ref.codePointAt(i);i+=Character.charCount(c);
            if(c<0x21||c>0x7e||"\"<>\\^`{|}".indexOf(c)>=0){
                for(byte b:new String(Character.toChars(c)).getBytes(java.nio.charset.StandardCharsets.UTF_8))
                    out.append('%').append(String.format(Locale.ROOT,"%02X",b&255));
            } else out.appendCodePoint(c);
        }
        return out.toString();
    }
    /** Preserve the Legado URL,{options} wire identifier; only its HTTP URL is resolved.
     *  Loose JS-literal options are normalized; an unparseable options tail degrades
     *  to the pure URL instead of failing the whole source. Data envelopes stay verbatim. */
    public static String joinSpec(String base,String ref) {
        String r=ref==null?"":ref.trim();
        String[] parts=splitSpec(r);
        if(parts[1]==null) {
            java.util.regex.Matcher tail=java.util.regex.Pattern.compile(",\\s*\\{").matcher(r);
            if(tail.find()&&!r.toLowerCase(Locale.ROOT).startsWith("data:")) {
                String head=r.substring(0,tail.start()).trim();
                if(!head.isEmpty()) return join(base,head);
            }
            return join(base,r);
        }
        String head=parts[0];
        return (isInlineData(head)?head:join(base,head))+","+parts[1];
    }
    public static Map<String,String> headers(JSONObject object) {
        Map<String,String> h=new LinkedHashMap<>();
        if(object!=null) for(Iterator<String> i=object.keys();i.hasNext();) { String k=i.next(),v=object.optString(k,"");
            if(k.matches("[!#$%&'*+.^_`|~0-9A-Za-z-]+")&&!v.contains("\r")&&!v.contains("\n")&&!k.equalsIgnoreCase("Host")&&!k.equalsIgnoreCase("Content-Length")&&!k.equalsIgnoreCase("Connection")) h.put(k,v);
        } return h;
    }
    /** Some CDNs gzip even when the client did not ask; decode instead of feeding
     *  compressed bytes to rule parsing (a real-device empty-list cause). */
    public static byte[] decodeBody(byte[] raw,String encoding) throws IOException {
        if(raw==null||raw.length==0) return new byte[0];
        String enc=encoding==null?"":encoding.toLowerCase(Locale.ROOT);
        InputStream in=null;
        if(enc.contains("gzip")||(raw.length>2&&(raw[0]&255)==0x1f&&(raw[1]&255)==0x8b))
            in=new java.util.zip.GZIPInputStream(new ByteArrayInputStream(raw));
        else if(enc.contains("deflate"))
            in=new java.util.zip.InflaterInputStream(new ByteArrayInputStream(raw));
        if(in==null) return raw;
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        try(InputStream stream=in){byte[] buf=new byte[8192];int n;while((n=stream.read(buf))!=-1){if(out.size()+n>MAX_BODY)throw new IllegalArgumentException("响应正文过大");out.write(buf,0,n);}}
        return out.toByteArray();
    }
    /** BOM wins over a missing/wrong declared charset. */
    public static String decodeText(byte[] raw,String charset) {
        if(raw.length>=3&&(raw[0]&255)==0xef&&(raw[1]&255)==0xbb&&(raw[2]&255)==0xbf)
            return new String(raw,3,raw.length-3,Charset.forName("UTF-8"));
        if(raw.length>=2&&(raw[0]&255)==0xff&&(raw[1]&255)==0xfe)
            return new String(raw,2,raw.length-2,Charset.forName("UTF-16LE"));
        if(raw.length>=2&&(raw[0]&255)==0xfe&&(raw[1]&255)==0xff)
            return new String(raw,2,raw.length-2,Charset.forName("UTF-16BE"));
        try{return new String(raw,Charset.forName(charset));}
        catch(Exception e){return new String(raw,Charset.forName("UTF-8"));}
    }
    public static final class Network implements Transport {
        public Response execute(Request r) throws Exception {
            String url=r.url; Map<String,String> headers=new LinkedHashMap<>(r.headers); String method=r.method,body=r.body;
            long deadline=System.nanoTime()+r.timeoutMillis*1000000L;
            for(int redirect=0;redirect<=5;redirect++) {
                if(r.stopUrls.contains(url)) throw new IllegalStateException("已到下一章节边界");
                int remaining=(int)((deadline-System.nanoTime())/1000000L); if(remaining<=0) throw new SocketTimeoutException();
                URL target=new URL(checkedUrl(url)); publicAddresses(Arrays.asList(InetAddress.getAllByName(target.getHost())));
                HttpURLConnection c=(HttpURLConnection)target.openConnection(); c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(remaining); c.setReadTimeout(remaining); c.setRequestMethod(method);
                try {
                    for(Map.Entry<String,String> h:headers.entrySet()) c.setRequestProperty(h.getKey(),h.getValue());
                    
                    if(!body.isEmpty()&&!method.equals("GET")) { c.setDoOutput(true); byte[] bytes=body.getBytes(Charset.forName(r.charset==null||r.charset.isEmpty()?"UTF-8":r.charset)); if(bytes.length>MAX_BODY) throw new IllegalArgumentException("请求正文过大"); try(OutputStream o=c.getOutputStream()){o.write(bytes);} }
                    int code=c.getResponseCode(); Map<String,List<String>> hs=c.getHeaderFields();
                    if(code>=300&&code<=399&&c.getHeaderField("Location")!=null) {
                        if(redirect==5) throw new IllegalArgumentException("重定向过多");
                        String next=join(url,c.getHeaderField("Location"));
                        if(!origin(url).equals(origin(next))) headers.clear();
                        if(code==303||((code==301||code==302)&&method.equals("POST"))) {method="GET";body="";}
                        url=next; continue;
                    }
                    if(c.getContentLengthLong()>MAX_BODY) throw new IllegalArgumentException("响应正文过大");
                    ByteArrayOutputStream out=new ByteArrayOutputStream(); InputStream stream=code>=400?c.getErrorStream():c.getInputStream();
                    if(stream!=null) try(InputStream in=stream) { byte[] buf=new byte[8192]; int n; while((n=in.read(buf))!=-1){ if(System.nanoTime()>deadline) throw new SocketTimeoutException(); if(out.size()+n>MAX_BODY) throw new IllegalArgumentException("响应正文过大");out.write(buf,0,n); } }
                    String cs=r.charset; String ct=c.getContentType(); if(ct!=null) { java.util.regex.Matcher m=java.util.regex.Pattern.compile("charset=([^;\\s]+)",2).matcher(ct); if(m.find()) cs=m.group(1).replace("\"",""); }
                    byte[] raw=decodeBody(out.toByteArray(),c.getContentEncoding());
                    return new Response(url,code,raw,decodeText(raw,cs),hs);
                } finally { c.disconnect(); }
            } throw new IllegalArgumentException("HTTP 请求失败");
        }
    }
}
