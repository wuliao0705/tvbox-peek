package dev.yingzhou.app.reader.legado.runtime;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.HashMap;
import java.util.Map;

/** 288-source matrix gaps: @put/@get variables (20 corpus sources). */
public class SourceMatrixCompatTest {
    private final RuleEvaluator rules = new RuleEvaluator((code, input) -> "");

    @Test public void putThenGetAcrossStages() {
        // 木里书屋 shape: search name stores book_id, toc chapterUrl reads it.
        String name = rules.string("{\"book_name\":\"甲\",\"book_id\":42}",
            "book_name@put:{book_id: book_id}");
        assertEquals("甲", name);
        assertEquals("42", rules.variable("book_id"));
        assertEquals("https://example.com/api/book/42/chapter/7",
            rules.string("{}", "https://example.com/api/book/@get:{book_id}/chapter/7"));
    }

    @Test public void putWithFallbackAndReplace() {
        // book_name||title@put:{...}##<em>|</em> : put segment must not reach CSS.
        String name = rules.string("{\"title\":\"<em>乙</em>\",\"book_id\":9}",
            "book_name||title@put:{book_id: book_id}##<em>|</em>");
        assertEquals("乙", name);
        assertEquals("9", rules.variable("book_id"));
    }

    @Test public void wholeRuleGetReturnsLiteral() {
        rules.string("{\"a\":\"张三\"}", "a@put:{author: a}");
        assertEquals("张三", rules.string("{}", "@get:{author}"));
        assertEquals("", rules.string("{}", "@get:{missing}"));
    }

    @Test public void variableStoreIsSharedAndPersistent() {
        Map<String, String> backing = new HashMap<>();
        RuleEvaluator first = new RuleEvaluator((code, input) -> "");
        first.setVariableStore(backing);
        first.string("{\"id\":123}", "id@put:{bid: id}");
        RuleEvaluator second = new RuleEvaluator((code, input) -> "");
        second.setVariableStore(backing);
        assertEquals("123", second.string("{}", "@get:{bid}"));
    }

    @Test public void badPutSubRuleDoesNotKillField() {
        String name = rules.string("<h1>丙</h1>", "h1@text@put:{x: @@[}");
        assertEquals("丙", name);
    }
}
