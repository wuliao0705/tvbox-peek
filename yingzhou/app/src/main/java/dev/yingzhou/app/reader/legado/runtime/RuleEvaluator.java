package dev.yingzhou.app.reader.legado.runtime;

import org.json.*;
import org.jsoup.Jsoup;
import org.jsoup.nodes.*;
import java.util.*;
import java.util.regex.*;

/** Basic Legado default CSS + JSONPath + JS pipeline, including fallbacks and replacements. */
public final class RuleEvaluator {
    public interface Scripts { Object eval(String code,Object input); }
    private final Scripts scripts;
    // Archive @put:{key:rule}/@get:{key} variables (20/288 corpus sources).
    // The session swaps in a state-backed store so values survive search ->
    // detail -> toc across sessions; the default keeps unit tests isolated.
    private Map<String,String> variables=new HashMap<>();
    // Degraded rules (unsupported JSONPath/XPath shape, bad CSS selector, bad
    // replacement regex) yield empty results plus a note here instead of
    // throwing and emptying the whole book/chapter list.
    private final List<String> diagnostics=new ArrayList<>();
    public RuleEvaluator(Scripts scripts) { this.scripts=scripts; }
    public void setVariableStore(Map<String,String> store) { if(store!=null) variables=store; }
    public String variable(String key) { String v=variables.get(key); return v==null?"":v; }
    public List<String> diagnostics() { return new ArrayList<>(diagnostics); }
    public void clearDiagnostics() { diagnostics.clear(); }
    private void diag(String message) { if(diagnostics.size()<100) diagnostics.add(message); }
    // Archive getString returns the first match; joining every match corrupts
    // bookUrl/name when a row contains several anchors (multi-line href rejected).
    // A top-level && rule is the exception: values() joins its segments into a
    // single string (intro/kind), unless the rule shape is single-valued
    // (@href/@src suffix, $.bookUrl/$.name style key), which stays first-only.
    public String string(Object input,String rule) { for(Object v:values(input,rule,false)) if(v!=null&&v!=JSONObject.NULL&&!text(v).trim().isEmpty()) return text(v); return ""; }
    public List<Object> values(Object input,String raw,boolean elements) {
        return values(input,raw,elements,false);
    }
    // preserve=true is the <js>/@js: head pipeline: the script's result input
    // must keep its structure (JSONArray/JSONObject/Element/Number), not the
    // trimmed String the field-value path produces. Stringifying
    // $..ItemData turned the array into JSON text, so result[0] in a script
    // (and the JSONArray the pipeline contract promises) never materialised.
    private List<Object> values(Object input,String raw,boolean elements,boolean preserve) {
        if(raw==null||raw.trim().isEmpty()) return Collections.emptyList();
        if(raw.length()>128*1024) throw new IllegalArgumentException("规则过长");
        String rule=raw.trim();
        // @put:{key:subRule,...} stores sub-rule results for later @get:{key}
        // (often in a later stage: search name @put book_id, toc chapterUrl
        // @get it). Without this the segment fell into CSS attr parsing and
        // the whole field silently came back empty.
        if(rule.contains("@put:{")) rule=extractPuts(input,rule);
        if(rule.contains("@get:{")) {
            Matcher whole=Pattern.compile("^@get:\\{([^{}]+)\\}$").matcher(rule);
            if(whole.matches()) { String v=variable(whole.group(1).trim()); return v.isEmpty()?Collections.emptyList():flat(v); }
            Matcher gm=Pattern.compile("@get:\\{([^{}]+)\\}").matcher(rule);
            StringBuffer expanded=new StringBuffer();
            while(gm.find()) gm.appendReplacement(expanded,Matcher.quoteReplacement(variable(gm.group(1).trim())));
            gm.appendTail(expanded); rule=expanded.toString();
            // A literal URL carrying @get is a template value, not a selector.
            if(rule.contains("://")) return flat(rule);
        }
        if(rule.isEmpty()) return Collections.emptyList();
        // <js>...</js> is a pipeline stage wherever it sits: the head rule
        // (e.g. $..ItemData in 企点-style sources) feeds the script as its
        // input/result, and any tail rule runs on the script result. The
        // top-level scan keeps <js> inside quotes/:contains(...)/{{...}}
        // from being mistaken for a stage.
        int jsStart=findTop(rule,"<js>");
        if(jsStart>=0) {
            int end=rule.indexOf("</js>",jsStart);
            if(end<0) throw new IllegalArgumentException("JS 规则未闭合");
            String head=rule.substring(0,jsStart).trim();
            String tail=rule.substring(end+5).trim();
            Object jsInput=input;
            if(!head.isEmpty()) {
                List<Object> headValues=values(input,head,elements,true);
                jsInput=headValues.size()==1?headValues.get(0):headValues;
            }
            Object v=scripts.eval(rule.substring(jsStart+4,end),jsInput);
            return tail.isEmpty()?wrap(v,preserve):values(v,tail,elements,preserve);
        }
        int atJs=findTopAny(rule,"@js:","@JS:");
        if(atJs>=0) {
            String head=rule.substring(0,atJs).trim();
            Object jsInput=input;
            if(!head.isEmpty()) jsInput=joinOrList(values(input,head,false,true));
            return wrap(scripts.eval(rule.substring(atJs+4),jsInput),preserve);
        }
        // Archive interpolates {{...}} inside field rules (e.g. chapterUrl
        // "https://host{{@@a@href}}"); without this the template reaches Jsoup as CSS.
        // A {{...}} after a top-level ## belongs to the replacement text and
        // is left literal. Brace matching is depth/quote aware so object
        // literals and \d{2} inside the expression do not truncate it, and
        // {{//xpath}} / {{@@css@attr}} / {{$.path}} evaluate as rules, not JS.
        if(rule.contains("{{")) {
            int hash=findTop(rule,"##"), tpl=rule.indexOf("{{");
            if(hash<0||tpl<hash) {
                List<int[]> spans=templateSpans(rule);
                if(!spans.isEmpty()) {
                    if(spans.size()==1&&spans.get(0)[0]==0&&spans.get(0)[1]==rule.length()) {
                        String expr=rule.substring(2,rule.length()-2).trim();
                        if(isRuleExpr(expr)) return values(input,expr,elements,preserve);
                        return wrap(scripts.eval(expr,input),preserve);
                    }
                    StringBuilder expanded=new StringBuilder(), outside=new StringBuilder();
                    int at=0;
                    for(int[] span:spans) {
                        expanded.append(rule,at,span[0]); outside.append(rule,at,span[0]);
                        String expr=rule.substring(span[0]+2,span[1]-2).trim();
                        expanded.append(isRuleExpr(expr)?string(input,expr):text(scripts.eval(expr,input)));
                        at=span[1];
                    }
                    expanded.append(rule.substring(at)); outside.append(rule.substring(at));
                    // A rule with literal text around {{}} is a template, not a
                    // selector: the expanded text itself is the value
                    // (chapterUrl, coverUrl, ...). Selector-shaped surroundings
                    // (a[href*={{$.id}}]@href) re-evaluate as a rule instead.
                    return looksLikeRule(outside.toString())?values(input,expanded.toString(),elements,preserve):flat(expanded.toString());
                }
            }
        }
        // ##regex##replacement, with a third ## segment (##regex##repl##extra)
        // meaning replace-first-only in Legado; the segment must not be dropped.
        List<String> replacement=splitTop(rule,"##");
        String expression=replacement.get(0);
        String regex=replacement.size()>1?replacement.get(1):null;
        String repl=replacement.size()>2?replacement.get(2):"";
        boolean replaceFirst=replacement.size()>3;
        if(expression.trim().isEmpty()) {
            if(regex==null||regex.isEmpty()) return Collections.emptyList();
            String s=applyReplacement(text(input),regex,repl,replaceFirst);
            return s.trim().isEmpty()?Collections.emptyList():flat(s);
        }
        for(String alternative:splitTop(expression,"||")) {
            String alt=alternative.trim();
            if(alt.isEmpty()) continue;
            List<String> parts=splitTop(alt,"&&");
            boolean joinAnd=!elements&&parts.size()>1&&!singleValueShape(parts);
            List<Object> out=new ArrayList<>();
            for(String part:parts) {
                List<Object> selected=evalPart(input,part.trim(),elements,preserve);
                // flat() would expand a JSONArray head value into its items;
                // a preserved pipeline value stays whole for the script.
                if(elements&&!preserve) for(Object value:selected) out.addAll(flat(value)); else out.addAll(selected);
            }
            if(!elements||preserve) {
                List<Object> cleaned=new ArrayList<>();
                for(Object v:out) {
                    if(v==null||v==JSONObject.NULL) continue;
                    if(regex!=null&&!regex.isEmpty()) {
                        String s=applyReplacement(text(v),regex,repl,replaceFirst);
                        if(!s.trim().isEmpty()) cleaned.add(s.trim());
                    } else if(preserve&&!(v instanceof String)) {
                        cleaned.add(v);
                    } else {
                        String s=text(v);
                        if(!s.trim().isEmpty()) cleaned.add(s.trim());
                    }
                }
                out=cleaned;
                if(joinAnd&&out.size()>1&&allScalar(out)) {
                    List<Object> joined=new ArrayList<>();
                    joined.add(joinStrings(out));
                    out=joined;
                }
            }
            if(!out.isEmpty()) return out;
        }
        return Collections.emptyList();
    }
    private List<Object> evalPart(Object input,String part,boolean elements,boolean preserve) {
        if(part.isEmpty()) return Collections.emptyList();
        // A <js>/@js: stage surviving the split was quoted or nested at the
        // whole-rule level; route it back through values() rather than CSS.
        if(findTop(part,"<js>")>=0||findTopAny(part,"@js:","@JS:")>=0) return values(input,part,elements,preserve);
        return select(input,part,elements);
    }
    // Script results flatten for field output, but a preserved pipeline
    // (this rule is itself a <js> head) keeps a returned array/object whole.
    private static List<Object> wrap(Object value,boolean preserve) {
        if(!preserve) return flat(value);
        List<Object> out=new ArrayList<>();
        if(value!=null&&value!=JSONObject.NULL) out.add(value);
        return out;
    }
    private static boolean allScalar(List<Object> values) {
        for(Object v:values)
            if(!(v instanceof String)&&!(v instanceof Number)&&!(v instanceof Boolean)) return false;
        return true;
    }
    private static Object joinOrList(List<Object> values) {
        if(values.isEmpty()) return "";
        if(values.size()==1) return values.get(0);
        for(Object v:values) if(!(v instanceof String)&&!(v instanceof Number)&&!(v instanceof Boolean)) return values;
        return joinStrings(values);
    }
    private static String joinStrings(List<Object> values) {
        StringBuilder out=new StringBuilder();
        for(Object v:values) { if(out.length()>0) out.append('\n'); out.append(text(v)); }
        return out.toString();
    }
    private String applyReplacement(String value,String regex,String repl,boolean replaceFirst) {
        try {
            Matcher m=Pattern.compile(normalizeReplacementRegex(regex)).matcher(value);
            return replaceFirst?m.replaceFirst(repl):m.replaceAll(repl);
        } catch(PatternSyntaxException|IndexOutOfBoundsException e) {
            diag("替换正则无效，已保留原文: "+regex);
            return value;
        }
    }
    // The ## segment is split off before || alternatives are considered, so
    // a doubled || inside the pattern is the author's escaped alternation
    // ((a||b) means a-or-b), not Java's a|empty|b -- the latter turned
    // "ab"##(a||b)##x into "xxbx" via empty matches. Collapse unescaped ||
    // outside a character class to a single |; \[||] and \|\| stay literal.
    private static String normalizeReplacementRegex(String regex) {
        if(!regex.contains("||")) return regex;
        StringBuilder out=new StringBuilder(regex.length());
        boolean inClass=false;
        for(int i=0;i<regex.length();i++) {
            char c=regex.charAt(i);
            if(c=='\\'&&i+1<regex.length()) { out.append(regex,i,i+2); i++; continue; }
            if(!inClass&&c=='[') {
                inClass=true; out.append(c);
                // A ] right after [ or [^ is a literal, not the class end.
                int j=i+1;
                if(j<regex.length()&&regex.charAt(j)=='^') { out.append('^'); j++; }
                if(j<regex.length()&&regex.charAt(j)==']') { out.append(']'); j++; }
                i=j-1; continue;
            }
            if(inClass&&c==']') inClass=false;
            if(!inClass&&c=='|'&&i+1<regex.length()&&regex.charAt(i+1)=='|') {
                out.append('|'); i++; continue;
            }
            out.append(c);
        }
        return out.toString();
    }
    // Single-valued rule shapes keep first-non-empty semantics under &&:
    // URL attributes and name/id-style JSON keys. Anything else joins.
    private static final Set<String> URL_ATTRS=new HashSet<>(Arrays.asList(
        "href","src","url","data-src","data-original","data-lazy-src","poster","action"));
    private static final Pattern SINGLE_KEY=Pattern.compile(
        "(?:^|[.\\[])['\"]?(bookUrl|chapterUrl|coverUrl|tocUrl|nextPageUrl|name|bookName|title|author|id|book_id|bookId)['\"]?\\]?$");
    // Bare JSONPath (data.list, data[0], data['k'], data[?(@.x)]); a bracket
    // holding a bare word (a[href]) is a CSS attribute selector instead.
    private static final String BARE_JSON_PATH="[A-Za-z_\\u0080-\\uffff][\\w\\u0080-\\uffff-]*(\\.[A-Za-z_*\\u0080-\\uffff][\\w\\u0080-\\uffff-]*|\\[(?:'[^']*'|\"[^\"]*\"|-?\\d+|\\*|\\?[^\\]]*|-?\\d*\\s*:\\s*-?\\d*(?::\\s*-?\\d+)?|(?:'[^']*'|\"[^\"]*\"|-?\\d+)(?:\\s*,\\s*(?:'[^']*'|\"[^\"]*\"|-?\\d+))+)\\])*";
    private static boolean singleValueShape(List<String> parts) {
        // The first segment names the field: a@href&&span@text is a bookUrl,
        // $.kind&&$.author is a kind and still joins.
        String part=parts.get(0).trim();
        if(part.contains("://")) return true;
        List<String> pieces=splitTop(part,"@");
        if(pieces.size()>1&&URL_ATTRS.contains(pieces.get(pieces.size()-1).trim())) return true;
        return SINGLE_KEY.matcher(part).find();
    }
    private static boolean isRuleExpr(String expr) {
        if(expr.startsWith("@@")||expr.startsWith("//")||expr.startsWith("$")
            ||expr.regionMatches(true,0,"@css:",0,5)||expr.regionMatches(true,0,"@Json:",0,6)
            ||expr.regionMatches(true,0,"@XPath:",0,7)||expr.startsWith("@get:{")||expr.startsWith("@put:{")
            ||expr.startsWith("class.")||expr.startsWith("tag.")||expr.startsWith("id.")||expr.startsWith("text."))
            return true;
        // Bare selector@attr inside {{}} is a rule; it is not valid JS either.
        return expr.matches("[^\\s;()]+@[A-Za-z][\\w-]*");
    }
    private boolean looksLikeRule(String outside) {
        String o=outside.trim();
        if(o.contains("://")) return false;
        if(o.startsWith("@@")||o.startsWith("$")||o.startsWith("class.")||o.startsWith("tag.")
            ||o.startsWith("id.")||o.startsWith("text.")
            ||o.regionMatches(true,0,"@css:",0,5)||o.regionMatches(true,0,"@Json:",0,6)
            ||o.regionMatches(true,0,"@XPath:",0,7)) return true;
        if(findTop(o,"##")>=0||findTop(o,"||")>=0||findTop(o,"&&")>=0) return true;
        return o.matches("(?s).*@[A-Za-z][\\w-]*\\s*$")||(o.contains("[")&&o.contains("]"));
    }
    // Spans [start,end) of {{...}} with inner-brace depth and quote awareness,
    // so {{ ({a:1}).a }} and {{ 'x'.match(/\d{2}/) }} stay whole.
    private static List<int[]> templateSpans(String rule) {
        List<int[]> spans=new ArrayList<>();
        int i=0;
        while(i<rule.length()-1) {
            int start=rule.indexOf("{{",i);
            if(start<0) break;
            int depth=0,end=-1; char quote=0;
            for(int j=start+2;j<rule.length();j++) {
                char c=rule.charAt(j);
                if(c=='\\') { j++; continue; }
                if(quote!=0) { if(c==quote) quote=0; continue; }
                if(c=='\''||c=='"'||c=='`') { if(j==start+2||!isWordChar(rule.charAt(j-1))) quote=c; continue; }
                if(c=='{') depth++;
                else if(c=='}') {
                    if(depth>0) depth--;
                    else if(j+1<rule.length()&&rule.charAt(j+1)=='}') { end=j+2; break; }
                }
            }
            if(end<0) break;
            spans.add(new int[]{start,end});
            i=end;
        }
        return spans;
    }
    private static boolean isWordChar(char c) { return Character.isLetterOrDigit(c)||c=='_'||c=='$'; }

    // ---- Top-level splitting -------------------------------------------------
    // Splits on op only at depth 0 outside quotes, so CSS attribute values
    // ([href*='a||b']), :contains(a&&b) text, JSONPath filters, {{...}}
    // templates and <js>...</js> bodies are never cut in the middle.
    static List<String> splitTop(String s,String op) {
        List<String> parts=new ArrayList<>();
        int from=0,i=0,paren=0,bracket=0,brace=0; char quote=0;
        while(i<s.length()) {
            char c=s.charAt(i);
            if(c=='\\') { i+=2; continue; }
            if(quote!=0) { if(c==quote) quote=0; i++; continue; }
            if(paren==0&&bracket==0&&brace==0&&s.startsWith("<js>",i)) {
                int end=s.indexOf("</js>",i);
                if(end>=0) { i=end+5; continue; }
            }
            if(paren==0&&bracket==0&&brace==0&&s.startsWith(op,i)) {
                parts.add(s.substring(from,i));
                i+=op.length(); from=i; continue;
            }
            if((c=='\''||c=='"'||c=='`')&&(i==0||!isWordChar(s.charAt(i-1)))) quote=c;
            else if(c=='(') paren++;
            else if(c==')') paren=Math.max(0,paren-1);
            else if(c=='[') bracket++;
            else if(c==']') bracket=Math.max(0,bracket-1);
            else if(c=='{') brace++;
            else if(c=='}') brace=Math.max(0,brace-1);
            i++;
        }
        parts.add(s.substring(from));
        return parts;
    }
    static int findTop(String s,String needle) { return findTopAny(s,needle); }
    static int findTopAny(String s,String... needles) {
        int i=0,paren=0,bracket=0,brace=0; char quote=0;
        while(i<s.length()) {
            char c=s.charAt(i);
            if(c=='\\') { i+=2; continue; }
            if(quote!=0) { if(c==quote) quote=0; i++; continue; }
            boolean top=paren==0&&bracket==0&&brace==0;
            if(top) {
                for(String needle:needles) if(s.startsWith(needle,i)) return i;
                if(s.startsWith("<js>",i)) {
                    int end=s.indexOf("</js>",i);
                    if(end>=0) { i=end+5; continue; }
                }
            }
            if((c=='\''||c=='"'||c=='`')&&(i==0||!isWordChar(s.charAt(i-1)))) quote=c;
            else if(c=='(') paren++;
            else if(c==')') paren=Math.max(0,paren-1);
            else if(c=='[') bracket++;
            else if(c==']') bracket=Math.max(0,bracket-1);
            else if(c=='{') brace++;
            else if(c=='}') brace=Math.max(0,brace-1);
            i++;
        }
        return -1;
    }
    private String extractPuts(Object input,String rule) {
        StringBuilder out=new StringBuilder(); int at=0;
        while(true) {
            int start=rule.indexOf("@put:{",at); if(start<0) { out.append(rule.substring(at)); break; }
            out.append(rule,at,start);
            int depth=0,end=-1; char quote=0;
            for(int i=start+5;i<rule.length();i++) {
                char c=rule.charAt(i);
                if(c=='\\') { i++; continue; }
                if(quote!=0) { if(c==quote) quote=0; continue; }
                if((c=='\''||c=='"')&&(i==0||!isWordChar(rule.charAt(i-1)))) quote=c;
                else if(c=='{') depth++;
                else if(c=='}'&&--depth==0) { end=i; break; }
            }
            if(end<0) { out.append(rule.substring(start)); break; } // unbalanced: leave for the normal pipeline to reject/ignore
            String body=rule.substring(start+6,end);
            for(String entry:splitTop(body,",")) {
                int colon=entry.indexOf(':'); if(colon<=0) continue;
                String key=entry.substring(0,colon).trim(), sub=entry.substring(colon+1).trim();
                if(!key.matches("[A-Za-z0-9_\\-]{1,64}")||sub.isEmpty()) continue;
                try { variables.put(key,string(input,sub)); } catch(RuntimeException ignored) { /* a bad sub-rule must not kill the field */ }
            }
            at=end+1;
        }
        return out.toString().trim();
    }
    // In default rules p.1:3 selects positions 1 and 3; brackets add index lists and slices.
    private static final Pattern POSITIONS=Pattern.compile("([.!])(-?\\d+(?::-?\\d+)*)$");
    private static final Pattern BRACKET_POSITIONS=Pattern.compile("([.!])?(\\[!?[-0-9,: ]+\\])$");
    private static final Pattern DOTTED_BRACKET_POSITIONS=Pattern.compile("\\.\\[(!?[-0-9,: ]+)\\]$");

    private static void addPositions(List<Element> items,String spec,boolean exclude,List<Element> out) {
        int size=items.size();
        if(size==0)return;
        boolean bracket=spec.startsWith("[") || spec.startsWith(".");
        if(spec.startsWith("["))spec=spec.substring(1,spec.length()-1).replace(" ","");
        else if(spec.startsWith("."))spec=spec.substring(2,spec.length()-1).replace(" ","");
        if(!spec.matches(bracket?"(-?\\d+(?:,-?\\d+)*|(-?\\d+)?:(-?\\d+)?(:-?\\d+)?)":"-?\\d+(?::-?\\d+)*"))throw new IllegalArgumentException("无效的书源位置表达式");
        LinkedHashSet<Integer> indices=new LinkedHashSet<>();
        if(bracket && spec.contains(":")) {
            String[] bounds=spec.split(":",-1);
            if(bounds.length>3)throw new IllegalArgumentException("无效的书源切片");
            int step=bounds.length<3||bounds[2].isEmpty()?1:Integer.parseInt(bounds[2]);
            if(step==0)throw new IllegalArgumentException("无效的书源切片步长");
            int start=sliceBound(bounds[0],size,step,step>0?0:size-1);
            int end=step>0?size:-1;
            if(!bounds[1].isEmpty()) {
                end=Integer.parseInt(bounds[1]);
                if(end<0)end+=size;
                if(step>0) end=Math.max(0,Math.min(end,size)); else end=Math.max(-1,Math.min(end,size-1));
            }
            for(long n=start;step>0?n<end:n>end;n+=step)indices.add((int)n);
        } else {
            for(String part:spec.split(bracket?",":":")) {
                int n=Integer.parseInt(part);
                if(n<0)n+=size;
                if(n>=0&&n<size)indices.add(n);
            }
        }
        if(exclude) {
            for(int n=0;n<size;n++)if(!indices.contains(n))out.add(items.get(n));
        } else {
            for(int n:indices)out.add(items.get(n));
        }
    }

    private static int sliceBound(String raw,int size,int step,int fallback) {
        if(raw.isEmpty())return fallback;
        int n=Integer.parseInt(raw);
        if(n<0)n+=size;
        return step>0?Math.max(0,Math.min(n,size)):Math.max(-1,Math.min(n,size-1));
    }

    // ---- Mode selection ------------------------------------------------------
    // Rule shape wins over content: @attr endings and class./tag./id./text.
    // prefixes are CSS even on a JSON body, and a bare path is JSON only when
    // the content actually is JSON (Archive selects JSON mode from content).
    private List<Object> select(Object input,String rawPart,boolean elements) {
        String part=rawPart.trim();
        if(part.isEmpty()) return Collections.emptyList();
        boolean explicitJson=part.regionMatches(true,0,"@Json:",0,6);
        if(explicitJson) part=part.substring(6).trim();
        boolean explicitCss=part.regionMatches(true,0,"@css:",0,5)||part.startsWith("@@");
        if(part.regionMatches(true,0,"@css:",0,5)) part=part.substring(5).trim();
        else if(part.startsWith("@@")) part=part.substring(2).trim();
        if(part.regionMatches(true,0,"@XPath:",0,7)) return xpath(input,part.substring(7),elements);
        if(!explicitCss&&!explicitJson&&(part.startsWith("//")
            ||part.matches("/[A-Za-z*][\\w-]*(/.*)?"))) return xpath(input,part,elements);
        if(!explicitCss&&isJsonRule(input,part,explicitJson)) return json(input,part);
        return css(input,part,elements);
    }
    private boolean isJsonRule(Object input,String part,boolean explicitJson) {
        if(explicitJson||part.startsWith("$")) return true;
        boolean jsonInput=input instanceof JSONObject||input instanceof JSONArray||isJson(input);
        if(cssShaped(part,jsonInput)) return false;
        if(!jsonInput) return false;
        return part.matches(BARE_JSON_PATH)
            ||part.matches("\\.[A-Za-z_\\u0080-\\uffff][\\w\\u0080-\\uffff-]*(\\..*|\\[.*)?")
            ||part.startsWith("[");
    }
    private static boolean cssShaped(String part,boolean jsonInput) {
        if(part.startsWith("class.")||part.startsWith("tag.")||part.startsWith("id.")||part.startsWith("text.")) return true;
        if(part.startsWith("#")||part.startsWith("*")) return true;
        List<String> pieces=splitTop(part,"@");
        if(pieces.size()>1&&pieces.get(pieces.size()-1).trim().matches("[A-Za-z][\\w-]*")
            &&!pieces.get(0).trim().isEmpty()) return true;
        if(findTop(part," > ")>=0||findTop(part," + ")>=0||findTop(part," ~ ")>=0) return true;
        // A space at top level is a descendant combinator; JSONPath keeps its
        // spaces inside brackets.
        if(findTop(part," ")>=0) return true;
        List<String> pseudos=new ArrayList<>();
        extractPseudos(part,pseudos);
        if(!pseudos.isEmpty()) return true;
        // data.list / result.list on a JSON body is a bare JSONPath, not
        // tag.class; on HTML content the same shape stays CSS below.
        if(jsonInput&&part.matches(BARE_JSON_PATH)) return false;
        if(part.startsWith(":")||part.startsWith(".")) {
            // .foo / :contains(x) alone are decided by content (JSON key vs
            // class); combinators/pseudos above already claimed the CSS ones.
            return part.contains(":")&&!part.matches("\\.[A-Za-z_][\\w-]*");
        }
        if(part.startsWith("[")) return !part.matches("\\[\\s*['\"?0-9*\\-].*");
        // tag.class / tag#id / tag[attr] on HTML; bracket contents that look
        // like JSONPath ([0], ['k'], [?(...)]) stay JSON.
        Matcher m=Pattern.compile("^[A-Za-z][\\w-]*([.#\\[:])").matcher(part);
        if(m.find()) {
            if(!m.group(1).equals("[")) return true;
            return !part.matches("^[A-Za-z][\\w-]*\\[\\s*['\"?0-9*\\-].*");
        }
        return false;
    }

    // ---- CSS -----------------------------------------------------------------
    private static final Pattern PSEUDO=Pattern.compile(
        ":(eq|lt|gt)\\(\\s*(-?\\d+)\\s*\\)|:(even|odd|first|last)(?![-\\w(])");
    private List<Object> css(Object input,String part,boolean elements) {
        Element root=input instanceof Element?(Element)input:Jsoup.parse(text(input));
        List<String> pieces=splitTop(part,"@");
        String attr=elements?"":"text"; int end=pieces.size();
        if(!elements&&end>1) {
            String last=pieces.get(end-1).trim();
            // Only an attribute-shaped tail is the attribute; a pseudo-only
            // tail (a@:eq(0)) is another selector segment.
            if(last.matches("[A-Za-z][\\w-]*")) { attr=last; end--; }
        } else if(!elements&&end==1&&Arrays.asList("text","ownText","textNodes","html","all","href","src").contains(part)) { attr=part; end=0; }
        List<Element> selected=new ArrayList<>(); selected.add(root);
        for(int k=0;k<end;k++) {
            String segment=pieces.get(k).trim(); if(segment.isEmpty()) continue;
            List<String> pseudos=new ArrayList<>();
            String css=extractPseudos(segment,pseudos);
            String positions=null;
            boolean exclude=false;
            Matcher suffix=POSITIONS.matcher(css);
            if(suffix.find()) {
                positions=suffix.group(2);
                exclude=suffix.group(1).equals("!");
                css=css.substring(0,suffix.start()).trim();
            } else {
                Matcher dottedBracket=DOTTED_BRACKET_POSITIONS.matcher(css);
                if(dottedBracket.find()) {
                    positions=dottedBracket.group(1).trim();
                    exclude=positions.startsWith("!");
                    if(exclude) positions=positions.substring(1);
                    css=css.substring(0,dottedBracket.start()).trim();
                    positions="["+positions+"]";
                } else {
                    Matcher bracket=BRACKET_POSITIONS.matcher(css);
                    if(bracket.find()) {
                        positions=bracket.group(2).substring(1,bracket.group(2).length()-1).trim();
                        exclude="!".equals(bracket.group(1))||positions.startsWith("!");
                        if(positions.startsWith("!")) positions=positions.substring(1);
                        css=css.substring(0,bracket.start()).trim();
                        positions="["+positions+"]";
                    }
                }
            }
            if(css.startsWith("class.")) css="."+css.substring(6).trim().replace(" ",".");
            else if(css.startsWith("id.")) css="#"+css.substring(3);
            else if(css.startsWith("tag.")) css=css.substring(4);
            else if(css.startsWith("text.")) css=":containsOwn("+css.substring(5)+")";
            List<Element> found=new ArrayList<>();
            for(Element parent:selected) {
                List<Element> matches;
                if(css.isEmpty()&&pseudos.isEmpty()) matches=Collections.singletonList(parent);
                else if(css.isEmpty()) matches=new ArrayList<>(parent.children());
                else {
                    try { matches=new ArrayList<>(parent.select(css)); }
                    catch(RuntimeException e) {
                        // A bad selector degrades to empty for this segment;
                        // it must not take down the whole list page.
                        diag("CSS 选择器无效，已降级为空: "+segment);
                        matches=Collections.emptyList();
                    }
                }
                for(String pseudo:pseudos) matches=applyPseudo(matches,pseudo);
                if(positions==null) found.addAll(matches);
                else addPositions(matches,positions,exclude,found);
            }
            selected=found;
            if(selected.isEmpty()) break;
        }
        List<Object> out=new ArrayList<>();
        for(Element e:selected) {
            if(elements) out.add(e);
            else switch(attr) {
                case "text": out.add(e.text()); break;
                case "ownText": out.add(e.ownText()); break;
                case "textNodes":
                    for(TextNode node:e.textNodes()) {
                        String value=node.getWholeText().trim();
                        if(!value.isEmpty()) out.add(value);
                    }
                    break;
                case "html": out.add(e.html()); break;
                case "all": out.add(e.outerHtml()); break;
                default: out.add(e.attr(attr));
            }
        }
        return out;
    }
    // jQuery positional pseudos Jsoup does not know: :eq/:lt/:gt/:even/:odd/
    // :first/:last become position filters over the matched set, in order.
    private static String extractPseudos(String segment,List<String> pseudos) {
        StringBuilder cleaned=new StringBuilder();
        int i=0,paren=0,bracket=0; char quote=0;
        while(i<segment.length()) {
            char c=segment.charAt(i);
            if(c=='\\') { cleaned.append(segment,i,Math.min(segment.length(),i+2)); i+=2; continue; }
            if(quote!=0) { cleaned.append(c); if(c==quote) quote=0; i++; continue; }
            if(paren==0&&bracket==0&&c==':') {
                Matcher m=PSEUDO.matcher(segment).region(i,segment.length());
                if(m.lookingAt()) {
                    pseudos.add(m.group(1)!=null?m.group(1)+"("+m.group(2)+")":m.group(3));
                    i=m.end(); continue;
                }
            }
            if((c=='\''||c=='"')&&(i==0||!isWordChar(segment.charAt(i-1)))) quote=c;
            else if(c=='(') paren++;
            else if(c==')') paren=Math.max(0,paren-1);
            else if(c=='[') bracket++;
            else if(c==']') bracket=Math.max(0,bracket-1);
            cleaned.append(c); i++;
        }
        return cleaned.toString().trim();
    }
    private static List<Element> applyPseudo(List<Element> matches,String pseudo) {
        int size=matches.size();
        List<Element> out=new ArrayList<>();
        if(pseudo.equals("first")) { if(size>0) out.add(matches.get(0)); return out; }
        if(pseudo.equals("last")) { if(size>0) out.add(matches.get(size-1)); return out; }
        if(pseudo.equals("even")||pseudo.equals("odd")) {
            int start=pseudo.equals("even")?0:1;
            for(int i=start;i<size;i+=2) out.add(matches.get(i));
            return out;
        }
        Matcher m=Pattern.compile("(eq|lt|gt)\\((-?\\d+)\\)").matcher(pseudo);
        if(!m.matches()) return matches;
        int n=Integer.parseInt(m.group(2));
        int index=n<0?size+n:n;
        for(int i=0;i<size;i++) {
            boolean keep=m.group(1).equals("eq")?i==index:m.group(1).equals("lt")?i<index:i>index;
            if(keep) out.add(matches.get(i));
        }
        return out;
    }
    public static List<Object> flat(Object value) { List<Object> out=new ArrayList<>(); if(value instanceof JSONArray){JSONArray a=(JSONArray)value;for(int i=0;i<a.length();i++)out.add(a.opt(i));}else if(value instanceof Collection)out.addAll((Collection<?>)value);else if(value!=null&&value!=JSONObject.NULL)out.add(value);return out; }
    private boolean isJson(Object input){if(input instanceof JSONObject||input instanceof JSONArray)return true;if(!(input instanceof String))return false;String s=((String)input).trim();if(!s.startsWith("{")&&!s.startsWith("["))return false;try{Object v=new JSONTokener(s).nextValue();return v instanceof JSONObject||v instanceof JSONArray;}catch(Exception e){return false;}}

    // ---- JSONPath --------------------------------------------------------------
    private static final class Unsupported extends RuntimeException {
        Unsupported(String message) { super(message); }
    }
    private static final Object MISSING=new Object();
    private List<Object> json(Object value,String path) {
        if(value instanceof String) {
            try { value=new JSONTokener((String)value).nextValue(); }
            catch(Exception e) { diag("JSONPath 输入不是 JSON，已降级为空: "+path); return Collections.emptyList(); }
        }
        List<Object> current=new ArrayList<>(); current.add(value);
        String p=path.trim();
        if(p.startsWith("$")) p=p.substring(1);
        else if(!p.isEmpty()&&!p.startsWith(".")&&!p.startsWith("[")) p="."+p;
        try {
            int i=0;
            while(i<p.length()) {
                if(p.startsWith("..",i)) {
                    i+=2;
                    if(i<p.length()&&p.charAt(i)=='[') {
                        int close=matchingBracket(p,i);
                        String key=quotedKey(p.substring(i+1,close).trim());
                        if(key==null) throw new Unsupported("..[..]");
                        current=applyKey(current,key,true);
                        i=close+1;
                    } else {
                        int end=keyEnd(p,i);
                        if(end==i) throw new Unsupported("..");
                        current=applyKey(current,p.substring(i,end),true);
                        i=end;
                    }
                } else if(p.charAt(i)=='.') {
                    int end=keyEnd(p,i+1);
                    if(end==i+1) throw new Unsupported(".");
                    current=applyKey(current,p.substring(i+1,end),false);
                    i=end;
                } else if(p.charAt(i)=='[') {
                    int close=matchingBracket(p,i);
                    current=applyBracket(current,p.substring(i+1,close).trim());
                    i=close+1;
                } else throw new Unsupported(p.substring(i));
                // No early return on empty: a missing intermediate key
                // ($.data.ItemData.length) must not swallow an unsupported
                // tail (.length()) that owes the caller a diagnostic.
            }
        } catch(Unsupported e) {
            // Unsupported shapes degrade to empty plus a diagnostic; they
            // must not throw and empty the whole table.
            diag("暂不支持此 JSONPath 运算，已降级为空: "+path+" ("+e.getMessage()+")");
            return Collections.emptyList();
        }
        return current;
    }
    private static int keyEnd(String p,int from) {
        if(from<p.length()&&p.charAt(from)=='*') return from+1;
        int i=from;
        while(i<p.length()) {
            char c=p.charAt(i);
            if(Character.isLetterOrDigit(c)||c=='_'||c=='-'||c=='$'||c>=0x80) i++; else break;
        }
        return i;
    }
    private static int matchingBracket(String p,int open) {
        int depth=0; char quote=0;
        for(int i=open;i<p.length();i++) {
            char c=p.charAt(i);
            if(c=='\\') { i++; continue; }
            if(quote!=0) { if(c==quote) quote=0; continue; }
            if(c=='\''||c=='"') quote=c;
            else if(c=='['||c=='(') depth++;
            else if(c==']'||c==')') { if(--depth==0) return i; }
        }
        throw new Unsupported("未闭合的 [");
    }
    private static String quotedKey(String token) {
        Matcher m=Pattern.compile("^'([^']*)'$|^\"([^\"]*)\"$").matcher(token);
        return m.matches()?(m.group(1)!=null?m.group(1):m.group(2)):null;
    }
    private List<Object> applyKey(List<Object> current,String key,boolean recursive) {
        List<Object> next=new ArrayList<>();
        for(Object node:current) {
            if(recursive) collect(node,key,next);
            else if(key.equals("*")) {
                if(node instanceof JSONArray) next.addAll(flat(node));
                else if(node instanceof JSONObject) {
                    JSONObject o=(JSONObject)node;
                    for(Iterator<String> it=o.keys();it.hasNext();) next.add(o.opt(it.next()));
                }
            } else if(node instanceof JSONObject) {
                Object n=((JSONObject)node).opt(key);
                if(n!=null&&n!=JSONObject.NULL) next.add(n);
            } else if(node instanceof JSONArray&&key.matches("-?\\d+")) {
                JSONArray a=(JSONArray)node; int n=Integer.parseInt(key);
                if(n<0) n+=a.length();
                if(n>=0&&n<a.length()) next.add(a.opt(n));
            }
        }
        return next;
    }
    private List<Object> applyBracket(List<Object> current,String inside) {
        if(inside.startsWith("?(")&&inside.endsWith(")"))
            return applyFilter(current,inside.substring(2,inside.length()-1).trim());
        if(inside.equals("*")) return applyKey(current,"*",false);
        String key=quotedKey(inside);
        if(key!=null) return applyKey(current,key,false);
        if(inside.matches("-?\\d+")) return applyKey(current,inside,false);
        List<String> union=splitTop(inside,",");
        if(union.size()>1) {
            List<Object> next=new ArrayList<>();
            for(String token:union) {
                String t=token.trim();
                String k=quotedKey(t);
                if(k!=null) next.addAll(applyKey(current,k,false));
                else if(t.matches("-?\\d+")||t.equals("*")) next.addAll(applyKey(current,t,false));
                else throw new Unsupported("union "+t);
            }
            return next;
        }
        Matcher slice=Pattern.compile("^(-?\\d*)\\s*:\\s*(-?\\d*)(?:\\s*:\\s*(-?\\d+))?$").matcher(inside);
        if(slice.matches()) {
            List<Object> next=new ArrayList<>();
            for(Object node:current) if(node instanceof JSONArray) {
                JSONArray a=(JSONArray)node; int size=a.length();
                int step=slice.group(3)==null||slice.group(3).isEmpty()?1:Integer.parseInt(slice.group(3));
                if(step==0) throw new Unsupported("切片步长 0");
                int from=sliceBound(slice.group(1),size,step,step>0?0:size-1);
                int to;
                if(slice.group(2).isEmpty()) to=step>0?size:-1;
                else {
                    to=Integer.parseInt(slice.group(2));
                    if(to<0) to+=size;
                    to=step>0?Math.max(0,Math.min(to,size)):Math.max(-1,Math.min(to,size-1));
                }
                for(long n=from;step>0?n<to:n>to;n+=step) next.add(a.opt((int)n));
            }
            return next;
        }
        throw new Unsupported("["+inside+"]");
    }
    private List<Object> applyFilter(List<Object> current,String expr) {
        List<Object> next=new ArrayList<>();
        for(Object node:current) for(Object item:flat(node))
            if(filterMatches(item,expr)) next.add(item);
        return next;
    }
    private static final Pattern FILTER_PATH=Pattern.compile(
        "^@((?:\\.[A-Za-z_\\u0080-\\uffff][\\w\\u0080-\\uffff-]*|\\[(?:'[^']*'|\"[^\"]*\"|-?\\d+)\\])*)$");
    private boolean filterMatches(Object item,String expr) {
        String e=expr.trim();
        boolean negate=e.startsWith("!");
        if(negate) e=e.substring(1).trim();
        Matcher existence=FILTER_PATH.matcher(e);
        if(existence.matches()) {
            Object v=pathValue(item,existence.group(1));
            boolean exists=v!=MISSING&&v!=null&&v!=JSONObject.NULL;
            return negate?!exists:exists;
        }
        Matcher cmp=Pattern.compile(
            "^@((?:\\.[A-Za-z_\\u0080-\\uffff][\\w\\u0080-\\uffff-]*|\\[(?:'[^']*'|\"[^\"]*\"|-?\\d+)\\])*)\\s*(==|!=|>=|<=|>|<|=~|!~)\\s*(.+)$")
            .matcher(e);
        if(!cmp.matches()) throw new Unsupported("过滤器 "+expr);
        Object actual=pathValue(item,cmp.group(1));
        if(actual==MISSING||actual==null||actual==JSONObject.NULL)
            return cmp.group(2).equals("!=")&&!isNullLiteral(cmp.group(3).trim());
        String raw=cmp.group(3).trim(), op=cmp.group(2);
        if(isNullLiteral(raw)) return op.equals("==")?false:op.equals("!=");
        String expected=quotedKey(raw);
        if(expected==null&&raw.startsWith("/")&&raw.lastIndexOf('/')>0)
            expected=raw.substring(1,raw.lastIndexOf('/'));
        if(op.equals("=~")||op.equals("!~")) {
            if(expected==null) throw new Unsupported("正则过滤器 "+expr);
            boolean found;
            try { found=Pattern.compile(expected).matcher(text(actual)).find(); }
            catch(PatternSyntaxException ex) { throw new Unsupported("过滤器正则无效 "+expected); }
            return op.equals("=~")?found:!found;
        }
        if(expected==null) expected=raw;
        if(actual instanceof Number&&expected.matches("-?[0-9.]+")) {
            double x=((Number)actual).doubleValue(), y=Double.parseDouble(expected);
            switch(op) {
                case "==": return x==y;
                case "!=": return x!=y;
                case ">": return x>y;
                case "<": return x<y;
                case ">=": return x>=y;
                default: return x<=y;
            }
        }
        if(actual instanceof Boolean&&(expected.equals("true")||expected.equals("false"))) {
            boolean eq=actual.equals(Boolean.valueOf(expected));
            return op.equals("==")?eq:op.equals("!=")?!eq:false;
        }
        String x=text(actual);
        switch(op) {
            case "==": return x.equals(expected);
            case "!=": return !x.equals(expected);
            case ">": return x.compareTo(expected)>0;
            case "<": return x.compareTo(expected)<0;
            case ">=": return x.compareTo(expected)>=0;
            default: return x.compareTo(expected)<=0;
        }
    }
    private static boolean isNullLiteral(String raw) { return raw.equals("null"); }
    private static Object pathValue(Object item,String path) {
        Object node=item;
        Matcher tokens=Pattern.compile("\\.([A-Za-z_\\u0080-\\uffff][\\w\\u0080-\\uffff-]*)|\\['([^']*)'\\]|\\[\"([^\"]*)\"\\]|\\[(-?\\d+)\\]").matcher(path);
        while(tokens.find()) {
            String key=tokens.group(1)!=null?tokens.group(1):tokens.group(2)!=null?tokens.group(2):tokens.group(3);
            if(key!=null) {
                if(!(node instanceof JSONObject)) return MISSING;
                node=((JSONObject)node).opt(key);
                if(node==null) return MISSING;
            } else {
                if(!(node instanceof JSONArray)) return MISSING;
                JSONArray a=(JSONArray)node; int n=Integer.parseInt(tokens.group(4));
                if(n<0) n+=a.length();
                if(n<0||n>=a.length()) return MISSING;
                node=a.opt(n);
            }
        }
        return node;
    }
    private void collect(Object node,String key,List<Object> out){
        if(node instanceof JSONObject){JSONObject o=(JSONObject)node;for(Iterator<String> i=o.keys();i.hasNext();){String k=i.next();Object v=o.opt(k);if(key.equals("*")||key.equals(k)){if(v!=null&&v!=JSONObject.NULL)out.add(v);}collect(v,key,out);}}
        else if(node instanceof JSONArray){JSONArray a=(JSONArray)node;for(int i=0;i<a.length();i++)collect(a.opt(i),key,out);}
    }

    // ---- XPath -------------------------------------------------------------------
    // [n] is the n-th match among siblings sharing a parent (not
    // :nth-of-type); predicates are parsed with quote/bracket awareness so a
    // '/' inside a predicate string never splits a step. contains(@attr,'x'),
    // starts-with, not(...), last(), position() and union are supported;
    // anything else degrades to empty plus a diagnostic.
    private List<Object> xpath(Object input,String expr,boolean elements) {
        List<String> branches=splitXpathUnion(expr.trim());
        if(branches.size()>1) {
            List<Object> out=new ArrayList<>();
            Set<Object> seen=Collections.newSetFromMap(new IdentityHashMap<Object,Boolean>());
            for(String branch:branches)
                for(Object v:xpathSingle(input,branch,elements))
                    if(seen.add(v)) out.add(v);
            return out;
        }
        return xpathSingle(input,expr.trim(),elements);
    }
    private static List<String> splitXpathUnion(String expr) {
        List<String> parts=new ArrayList<>();
        int from=0,bracket=0,paren=0; char quote=0;
        for(int i=0;i<expr.length();i++) {
            char c=expr.charAt(i);
            if(c=='\\') { i++; continue; }
            if(quote!=0) { if(c==quote) quote=0; continue; }
            if(c=='\''||c=='"') quote=c;
            else if(c=='[') bracket++;
            else if(c==']') bracket=Math.max(0,bracket-1);
            else if(c=='(') paren++;
            else if(c==')') paren=Math.max(0,paren-1);
            else if(c=='|'&&bracket==0&&paren==0) {
                if(i+1<expr.length()&&expr.charAt(i+1)=='|') { i++; continue; }
                parts.add(expr.substring(from,i)); from=i+1;
            }
        }
        parts.add(expr.substring(from));
        return parts;
    }
    private List<Object> xpathSingle(Object input,String expr,boolean elements) {
        String e=expr.trim();
        String attr=elements?"":"text";
        if(e.endsWith("/text()")&&bracketBalance(e.substring(0,e.length()-7))==0) {
            attr="text"; e=e.substring(0,e.length()-7);
        } else {
            Matcher am=Pattern.compile("/@([A-Za-z_][\\w-]*)$").matcher(e);
            if(am.find()&&bracketBalance(e.substring(0,am.start()))==0) {
                attr=am.group(1); e=e.substring(0,am.start());
            }
        }
        Element root=input instanceof Element?(Element)input:Jsoup.parse(text(input));
        if(e.isEmpty()||e.equals(".")) return xpathOut(Collections.singletonList(root),attr,elements);
        Matcher bareAttr=Pattern.compile("^@([A-Za-z_][\\w-]*)$").matcher(e);
        if(bareAttr.matches()) return xpathOut(Collections.singletonList(root),bareAttr.group(1),elements);
        List<Element> context=new ArrayList<>(); context.add(root);
        int i=0;
        boolean descendant=false, first=true;
        // A leading // step is descendant-or-self: a bookList row that IS the
        // anchor must match //a/@href, not only anchors nested inside it.
        // Later // steps keep strict descendant semantics (//div//div does
        // not re-match the outer div).
        boolean firstStep=true;
        while(i<e.length()) {
            if(e.startsWith("//",i)) { descendant=true; i+=2; }
            else if(e.charAt(i)=='/') { descendant=false; i++; }
            else if(e.startsWith(".//",i)) { descendant=true; i+=3; }
            else if(e.startsWith("./",i)) { descendant=false; i+=2; }
            else if(!first) { diag("暂不支持此 XPath，已降级为空: "+expr); return Collections.emptyList(); }
            if(i>=e.length()) break;
            int stepEnd=i,bracket=0; char quote=0;
            while(stepEnd<e.length()) {
                char c=e.charAt(stepEnd);
                if(c=='\\') { stepEnd+=2; continue; }
                if(quote!=0) { if(c==quote) quote=0; stepEnd++; continue; }
                if(c=='\''||c=='"') quote=c;
                else if(c=='[') bracket++;
                else if(c==']') bracket=Math.max(0,bracket-1);
                else if(c=='/'&&bracket==0) break;
                stepEnd++;
            }
            String step=e.substring(i,stepEnd).trim();
            i=stepEnd; first=false;
            if(step.isEmpty()||step.equals(".")) continue;
            if(step.equals("..")) {
                List<Element> parents=new ArrayList<>();
                for(Element el:context) if(el.parent()!=null&&!parents.contains(el.parent())) parents.add(el.parent());
                context=parents; descendant=false; firstStep=false; continue;
            }
            Matcher sm=Pattern.compile("^([A-Za-z*][\\w-]*)(.*)$",Pattern.DOTALL).matcher(step);
            if(!sm.matches()) { diag("暂不支持此 XPath 步骤，已降级为空: "+step); return Collections.emptyList(); }
            String tag=sm.group(1), rest=sm.group(2).trim();
            List<String> predicates=new ArrayList<>();
            while(!rest.isEmpty()) {
                if(!rest.startsWith("[")) { diag("暂不支持此 XPath 步骤，已降级为空: "+step); return Collections.emptyList(); }
                int close=matchingBracket(rest,0);
                predicates.add(rest.substring(1,close).trim());
                rest=rest.substring(close+1).trim();
            }
            List<Element> candidates=new ArrayList<>();
            Set<Element> seen=Collections.newSetFromMap(new IdentityHashMap<Element,Boolean>());
            for(Element ctx:context) {
                List<Element> pool=descendant?ctx.getAllElements():ctx.children();
                for(Element el:pool) {
                    if(el==ctx&&!(descendant&&firstStep)) continue;
                    if(!tag.equals("*")&&!el.tagName().equalsIgnoreCase(tag)) continue;
                    if(seen.add(el)) candidates.add(el);
                }
            }
            for(String predicate:predicates) {
                candidates=applyPredicate(candidates,predicate);
                if(candidates==null) { diag("暂不支持此 XPath 谓词，已降级为空: ["+predicate+"]"); return Collections.emptyList(); }
            }
            context=candidates;
            descendant=false;
            firstStep=false;
            if(context.isEmpty()) break;
        }
        return xpathOut(context,attr,elements);
    }
    private static int bracketBalance(String s) {
        int depth=0; char quote=0;
        for(int i=0;i<s.length();i++) {
            char c=s.charAt(i);
            if(c=='\\') { i++; continue; }
            if(quote!=0) { if(c==quote) quote=0; continue; }
            if(c=='\''||c=='"') quote=c;
            else if(c=='[') depth++;
            else if(c==']') depth--;
        }
        return depth;
    }
    private List<Object> xpathOut(List<Element> elements,String attr,boolean asElements) {
        List<Object> out=new ArrayList<>();
        for(Element el:elements) out.add(asElements?el:attr.equals("text")?el.text():el.attr(attr));
        return out;
    }
    // Returns null for an unsupported predicate.
    private List<Element> applyPredicate(List<Element> candidates,String predicate) {
        String pred=predicate.trim();
        Matcher position=Pattern.compile("^(\\d+|last\\(\\)|position\\(\\)\\s*(==|=|!=|>=|<=|>|<)\\s*(\\d+))$").matcher(pred);
        if(position.matches()) {
            Map<Element,List<Element>> byParent=new LinkedHashMap<>();
            for(Element el:candidates) {
                Element parent=el.parent();
                List<Element> group=byParent.get(parent);
                if(group==null) { group=new ArrayList<>(); byParent.put(parent,group); }
                group.add(el);
            }
            Set<Element> keep=Collections.newSetFromMap(new IdentityHashMap<Element,Boolean>());
            for(List<Element> group:byParent.values()) {
                for(int idx=0;idx<group.size();idx++) {
                    int pos=idx+1; boolean ok;
                    if(position.group(1).equals("last()")) ok=pos==group.size();
                    else if(position.group(2)!=null) {
                        int n=Integer.parseInt(position.group(3));
                        switch(position.group(2)) {
                            case "=": case "==": ok=pos==n; break;
                            case "!=": ok=pos!=n; break;
                            case ">": ok=pos>n; break;
                            case "<": ok=pos<n; break;
                            case ">=": ok=pos>=n; break;
                            default: ok=pos<=n;
                        }
                    } else ok=pos==Integer.parseInt(position.group(1));
                    if(ok) keep.add(group.get(idx));
                }
            }
            List<Element> out=new ArrayList<>();
            for(Element el:candidates) if(keep.contains(el)) out.add(el);
            return out;
        }
        List<Element> out=new ArrayList<>();
        for(Element el:candidates) {
            Boolean ok=predicateMatches(el,pred);
            if(ok==null) return null;
            if(ok) out.add(el);
        }
        return out;
    }
    // Null means unsupported.
    private Boolean predicateMatches(Element el,String pred) {
        List<String> ors=splitTopWord(pred," or ");
        if(ors.size()>1) {
            boolean any=false;
            for(String part:ors) {
                Boolean ok=predicateMatches(el,part);
                if(ok==null) return null;
                any|=ok;
            }
            return any;
        }
        List<String> ands=splitTopWord(pred," and ");
        if(ands.size()>1) {
            for(String part:ands) {
                Boolean ok=predicateMatches(el,part);
                if(ok==null) return null;
                if(!ok) return false;
            }
            return true;
        }
        String p=pred.trim();
        if(p.startsWith("not(")&&p.endsWith(")")) {
            Boolean inner=predicateMatches(el,p.substring(4,p.length()-1));
            return inner==null?null:!inner;
        }
        Matcher m=Pattern.compile("^@([\\w-]+)$").matcher(p);
        if(m.matches()) return el.hasAttr(m.group(1));
        m=Pattern.compile("^@([\\w-]+)\\s*=\\s*(?:'([^']*)'|\"([^\"]*)\")$").matcher(p);
        if(m.matches()) {
            String value=m.group(2)!=null?m.group(2):m.group(3);
            if(m.group(1).equals("class")) {
                // Sources write [@class='a b'] for "has these classes"; exact
                // string equality would miss class="a b extra" rows the old
                // CSS translation matched.
                for(String token:value.trim().split("\\s+"))
                    if(!token.isEmpty()&&!el.hasClass(token)) return false;
                return true;
            }
            return el.attr(m.group(1)).equals(value);
        }
        m=Pattern.compile("^(contains|starts-with)\\(\\s*(@[\\w-]+|text\\(\\)|\\.|normalize-space\\(\\))\\s*,\\s*(?:'([^']*)'|\"([^\"]*)\")\\s*\\)$").matcher(p);
        if(m.matches()) {
            String haystack=m.group(2).startsWith("@")?el.attr(m.group(2).substring(1)):el.text();
            String needle=m.group(3)!=null?m.group(3):m.group(4);
            return m.group(1).equals("contains")?haystack.contains(needle):haystack.startsWith(needle);
        }
        m=Pattern.compile("^(?:text\\(\\)|\\.|normalize-space\\(\\))\\s*=\\s*(?:'([^']*)'|\"([^\"]*)\")$").matcher(p);
        if(m.matches()) return el.text().equals(m.group(1)!=null?m.group(1):m.group(2));
        return null;
    }
    private static List<String> splitTopWord(String s,String word) {
        List<String> parts=new ArrayList<>();
        int from=0,paren=0,bracket=0; char quote=0;
        for(int i=0;i<s.length();i++) {
            char c=s.charAt(i);
            if(c=='\\') { i++; continue; }
            if(quote!=0) { if(c==quote) quote=0; continue; }
            if(c=='\''||c=='"') { quote=c; continue; }
            if(c=='(') paren++;
            else if(c==')') paren=Math.max(0,paren-1);
            else if(c=='[') bracket++;
            else if(c==']') bracket=Math.max(0,bracket-1);
            else if(paren==0&&bracket==0&&s.startsWith(word,i)) {
                parts.add(s.substring(from,i)); i+=word.length()-1; from=i+1;
            }
        }
        parts.add(s.substring(from));
        return parts;
    }
    public static String text(Object v) {if(v==null||v==JSONObject.NULL)return "";if(v instanceof Element)return ((Element)v).outerHtml();if(v instanceof Number){double d=((Number)v).doubleValue();if(Double.isFinite(d)&&d==Math.rint(d)&&Math.abs(d)<1e15)return String.valueOf((long)d);}return String.valueOf(v);}
}
