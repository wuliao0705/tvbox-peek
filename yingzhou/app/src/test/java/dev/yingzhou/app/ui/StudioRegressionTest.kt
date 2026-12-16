package dev.yingzhou.app.ui

import dev.yingzhou.app.ui.drama.DramaResume
import dev.yingzhou.app.ui.home.*
import org.junit.Assert.*
import org.junit.Test

class StudioRegressionTest {
    @Test fun ordinaryReturnIsOneShot() {
        val host = Any(); val item = Any(); val resume = DramaResume()
        resume.record(host, item, true, 5)
        assertTrue(resume.consume(host, item, 5, true))
        assertFalse(resume.consume(host, item, 5, true))
    }
    @Test fun externalCommandOrSleepCancelsReturn() {
        val host = Any(); val item = Any(); val resume = DramaResume()
        for (delta in 1L..3L) {
            resume.record(host, item, true, 5)
            assertFalse(resume.consume(host, item, 5+delta, true))
        }
        resume.record(host, item, true, 5)
        assertFalse(resume.consume(host, item, 5, false))
        assertFalse(resume.consume(host, item, 5, true))
        resume.record(host, item, false, 5)
        assertFalse(resume.consume(host, item, 5, true))
    }
    @Test fun replacementAndMissingItemsNeverResume() {
        val host = Any(); val item = listOf(123); val resume = DramaResume()
        resume.record(host, item, true, 1)
        assertFalse(resume.consume(Any(), item, 1, true))
        resume.record(host, item, true, 1)
        assertFalse(resume.consume(host, listOf(123), 1, true))
        resume.record(host, null, true, 1)
        assertFalse(resume.consume(host, null, 1, true))
        resume.record(null, item, true, 1)
        assertFalse(resume.consume(null, item, 1, true))
    }
    @Test fun allDetailFieldsAcceptOnlyTheirDeclaredValues() {
        assertEquals(54, detailFields.size)
        val base = HomeDetail()
        fun invalid(name: String, v: Any) { assertTrue("$name $v", runCatching { base.edit(name,v) }.isFailure) }
        for ((name, f) in detailFields) {
            assertFalse(base.has(name))
            invalid(name, true)
            when {
                f.color -> {
                    for (color in listOf("auto", "#fFdD90", "#000000")) assertEquals(color, base.edit(name,color).s(name))
                    invalid(name,"#112233AA"); invalid(name,"fff"); invalid(name,0)
                }
                f.choices.isNotEmpty() -> {
                    for (v in f.choices) assertEquals(v, base.edit(name,v).s(name))
                    invalid(name,"bad"); invalid(name,1)
                }
                else -> {
                    for (v in listOf(f.low, f.high, f.default, (f.low+f.high)/2)) {
                        val edited = base.edit(name,v)
                        assertEquals(v.toFloat(), edited.n(name), .00001f)
                        assertEquals(base,edited.edit(name,null))
                    }
                    invalid(name, f.low-.001); invalid(name, f.high+.001)
                    invalid(name,Double.NaN); invalid(name,Double.POSITIVE_INFINITY); invalid(name,"1")
                }
            }
        }
        invalid("unknownColor", "#000000")
        assertFalse(base.active)
    }
    @Test fun layoutCombinationsSurviveNormalization() {
        assertEquals(9,HomeThemeOptions.heroes.size)
        assertEquals(6,HomeThemeOptions.cards.size)
        for (hero in HomeThemeOptions.heroes) for (card in HomeThemeOptions.cards) {
            for (height in listOf(140, 224, 360)) {
                val s = HomeLayoutSpec(heroStyle=hero.value,heroHeightDp=height, cardStyle=card.value,gridColumns=4).normalized()
                assertEquals(hero.value,s.heroStyle); assertEquals(card.value,s.cardStyle)
                assertEquals(height,s.heroHeightDp)
                assertEquals(when(card.value){"list"->1; "landscape"->2;else->4},s.effectiveColumns)
            }
        }
    }
}
