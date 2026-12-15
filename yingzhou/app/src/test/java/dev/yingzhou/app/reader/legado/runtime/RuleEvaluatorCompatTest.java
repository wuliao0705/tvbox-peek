package dev.yingzhou.app.reader.legado.runtime;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.List;

public class RuleEvaluatorCompatTest {
    private final RuleEvaluator rules = new RuleEvaluator((code, input) -> "[]");

    @Test public void cssRuleMeetingJsonBodyYieldsEmptyNotError() {
        List<Object> out = rules.values("{\"code\":403,\"msg\":\"waf\"}", ".gengxin li", true);
        assertTrue(out.isEmpty());
    }
    @Test public void cssRuleStillParsesHtml() {
        List<Object> out = rules.values("<ul class='gengxin'><li><span class='name'><a href='/b/1'>书名</a></span></li></ul>", ".gengxin li", true);
        assertEquals(1, out.size());
        assertEquals("书名", rules.string(out.get(0), ".name a@text"));
    }
    @Test public void jsonPathRecursiveDescent() {
        List<Object> out = rules.values("{\"data\":{\"list\":[{\"name\":\"甲\"},{\"name\":\"乙\"}]}}", "$..list[*]", true);
        assertEquals(2, out.size());
    }
    @Test public void xpathSubset() {
        List<Object> out = rules.values("<div class='list'><a href='/x'>甲</a><a href='/y'>乙</a></div>", "//div[@class='list']/a", true);
        assertEquals(2, out.size());
        assertEquals("/x", rules.string(out.get(0), "//a/@href"));
    }
    @Test public void stringReturnsFirstMatchOnly() {
        // A discovery row with several anchors: joining every href with newlines
        // made bookUrl invalid and emptied the whole list (鸟鸟韩漫 regression).
        List<Object> rows = rules.values(
            "<div class='itemBox'><a href='/comic/1.html' title='甲'>甲</a>" +
            "<a href='/comic/1/chapter-1.html'>第1话</a></div>", ".itemBox", true);
        assertEquals(1, rows.size());
        assertEquals("/comic/1.html", rules.string(rows.get(0), "a@href"));
        assertEquals("甲", rules.string(rows.get(0), "a@title"));
    }
    @Test public void templateRuleExpandsToLiteral() {
        RuleEvaluator templating = new RuleEvaluator((code, input) ->
            code.startsWith("@@") ? rules.string(input, code) : "");
        List<Object> rows = rules.values(
            "<li><a href='/comic/1/chapter-1.html'>第1话</a></li>", "li", true);
        assertEquals("https://example.com/comic/1/chapter-1.html",
            templating.string(rows.get(0), "https://example.com{{@@a@href}}"));
    }
    @Test public void bareJsonPathOnJsonBody() {
        // elements=true flattens a matched JSON array into its elements (Archive
        // getElements semantics; bookList rules like "$.data" rely on this), so the
        // bare path "data" over [1,2] yields both elements, not the array itself.
        List<Object> out = rules.values("{\"data\":[1,2]}", "data", true);
        assertEquals(2, out.size());
        assertEquals("[1, 2]", out.toString());
    }
}
