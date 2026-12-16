package dev.yingzhou.app.reader.legado.runtime;

import java.nio.charset.Charset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class RuntimeText {
    private RuntimeText() { }
    static String join(String separator,Iterable<?> values){StringBuilder b=new StringBuilder();boolean first=true;for(Object value:values){if(!first)b.append(separator);first=false;b.append(value==null?"":value);}return b.toString();}

    /**
     * Response charset resolution, highest first: BOM, the source's explicit
     * options.charset, the Content-Type charset, a &lt;meta charset&gt; sniff,
     * then UTF-8. LegadoRuntime defaults a missing options.charset to UTF-8,
     * so a UTF-8 request value cannot be told apart from "not declared" and
     * must not shadow the header/meta (Jinjiang/Biquge GBK pages declare GBK
     * only in meta and serve no header charset). Any non-UTF-8 declared
     * charset is unambiguously explicit and wins over the header.
     */
    static String resolveCharset(String requested,String headerCharset,byte[] raw) {
        if(raw!=null&&raw.length>=3&&(raw[0]&255)==0xef&&(raw[1]&255)==0xbb&&(raw[2]&255)==0xbf)return "UTF-8";
        if(raw!=null&&raw.length>=2&&(raw[0]&255)==0xff&&(raw[1]&255)==0xfe)return "UTF-16LE";
        if(raw!=null&&raw.length>=2&&(raw[0]&255)==0xfe&&(raw[1]&255)==0xff)return "UTF-16BE";
        String explicit=normalizeCharset(requested);
        if(explicit!=null&&!explicit.equals("UTF-8"))return explicit;
        String header=normalizeCharset(headerCharset);
        if(header!=null)return header;
        String meta=sniffMetaCharset(raw);
        if(meta!=null)return meta;
        return explicit!=null?explicit:"UTF-8";
    }

    /** First &lt;meta ... charset=...&gt; in the head bytes, or null. */
    static String sniffMetaCharset(byte[] raw) {
        if(raw==null||raw.length==0)return null;
        int length=Math.min(raw.length,4096);
        String head=new String(raw,0,length,Charset.forName("ISO-8859-1"));
        Matcher matcher=Pattern.compile("(?is)<meta\\b[^>]{0,1024}?\\bcharset\\s*=\\s*[\"']?\\s*([A-Za-z0-9._-]+)").matcher(head);
        return matcher.find()?normalizeCharset(matcher.group(1)):null;
    }

    /** Canonical supported charset name, or null when unknown/unsupported. */
    static String normalizeCharset(String name) {
        if(name==null)return null;
        String value=name.trim().replaceAll("^[\"']|[\"']$","");
        if(value.isEmpty())return null;
        String key=value.toLowerCase(Locale.ROOT).replaceAll("[-_\\s]","");
        String mapped;
        switch(key) {
            case "gb2312": case "gb231280": case "gbk": case "xgbk": mapped="GBK"; break;
            case "gb18030": mapped="GB18030"; break;
            case "utf8": mapped="UTF-8"; break;
            case "utf16": mapped="UTF-16"; break;
            case "big5": mapped="Big5"; break;
            case "shiftjis": case "sjis": case "xsjis": mapped="Shift_JIS"; break;
            case "euckr": mapped="EUC-KR"; break;
            case "iso88591": case "latin1": mapped="ISO-8859-1"; break;
            case "windows1252": mapped="windows-1252"; break;
            case "ascii": case "usascii": mapped="US-ASCII"; break;
            default: mapped=value; break;
        }
        try{return Charset.forName(mapped).name();}
        catch(Exception e){return null;}
    }

    /**
     * OkHttp here has no Brotli decoder; a source-declared "br" would yield
     * undecodable bodies, so drop that token and keep the rest verbatim.
     * Returns "" when nothing but br was declared (caller drops the header
     * and lets OkHttp negotiate gzip itself).
     */
    static String stripBrotli(String value) {
        if(value==null)return null;
        StringBuilder out=new StringBuilder();
        for(String token:value.split(",")) {
            String trimmed=token.trim();
            if(trimmed.isEmpty())continue;
            String name=trimmed.split(";",2)[0].trim();
            if(name.equalsIgnoreCase("br"))continue;
            if(out.length()>0)out.append(", ");
            out.append(trimmed);
        }
        return out.toString();
    }

    /**
     * Merge Set-Cookie values into an existing Cookie header value, keyed by
     * cookie name. Empty values and Max-Age=0 delete the cookie.
     */
    static String mergeCookies(String existing,List<String> setCookies) {
        Map<String,String> pairs=new LinkedHashMap<>();
        if(existing!=null)for(String part:existing.split(";")) {
            String pair=part.trim();
            int eq=pair.indexOf('=');
            if(eq>0)pairs.put(pair.substring(0,eq).trim(),pair);
        }
        if(setCookies!=null)for(String setCookie:setCookies) {
            if(setCookie==null)continue;
            String pair=setCookie.split(";",2)[0].trim();
            int eq=pair.indexOf('=');
            if(eq<=0)continue;
            String name=pair.substring(0,eq).trim();
            boolean expired=pair.substring(eq+1).trim().isEmpty()
                ||Pattern.compile("(?i)\\bmax-age\\s*=\\s*0\\b").matcher(setCookie).find();
            if(expired)pairs.remove(name);else pairs.put(name,pair);
        }
        return join("; ",pairs.values());
    }
}
