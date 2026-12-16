package dev.yingzhou.app.reader.legado.runtime;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.ArrayList;
import java.util.List;

/** Rule-splitting / pipeline / pseudo / JSONPath / XPath / template fixes. */
public class RuleEvaluatorFix2Test {
    private final RuleEvaluator rules = new RuleEvaluator((code, input) -> {
        throw new AssertionError("Unexpected JS: " + code);
    });
    private String joined(Object input, String rule) {
        List<String> out = new ArrayList<>();
        for (Object v : rules.values(input, rule, false)) out.add(String.valueOf(v));
        return String.join("\n", out);
    }

    // 1. Quote/paren-aware splitting; ##regex##repl##extra = replace first.
    @Test public void splittingIgnoresQuotedAndParenthesisedOperators() {
        String html = "<a href='/x?a=1||b=2' title='a&&b'>甲</a><a href='/y'>乙</a>"
            + "<p data-x='a##b'>丙</p><span>丁||戊</span>";
        assertEquals("a&&b", rules.string(html, "a[href*='||']@title"));
        assertEquals("丙", rules.string(html, "p[data-x='a##b']@text"));
        assertEquals("丁||戊", rules.string(html, "span:contains(||)@text"));
        assertEquals("甲", rules.string(html, "a[title='a&&b']@text"));
    }
    @Test public void replacementThirdSegmentMeansReplaceFirst() {
        assertEquals("baa", rules.string("<p>aaa</p>", "p@text##a##b##1"));
        assertEquals("bbb", rules.string("<p>aaa</p>", "p@text##a##b"));
        assertEquals("xx", rules.string("<p>ab</p>", "p@text##(a||b)##x"));
    }

    // 2. && joins for intro/kind shapes, first-only for bookUrl/name shapes.
    @Test public void andJoinVersusSingleValueShape() {
        String html = "<div><p>第一段</p><p>第二段</p><a href='/book/1'>书名</a></div>";
        assertEquals("第一段\n第二段", rules.string(html, "p.0@text&&p.1@text"));
        assertEquals("/book/1", rules.string(html, "a@href&&p.0@text"));
        assertEquals("第一段", rules.string(html, ".missing@text||p.0@text"));
        String json = "{\"name\":\"甲\",\"kind\":\"玄幻\",\"author\":\"乙\"}";
        assertEquals("甲", rules.string(json, "$.name&&$.author"));
        assertEquals("玄幻\n乙", rules.string(json, "$.kind&&$.author"));
    }

    // 3. Mid-rule <js> tail pipeline; unsupported JSONPath degrades.
    @Test public void midJsPipelineAndJsonDegrade() throws Exception {
        RuleEvaluator js = new RuleEvaluator((code, input) -> {
            if (code.equals("names")) {
                JSONArray array = (JSONArray) input;
                List<Object> out = new ArrayList<>();
                for (int i = 0; i < array.length(); i++) out.add(array.optJSONObject(i).optString("n"));
                return out;
            }
            if (code.equals("first")) return ((JSONArray) input).optJSONObject(0);
            throw new AssertionError("Unexpected JS: " + code);
        });
        String json = "{\"data\":{\"ItemData\":[{\"n\":\"甲\"},{\"n\":\"乙\"}]}}";
        assertEquals("[甲, 乙]", js.values(json, "$..ItemData<js>names</js>", false).toString());
        assertEquals("甲", js.string(json, "$..ItemData<js>first</js>$.n"));
        assertTrue(rules.values(json, "$.data.ItemData.length()", false).isEmpty());
        assertFalse(rules.diagnostics().isEmpty());
    }

    // 4. jQuery positional pseudos; bad selector degrades to empty.
    @Test public void jqueryPseudosAndBadSelectorDegrade() {
        String html = "<main><p>A</p><p>B</p><p>C</p><p>D</p></main>";
        assertEquals("B", rules.string(html, "p:eq(1)@text"));
        assertEquals("D", rules.string(html, "p:eq(-1)@text"));
        assertEquals("A\nB", joined(html, "p:lt(2)@text"));
        assertEquals("C\nD", joined(html, "p:gt(1)@text"));
        assertEquals("A\nC", joined(html, "p:even@text"));
        assertEquals("B\nD", joined(html, "p:odd@text"));
        assertEquals("A", rules.string(html, "p:first@text"));
        assertEquals("D", rules.string(html, "p:last@text"));
        assertEquals("B", rules.string(html, "main@:eq(1)@text"));
        assertTrue(rules.values(html, "p[[[@text", false).isEmpty());
        assertFalse(rules.diagnostics().isEmpty());
    }

    // 5. JSONPath union + existence filter; CSS shapes stay CSS on JSON.
    @Test public void jsonUnionExistenceAndModeShape() {
        String json = "{\"data\":{\"a\":\"甲\",\"b\":\"乙\"},"
            + "\"list\":[{\"n\":\"x\",\"vip\":1},{\"n\":\"y\"},{\"n\":\"z\",\"vip\":0}]}";
        assertEquals("甲\n乙", joined(json, "$.data['a','b']"));
        assertEquals(2, rules.values(json, "$.list[?(@.vip)]", false).size());
        assertEquals("x", rules.string(json, "$.list[?(@.vip==1)].n"));
        assertTrue(rules.values(json, "class.foo@text", false).isEmpty());
        assertTrue(rules.values(json, "tag.a@href", false).isEmpty());
        assertEquals(3, rules.values("{\"result\":{\"list\":[1,2,3]}}", "result.list", true).size());
    }

    // 6. XPath [n] per parent, contains/last/union, '/' inside predicates.
    @Test public void xpathSemantics() {
        String html = "<div><span>s1</span><p>p1</p><em>e1</em></div>"
            + "<div><span>s2</span><p>p2</p><em>e2</em></div>"
            + "<ul><li>一</li><li>二</li><li>三</li></ul>"
            + "<a href='/book/1' title='甲'>x</a><a href='/other' title='乙'>y</a>"
            + "<h1>标题</h1><h2>副题</h2>";
        assertEquals("p1\np2", joined(html, "//div/*[2]"));
        assertEquals("p1\np2", joined(html, "//div/p[1]"));
        assertEquals("三", rules.string(html, "//ul/li[last()]"));
        assertEquals("/book/1", rules.string(html, "//a[contains(@href,'/book/')]/@href"));
        assertEquals("甲", rules.string(html, "//a[@href='/book/1']/@title"));
        assertEquals("标题\n副题", joined(html, "//h1|//h2"));
        assertEquals("/book/1", rules.string(html, "//a[starts-with(@href,'/book')]/@href"));
        assertTrue(rules.values(html, "//a[following-sibling::a]", false).isEmpty());
        assertFalse(rules.diagnostics().isEmpty());
    }

    // 7. {{}} inner braces do not truncate; {{//xpath}} is a rule, not JS.
    @Test public void templateBracesAndXpathTemplate() {
        RuleEvaluator js = new RuleEvaluator((code, input) -> {
            if (code.contains("{a:1}")) return "对象";
            if (code.contains("\\d{2}")) return "正则";
            throw new AssertionError("Unexpected JS: " + code);
        });
        assertEquals("对象", js.string("{}", "{{ ({a:1}).a }}"));
        assertEquals("正则", js.string("{}", "{{ 'x12'.match(/\\d{2}/)[0] }}"));
        String html = "<a href='/book/9'>书</a>";
        assertEquals("/book/9", rules.string(html, "{{//a/@href}}"));
        assertEquals("https://example.com/book/9",
            rules.string(html, "https://example.com{{//a/@href}}"));
        assertEquals("甲", new RuleEvaluator((code, input) -> "甲").string("{}", "{{result}}"));
    }
}
