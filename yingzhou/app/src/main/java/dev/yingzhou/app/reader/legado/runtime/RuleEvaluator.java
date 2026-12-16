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
    public RuleEvaluator(Scripts scripts) { this.scripts=scripts; }
    public void setVariableStore(Map<String,String> store) { if(store!=null) variables=store; }
    public String variable(String key) { String v=variables.get(key); return v==null?"":v; }
    // Archive getString returns the first match; joining every match corrupts
    // bookUrl/name when a row contains several anchors (multi-line href rejected).
    public String string(Object input,String rule) { for(Object v:values(input,rule,false)) if(v!=null&&v!=JSONObject.NULL&&!text(v).trim().isEmpty()) return text(v); return ""; }
    public List<Object> values(Object input,String raw,boolean elements) {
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
        // Archive interpolates {{...}} inside field rules (e.g. chapterUrl
        // "https://host{{@@a@href}}"); without this the template reaches Jsoup as CSS.
        if(rule.contains("{{")&&!rule.startsWith("<js>")&&!rule.startsWith("@js:")) {
            Matcher tm=Pattern.compile("\\{\\{([^{}]+)\\}\\}").matcher(rule);
            StringBuffer expanded=new StringBuffer();boolean any=false;
            while(tm.find()){any=true;Object v=scripts.eval(tm.group(1).trim(),input);
                tm.appendReplacement(expanded,Matcher.quoteReplacement(text(v)));}
            if(any){tm.appendTail(expanded);String literal=expanded.toString();
                // A rule with literal text around {{}} is a template, not a selector:
                // the expanded text itself is the value (chapterUrl, coverUrl, ...).
                boolean hasLiteral=!rule.replaceAll("\\{\\{[^{}]+\\}\\}","").trim().isEmpty();
                return hasLiteral?flat(literal):values(input,literal,elements);}
        }
        if(rule.startsWith("<js>")) {int end=rule.indexOf("</js>"); if(end<0) throw new IllegalArgumentException("JS 规则未闭合"); Object v=scripts.eval(rule.substring(4,end),input);String tail=rule.substring(end+5);return tail.trim().isEmpty()?flat(v):values(v,tail,elements);}
        if(rule.startsWith("@js:")||rule.startsWith("@js:")) return flat(scripts.eval(rule.substring(4),input));
        int js=rule.indexOf("@js:"); if(js>=0) return flat(scripts.eval(rule.substring(js+4),string(input,rule.substring(0,js))));
        String[] replacement=rule.split("##",-1); String expression=replacement[0];
        for(String alternative:expression.split("\\|\\|")) {
            String alt=alternative.trim();
            if(alt.startsWith("<js>")) {int end=alt.indexOf("</js>"); if(end>=0){Object v=scripts.eval(alt.substring(4,end),input);String tail=alt.substring(end+5);List<Object> out=tail.trim().isEmpty()?flat(v):values(v,tail,elements);if(!out.isEmpty())return out;continue;}}
            List<Object> out=new ArrayList<>();
            for(String part:alternative.split("&&")){List<Object> selected=select(input,part.trim(),elements);if(elements)for(Object value:selected)out.addAll(flat(value));else out.addAll(selected);}
            if(!elements) {List<Object> cleaned=new ArrayList<>();for(Object v:out) {String s=text(v);if(replacement.length>1&&!replacement[1].isEmpty()) s=s.replaceAll(replacement[1],replacement.length>2?replacement[2]:"");if(!s.trim().isEmpty()) cleaned.add(s.trim());}out=cleaned;}
            if(!out.isEmpty()) return out;
        } return Collections.emptyList();
    }
    private String extractPuts(Object input,String rule) {
        StringBuilder out=new StringBuilder(); int at=0;
        while(true) {
            int start=rule.indexOf("@put:{",at); if(start<0) { out.append(rule.substring(at)); break; }
            out.append(rule,at,start);
            int depth=0,end=-1;
            for(int i=start+5;i<rule.length();i++) { char c=rule.charAt(i); if(c=='{')depth++; else if(c=='}'&&--depth==0){end=i;break;} }
            if(end<0) { out.append(rule.substring(start)); break; } // unbalanced: leave for the normal pipeline to reject/ignore
            String body=rule.substring(start+6,end);
            for(String entry:splitTopLevel(body)) {
                int colon=entry.indexOf(':'); if(colon<=0) continue;
                String key=entry.substring(0,colon).trim(), sub=entry.substring(colon+1).trim();
                if(!key.matches("[A-Za-z0-9_\\-]{1,64}")||sub.isEmpty()) continue;
                try { variables.put(key,string(input,sub)); } catch(RuntimeException ignored) { /* a bad sub-rule must not kill the field */ }
            }
            at=end+1;
        }
        return out.toString().trim();
    }
    private static List<String> splitTopLevel(String body) {
        List<String> parts=new ArrayList<>(); int depth=0,from=0;
        for(int i=0;i<body.length();i++) { char c=body.charAt(i);
            if(c=='{'||c=='['||c=='(')depth++; else if(c=='}'||c==']'||c==')')depth--;
            else if(c==','&&depth==0){parts.add(body.substring(from,i));from=i+1;} }
        parts.add(body.substring(from)); return parts;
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

    private List<Object> select(Object input,String part,boolean elements) {
        boolean explicitJson=part.regionMatches(true,0,"@Json:",0,6);
        if(explicitJson)part=part.substring(6);
        boolean explicitCss=part.regionMatches(true,0,"@css:",0,5)||part.startsWith("@@");
        if(part.regionMatches(true,0,"@css:",0,5))part=part.substring(5);else if(part.startsWith("@@"))part=part.substring(2);
        // Archive selects JSON mode from the content, even for bare paths such as data/books/name.
        if(part.startsWith("//")||part.regionMatches(true,0,"@XPath:",0,7))return xpath(input,part.startsWith("//")?part:part.substring(7),elements);
        // Only JSON-shaped rules use JSON mode; a CSS rule meeting a JSON/WAF body yields empty, not an error.
        if(!explicitCss&&(explicitJson||part.startsWith("$")||input instanceof JSONObject||input instanceof JSONArray||(isJson(input)&&part.matches("[A-Za-z_][\\w-]*(\\.[A-Za-z_*][\\w-]*|\\[[^\\]]+\\])*"))))return json(input,part);
        Element root=input instanceof Element?(Element)input:Jsoup.parse(text(input));
        String[] pieces=part.split("@",-1); String attr=elements?"":"text"; int end=pieces.length;
        if(!elements&&end>1) {attr=pieces[--end];}
        else if(!elements&&end==1&&Arrays.asList("text","ownText","textNodes","html","all","href","src").contains(part)) {attr=part;end=0;}
        List<Element> selected=new ArrayList<>();selected.add(root);
        for(int k=0;k<end;k++) {
            String css=pieces[k].trim(); if(css.isEmpty()) continue;
            Matcher suffix=POSITIONS.matcher(css);
            String positions=null;
            boolean exclude=false;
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
            if(css.startsWith("class.")) css="."+css.substring(6).trim().replace(" ","."); else if(css.startsWith("id.")) css="#"+css.substring(3); else if(css.startsWith("tag.")) css=css.substring(4);else if(css.startsWith("text.")) css=":containsOwn("+css.substring(5)+")";
            List<Element> found=new ArrayList<>();
            for(Element parent:selected) {
                List<Element> matches=css.isEmpty()?Collections.singletonList(parent):parent.select(css);
                if(positions==null)found.addAll(matches);
                else addPositions(matches,positions,exclude,found);
            }
            selected=found;
        }
        List<Object> out=new ArrayList<>();
        for(Element e:selected) {
            if(elements)out.add(e);
            else switch(attr){
                case "text": out.add(e.text()); break;
                case "ownText": out.add(e.ownText()); break;
                case "textNodes":
                    for(TextNode node:e.textNodes()) {
                        String value=node.getWholeText().trim();
                        if(!value.isEmpty())out.add(value);
                    }
                    break;
                case "html": out.add(e.html()); break;
                case "all": out.add(e.outerHtml()); break;
                default: out.add(e.attr(attr));
            }
        }
        return out;
    }
    public static List<Object> flat(Object value) { List<Object> out=new ArrayList<>(); if(value instanceof JSONArray){JSONArray a=(JSONArray)value;for(int i=0;i<a.length();i++)out.add(a.opt(i));}else if(value instanceof Collection)out.addAll((Collection<?>)value);else if(value!=null&&value!=JSONObject.NULL)out.add(value);return out; }
    private boolean isJson(Object input){if(input instanceof JSONObject||input instanceof JSONArray)return true;if(!(input instanceof String))return false;String s=((String)input).trim();if(!s.startsWith("{")&&!s.startsWith("["))return false;try{Object v=new JSONTokener(s).nextValue();return v instanceof JSONObject||v instanceof JSONArray;}catch(Exception e){return false;}}
    private List<Object> json(Object value,String path) {
        if(value instanceof String) {try{value=new JSONTokener((String)value).nextValue();}catch(Exception e){return Collections.emptyList();}}
        List<Object> current=new ArrayList<>();current.add(value);String p=path.trim();if(p.startsWith("$"))p=p.substring(1);else if(!p.isEmpty()&&!p.startsWith(".")&&!p.startsWith("["))p="."+p;
        Matcher tokens=Pattern.compile("\\.\\.([A-Za-z_\\u0080-\\uffff][\\w\\u0080-\\uffff-]*|\\*)|\\.([A-Za-z_\\u0080-\\uffff][\\w\\u0080-\\uffff-]*|\\*)|\\[['\"]([^'\"]+)['\"]\\]|\\[(-?\\d+|\\*)\\]|\\[(-?\\d*)\\s*:\\s*(-?\\d*)\\]|\\[\\?\\(\\s*@\\.([A-Za-z_][\\w-]*)\\s*(==|!=|>=|<=|>|<)\\s*(?:'([^']*)'|\"([^\"]*)\"|(-?[0-9.]+))\\s*\\)\\]").matcher(p);int cursor=0;
        while(tokens.find()) {if(tokens.start()!=cursor)throw new IllegalArgumentException("暂不支持此 JSONPath 运算");cursor=tokens.end();boolean recursive=tokens.group(1)!=null;String key=recursive?tokens.group(1):tokens.group(2)!=null?tokens.group(2):tokens.group(3)!=null?tokens.group(3):tokens.group(4);List<Object> next=new ArrayList<>();
            if(tokens.group(5)!=null||tokens.group(6)!=null){for(Object node:current)if(node instanceof JSONArray){JSONArray a=(JSONArray)node;int from=tokens.group(5).isEmpty()?0:Integer.parseInt(tokens.group(5));int to=tokens.group(6).isEmpty()?a.length():Integer.parseInt(tokens.group(6));if(from<0)from+=a.length();if(to<0)to+=a.length();for(int i=Math.max(0,from);i<Math.min(a.length(),to);i++)next.add(a.opt(i));}current=next;continue;}
            if(tokens.group(7)!=null){String field=tokens.group(7),op=tokens.group(8);String expected=tokens.group(9)!=null?tokens.group(9):tokens.group(10)!=null?tokens.group(10):tokens.group(11);
                for(Object node:current)for(Object item:flat(node))if(item instanceof JSONObject){Object actual=((JSONObject)item).opt(field);if(actual==null||actual==JSONObject.NULL)continue;boolean ok;
                    if(actual instanceof Number&&expected.matches("-?[0-9.]+")){double x=((Number)actual).doubleValue(),y=Double.parseDouble(expected);ok=op.equals("==")?x==y:op.equals("!=")?x!=y:op.equals(">")?x>y:op.equals("<")?x<y:op.equals(">=")?x>=y:x<=y;}
                    else {String x=text(actual);ok=op.equals("==")?x.equals(expected):op.equals("!=")?!x.equals(expected):false;}
                    if(ok)next.add(item);}
                current=next;continue;}
            for(Object node:current) {if(recursive)collect(node,key,next);
                else if(key.equals("*")){if(node instanceof JSONArray)next.addAll(flat(node));else if(node instanceof JSONObject){JSONObject o=(JSONObject)node;for(Iterator<String> i=o.keys();i.hasNext();)next.add(o.opt(i.next()));}}
                else if(node instanceof JSONObject){Object n=((JSONObject)node).opt(key);if(n!=null&&n!=JSONObject.NULL)next.add(n);}
                else if(node instanceof JSONArray&&key.matches("-?\\d+")){JSONArray a=(JSONArray)node;int n=Integer.parseInt(key);if(n<0)n+=a.length();if(n>=0&&n<a.length())next.add(a.opt(n));}}
            current=next;
        } if(cursor!=p.length())throw new IllegalArgumentException("暂不支持此 JSONPath 运算");return current;
    }
    private void collect(Object node,String key,List<Object> out){
        if(node instanceof JSONObject){JSONObject o=(JSONObject)node;for(Iterator<String> i=o.keys();i.hasNext();){String k=i.next();Object v=o.opt(k);if(key.equals("*")||key.equals(k)){if(v!=null&&v!=JSONObject.NULL)out.add(v);}collect(v,key,out);}}
        else if(node instanceof JSONArray){JSONArray a=(JSONArray)node;for(int i=0;i<a.length();i++)collect(a.opt(i),key,out);}
    }
    private List<Object> xpath(Object input,String expr,boolean elements){
        // Translate the common Legado XPath subset to Jsoup CSS; unsupported shapes yield empty.
        String e=expr.trim();String attr=elements?"":"text";
        Matcher am=Pattern.compile("/@([A-Za-z_][\\w-]*)$").matcher(e);
        if(am.find()){attr=am.group(1);e=e.substring(0,am.start());}
        if(e.endsWith("/text()")){attr="text";e=e.substring(0,e.length()-7);}
        StringBuilder css=new StringBuilder();
        for(String step:e.split("/")){if(step.isEmpty())continue;
            Matcher sm=Pattern.compile("^([A-Za-z*][\\w-]*)(?:\\[(.+)\\])?$").matcher(step);
            if(!sm.matches())return Collections.emptyList();
            if(css.length()>0)css.append(' ');
            if(!sm.group(1).equals("*"))css.append(sm.group(1));
            String pred=sm.group(2);
            if(pred!=null){Matcher pm=Pattern.compile("@([\\w-]+)\\s*=\\s*['\"]([^'\"]*)['\"]").matcher(pred);
                boolean any=false;while(pm.find()){any=true;String v=pm.group(2);
                    if(pm.group(1).equals("class")){for(String c:v.trim().split("\\s+"))if(!c.isEmpty())css.append('.').append(c);}
                    else if(pm.group(1).equals("id"))css.append('#').append(v);
                    else css.append('[').append(pm.group(1)).append("='").append(v.replace("'","")).append("']");}
                Matcher cm=Pattern.compile("contains\\(@([\\w-]+)\\s*,\\s*['\"]([^'\"]*)['\"]\\)").matcher(pred);
                while(cm.find()){any=true;css.append('[').append(cm.group(1)).append("*='").append(cm.group(2).replace("'","")).append("']");}
                if(!any&&!pred.matches("\\d+"))return Collections.emptyList();
                if(pred.matches("\\d+"))css.append(":nth-of-type(").append(pred).append(')');}
            if(css.length()==0)css.append('*');}
        if(css.length()==0)return Collections.emptyList();
        Element root=input instanceof Element?(Element)input:Jsoup.parse(text(input));
        List<Object> out=new ArrayList<>();
        try{for(Element el:root.select(css.toString()))out.add(elements?el:attr.equals("text")?el.text():el.attr(attr));}
        catch(Exception ignored){return Collections.emptyList();}
        return out;
    }
    public static String text(Object v) {if(v==null||v==JSONObject.NULL)return "";if(v instanceof Element)return ((Element)v).outerHtml();if(v instanceof Number){double d=((Number)v).doubleValue();if(Double.isFinite(d)&&d==Math.rint(d)&&Math.abs(d)<1e15)return String.valueOf((long)d);}return String.valueOf(v);}
}
