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
    @Test public void bareJsonPathOnJsonBody() {
        List<Object> out = rules.values("{\"data\":[1,2]}", "data", true);
        assertEquals(1, out.size());
    }
}
