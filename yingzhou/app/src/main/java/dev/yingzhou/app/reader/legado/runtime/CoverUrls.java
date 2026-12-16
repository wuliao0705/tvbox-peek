package dev.yingzhou.app.reader.legado.runtime;

import org.json.JSONArray;
import org.json.JSONObject;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cover reference cleaning, Archive/Legado style (idea only, own code):
 * a coverUrl rule result is not always a bare URL. It may be a relative or
 * protocol-relative reference, an {@code <img>} fragment, a srcset, a JSON
 * array/object string, a data URI, or carry per-request headers as
 * {@code url@headers:{...}} / {@code url,{"headers":{...}}}. Feeding any of
 * those shapes verbatim to the image loader fails silently and the cover
 * stays a grey placeholder, so normalize here, once, at the Vod boundary.
 */
final class CoverUrls {
    private CoverUrls() { }

    static final class Parsed {
        final String url;
        final Map<String, String> headers;
        /** Legado url,{js:...} resolver script, "" when absent. Archive runs
         *  it before loading the cover (fresh signed URL); dropping it left
         *  the stale/unsigned original, which CDNs answer 403. */
        final String js;
        Parsed(String url, Map<String, String> headers) { this(url, headers, ""); }
        Parsed(String url, Map<String, String> headers, String js) {
            this.url = url; this.headers = headers; this.js = js == null ? "" : js;
        }
    }

    private static final Pattern HEADERS_SUFFIX =
        Pattern.compile("(?is)^(.*?)@headers\\s*:\\s*(\\{.*\\})\\s*$");
    private static final Pattern OPTIONS_SUFFIX =
        Pattern.compile("(?is)^(.*?),\\s*(\\{.*\\})\\s*$");
    private static final Pattern SRCSET_CANDIDATE =
        Pattern.compile("(?s)^(\\S+)\\s+\\d+(?:\\.\\d+)?[wx](?:\\s*,.*)?$");
    /** Placeholder / chrome artwork that must never win the fallback pick. */
    private static final Pattern CHROME = Pattern.compile(
        "(?i)(logo|icon|avatar|qrcode|qr[_-]?code|wechat|weixin|qq[_./-]|telegram|"
            + "placeholder|loading|blank|spacer|default[_-]?(?:pic|img|cover)|no[_-]?(?:pic|img|cover|image)|"
            + "group\\.png|favicon|sprite|banner[_-]?ad|/ads?/)");
    private static final String[] LAZY_ATTRS =
        {"data-src", "data-original", "data-lazy-src", "data-lazy", "data-url", "data-cover", "src"};

    /** Split headers suffixes and clean the reference; headers may be empty. */
    static Parsed parse(String raw) {
        String value = clean(raw);
        Map<String, String> headers = new LinkedHashMap<>();
        if (value.isEmpty()) return new Parsed(value, headers);
        if (value.startsWith("data:") && !value.toLowerCase(Locale.ROOT).startsWith("data:image/")) return new Parsed("", headers);
        Matcher m = HEADERS_SUFFIX.matcher(value);
        if (m.matches()) {
            headers.putAll(RuntimeHttp.headers(jsonOrNull(m.group(2))));
            value = clean(m.group(1));
            return new Parsed(value, headers);
        }
        m = OPTIONS_SUFFIX.matcher(value);
        if (m.matches()) {
            JSONObject options = jsonOrNull(m.group(2));
            if (options != null && (options.has("headers") || options.has("header")
                    || options.has("js"))) {
                JSONObject h = options.optJSONObject("headers");
                if (h == null) h = options.optJSONObject("header");
                headers.putAll(RuntimeHttp.headers(h));
                String js = options.optString("js").trim();
                value = clean(m.group(1));
                return new Parsed(value, headers, js.length() <= 100_000 ? js : "");
            }
        }
        return new Parsed(value, headers);
    }

    /** One bare reference out of whatever the rule returned; "" when none. */
    static String clean(String raw) {
        if (raw == null) return "";
        String value = raw.trim();
        if (value.isEmpty() || value.equalsIgnoreCase("null") || value.equalsIgnoreCase("undefined")) return "";
        // JSON array/object string: first usable cover-ish string wins.
        if (value.startsWith("[") || value.startsWith("{")) {
            String fromJson = fromJson(value);
            if (!fromJson.isEmpty()) value = fromJson;
            else if (value.startsWith("[")) return "";
        }
        // <img ...> fragment (rule returned @html/@all or JS built markup).
        if (value.toLowerCase(Locale.ROOT).contains("<img")) {
            String fromImg = imgRef(Jsoup.parse(value).selectFirst("img"));
            if (!fromImg.isEmpty()) value = fromImg;
        }
        value = value.replace("&amp;", "&").replace("&#38;", "&")
            .replace("&quot;", "\"").replace("&#39;", "'").replace("\\/", "/").trim();
        // Surrounding quotes left by JS/JSON string results.
        while (value.length() >= 2
            && ((value.startsWith("\"") && value.endsWith("\""))
                || (value.startsWith("'") && value.endsWith("'"))
                || (value.startsWith("`") && value.endsWith("`")))) {
            value = value.substring(1, value.length() - 1).trim();
        }
        if (value.startsWith("data:")) return value.toLowerCase(Locale.ROOT).startsWith("data:image/") ? value.replaceAll("\\s+", "") : "";
        // srcset: "a.jpg 400w, b.jpg 800w" -> first candidate.
        Matcher srcset = SRCSET_CANDIDATE.matcher(value);
        if (srcset.matches()) value = srcset.group(1);
        // Multi-value results (&& chains, JS arrays flattened to text):
        // keep the first token that can be a reference at all. But a single
        // path may itself contain a space ("/封面/乙 书.jpg"): truncating it
        // at the space silently dropped the file name, so only split when a
        // later token starts another reference (scheme/protocol-relative)
        // or the first token is already a complete image reference.
        if (value.matches("(?s).*\\s.*")) {
            String[] tokens = value.split("\\s+");
            String first = tokens[0].replaceAll("^[\"'`,]+|[\"'`,]+$", "");
            String lowerFirst = first.toLowerCase(Locale.ROOT);
            boolean singleRef = lowerFirst.startsWith("http://") || lowerFirst.startsWith("https://")
                || first.startsWith("//") || first.startsWith("/") || first.contains("/");
            boolean completeFirst = first.matches(
                "(?is).*\\.(?:jpe?g|png|webp|gif|avif|bmp)(?:[?#].*)?$");
            boolean multi = false;
            for (int i = 1; i < tokens.length; i++) {
                String t = tokens[i].replaceAll("^[\"'`,]+|[\"'`,]+$", "");
                String lower = t.toLowerCase(Locale.ROOT);
                if (lower.startsWith("http://") || lower.startsWith("https://")
                        || t.startsWith("//") || (completeFirst && looksLikeRef(t))) {
                    multi = true;
                    break;
                }
            }
            if (multi || !singleRef) {
                for (String token : tokens) {
                    String t = token.replaceAll("^[\"'`,]+|[\"'`,]+$", "");
                    if (looksLikeRef(t)) { value = t; break; }
                }
            }
        }
        value = value.replace('\\', '/').trim();
        if (value.startsWith("javascript:") || value.startsWith("#")) return "";
        return value;
    }

    private static boolean looksLikeRef(String token) {
        String t = token.toLowerCase(Locale.ROOT);
        return t.startsWith("http://") || t.startsWith("https://") || t.startsWith("//")
            || t.startsWith("/") || t.startsWith("./") || t.startsWith("../")
            || t.matches("[a-z0-9._~/-]+\\.(?:jpe?g|png|webp|gif|avif|bmp)(?:\\?.*)?");
    }

    private static String fromJson(String value) {
        try {
            if (value.startsWith("[")) {
                JSONArray array = new JSONArray(value);
                for (int i = 0; i < array.length(); i++) {
                    Object item = array.opt(i);
                    if (item instanceof String && !((String) item).trim().isEmpty())
                        return ((String) item).trim();
                    if (item instanceof JSONObject) {
                        String nested = fromJson(item.toString());
                        if (!nested.isEmpty()) return nested;
                    }
                }
                return "";
            }
            JSONObject object = new JSONObject(value);
            for (String key : new String[]{"url", "src", "cover", "coverUrl", "pic", "image", "img"}) {
                String v = object.optString(key).trim();
                if (!v.isEmpty()) return v;
            }
        } catch (Exception ignored) { }
        return "";
    }

    private static JSONObject jsonOrNull(String value) {
        try { return new JSONObject(value); } catch (Exception e) { return null; }
    }

    private static String imgRef(Element img) {
        if (img == null) return "";
        for (String attr : LAZY_ATTRS) {
            String v = img.attr(attr).trim();
            if (!v.isEmpty() && !v.startsWith("data:image/gif;base64,R0lGOD")) return v;
        }
        String srcset = img.attr("srcset").trim();
        if (!srcset.isEmpty()) {
            Matcher m = SRCSET_CANDIDATE.matcher(srcset);
            return m.matches() ? m.group(1) : srcset.split("\\s+")[0];
        }
        return "";
    }

    /**
     * Fallback when the coverUrl rule is absent or matches nothing (many
     * explore rules omit it while the row still carries an {@code <img>}):
     * pick the most cover-like image in the row/detail HTML. Chrome artwork
     * (logo/qq/telegram/placeholder) is skipped; an alt matching the title
     * or a cover/poster class wins over document order.
     */
    static String fallbackFromHtml(String html, String title) {
        if (html == null || !html.toLowerCase(Locale.ROOT).contains("<img")) return "";
        String best = "";
        int bestScore = Integer.MIN_VALUE;
        for (Element img : Jsoup.parse(html).select("img")) {
            String ref = clean(imgRef(img));
            if (ref.isEmpty() || ref.startsWith("data:")) continue;
            String hay = (ref + " " + img.className() + " " + img.id()).toLowerCase(Locale.ROOT);
            if (CHROME.matcher(hay).find()) continue;
            int score = 0;
            String alt = img.attr("alt").trim();
            if (!title.isEmpty() && alt.equals(title.trim())) score += 100;
            else if (!title.isEmpty() && !alt.isEmpty() && title.contains(alt)) score += 40;
            if (hay.contains("cover") || hay.contains("poster") || hay.contains("thumb")
                || hay.contains("vodimg") || hay.contains("lazy")) score += 30;
            if (ref.matches("(?is).*\\.(?:jpe?g|png|webp|avif)(?:\\?.*)?$")) score += 10;
            if (score > bestScore) { bestScore = score; best = ref; }
        }
        return best;
    }

    /** Cover-ish fields of a JSON row/detail object, shallow then one level in. */
    static String fallbackFromJson(JSONObject object) {
        if (object == null) return "";
        String direct = fromJson(object.toString());
        if (!direct.isEmpty() && looksLikeRef(clean(direct))) return clean(direct);
        java.util.Iterator<String> keys = object.keys();
        while (keys.hasNext()) {
            Object nested = object.opt(keys.next());
            if (nested instanceof JSONObject) {
                String v = fromJson(nested.toString());
                if (!v.isEmpty() && looksLikeRef(clean(v))) return clean(v);
            }
        }
        return "";
    }

    /**
     * Clean a declared Referer into an absolute http(s) URL: strip
     * quotes/entities, complete protocol-relative, root-relative and
     * bare-host forms against the page/source origin. Null when the
     * value cannot be a Referer at all (caller keeps the fallback).
     */
    static String cleanReferer(String raw,String fallback){
        if(raw==null)return null;
        String value=raw.trim().replace("&amp;","&").replace("\\/","/");
        while(value.length()>=2&&((value.startsWith("\"")&&value.endsWith("\""))
                ||(value.startsWith("'")&&value.endsWith("'"))))
            value=value.substring(1,value.length()-1).trim();
        if(value.isEmpty()||value.matches("(?s).*\\s.*")
                ||value.toLowerCase(Locale.ROOT).startsWith("javascript:"))return null;
        try{
            if(value.startsWith("//"))return RuntimeHttp.checkedUrl("https:"+value);
            if(value.matches("(?i)^https?://.*"))return RuntimeHttp.checkedUrl(value);
            if(value.startsWith("/")&&fallback!=null)
                return RuntimeHttp.join(fallback,value);
            if(value.matches("(?i)^[a-z0-9.-]+\\.[a-z]{2,}(:\\d+)?(/.*)?$"))
                return RuntimeHttp.checkedUrl("https://"+value);
            if(fallback!=null)return RuntimeHttp.join(fallback,value);
        }catch(Exception ignored){}
        return null;
    }

    /** "——", "···", "", "＝＝" style separator labels carry no category. */
    static boolean symbolOnly(String value) {
        if (value == null) return true;
        String text = value.trim();
        if (text.isEmpty() || text.equalsIgnoreCase("null")) return true;
        for (int i = 0; i < text.length(); i++) {
            if (Character.isLetterOrDigit(text.charAt(i))) return false;
        }
        return true;
    }
}
