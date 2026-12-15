package dev.yingzhou.app.reader.legado.runtime;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

/** Production rule evaluator, with JS unused: default positional syntax must not become CSS errors. */
public class LegadoSelectorPositionTest {
    private final RuleEvaluator rules = new RuleEvaluator((code, input) -> { throw new AssertionError("Unexpected JS"); });
    private final String html = "<main><p>A</p><p>B</p><p>C</p><p>D</p></main>";
    // This line's string() returns the first match only (multi-anchor rows);
    // multi-position results are asserted through values() joined here.
    private String joined(String rule) {
        List<String> out=new ArrayList<>();
        for(Object v:rules.values(html,rule,false))out.add(String.valueOf(v));
        return String.join("\n",out);
    }
    @Test public void bracketSingleIndex() { assertEquals("B", rules.string(html,"p[1]@text")); }
    @Test public void bracketNegativeIndex() { assertEquals("D", rules.string(html,"p[-1]@text")); }
    @Test public void dottedBracketSingleIndex() { assertEquals("B", rules.string(html,"p.[1]@text")); }
    @Test public void bracketIndexList() { assertEquals("A\nC", joined("p[0,2]@text")); }
    @Test public void bracketExcludedIndexList() { assertEquals("B\nD", joined("p[!0,2]@text")); }
    @Test public void bracketSliceRetainsExclusiveEnd() { assertEquals("B\nC", joined("p[1:3]@text")); }
    @Test public void dottedRangeRetainsPriorMeaning() { assertEquals("B\nD", joined("p.1:3@text")); }
    @Test public void dottedExplicitNumberRangeRetainsPriorMeaning() { assertEquals("A\nC", joined("p.0:2@text")); }
    @Test public void dottedMultiplePositionsRetainPriorMeaning() { assertEquals("A\nB\nC\nD", joined("p.0:1:2:3@text")); }
    @Test public void dottedExclusionRetainsPriorMeaning() { assertEquals("B\nD", joined("p!0:2@text")); }
    @Test public void reverseSliceRetainsExclusiveEnd() { assertEquals("D\nC\nB\nA", joined("p[::-1]@text")); }
    @Test public void prefixedBracketExclusionForms() {
        assertEquals("B\nD", joined("p![0,2]@text"));
        assertEquals("B\nD", joined("p.[!0,2]@text"));
        assertEquals("A\nD", joined("p![1:3]@text"));
        assertEquals("B", rules.string(html,"p[1]@text"));
    }
    @Test public void attributesRemainCss() { assertEquals("yes",rules.string("<p data-n='1'>yes</p><p>no</p>","p[data-n=1]@text")); }
    @Test public void slicesRejectZeroStep() {
        try { rules.string(html,"p[0:3:0]@text"); fail("Expected invalid zero step"); }
        catch (IllegalArgumentException expected) { assertTrue(expected.getMessage().contains("步长")); }
    }
}
