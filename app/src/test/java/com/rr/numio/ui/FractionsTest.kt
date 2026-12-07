package com.rr.numio.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FractionsTest {

    private fun f(top: String, bottom: String) = "⟨$top⁄$bottom⟩"

    private fun decimal(expression: String): String? =
        ExactMath.evaluate(Fractions.toPlain(expression))?.let { formatExact(it) }

    @Test
    fun fractionsBecomeDivisionForTheMaths() {
        assertEquals("(3÷4)", Fractions.toPlain(f("3", "4")))
        assertEquals("2+(1÷2)×(1÷3)", Fractions.toPlain("2+" + f("1", "2") + "×" + f("1", "3")))
        assertEquals("2+3", Fractions.toPlain("2+3"))
    }

    @Test
    fun decimalAnswers() {
        assertEquals("0.75", decimal(f("3", "4")))
        assertEquals("0.833333333333333", decimal(f("1", "2") + "+" + f("1", "3")))
        assertEquals("1", decimal(f("1", "2") + "+" + f("1", "2")))
    }

    @Test
    fun fractionAnswers() {
        assertEquals(f("5", "6"), Fractions.answer(f("1", "2") + "+" + f("1", "3")))
        assertEquals("-" + f("1", "6"), Fractions.answer(f("1", "3") + "-" + f("1", "2")))
        assertEquals(f("7", "4"), Fractions.answer("1+" + f("3", "4")))
        assertEquals(f("1", "4"), Fractions.answer(f("1", "2") + "²"))
        assertEquals(f("1", "8"), Fractions.answer(f("1", "2") + "^3"))
        assertEquals(f("3", "8"), Fractions.answer(f("3", "4") + "×0.5"))
        assertEquals(f("3", "400"), Fractions.answer(f("3", "4") + "%"))
        assertEquals(f("2", "3"), Fractions.answer(f("4", "6")))
    }

    @Test
    fun noFractionAnswerWhenItIsNotExact() {
        // A whole number stays a whole number
        assertNull(Fractions.answer(f("1", "2") + "+" + f("1", "2")))
        // No fraction typed: answers look like they always did
        assertNull(Fractions.answer("1÷3"))
        // sin, √ and friends have no exact fraction
        assertNull(Fractions.answer(f("1", "2") + "+sin(30)"))
        assertNull(Fractions.answer(f("1", "2") + "×π"))
        // ÷ 0 is an error, not a fraction
        assertNull(Fractions.answer(f("1", "0")))
        // Far too long to show stacked
        assertNull(Fractions.answer(f("1", "999999999") + "×" + f("1", "999999998")))
    }

    @Test
    fun bigAnswersShowAsMixedNumbers() {
        assertEquals("8860" + f("4", "5"), Fractions.mixed(f("44304", "5")))
        assertEquals("1" + f("6", "11"), Fractions.mixed(f("17", "11")))
        assertEquals("-1" + f("1", "2"), Fractions.mixed("-" + f("3", "2")))
        // Smaller than 1, plain numbers and sums stay as they are
        assertEquals(f("5", "6"), Fractions.mixed(f("5", "6")))
        assertEquals("81", Fractions.mixed("81"))
        assertEquals("2+" + f("3", "2"), Fractions.mixed("2+" + f("3", "2")))
    }

    @Test
    fun emptyPartsMeanNotFinished() {
        assertTrue(Fractions.hasEmptyPart(f("3", "")))
        assertTrue(Fractions.hasEmptyPart(f("", "4")))
        assertFalse(Fractions.hasEmptyPart(f("3", "4")))
    }

    @Test
    fun spansAndCursor() {
        val text = "2+" + f("13", "4") // 2+⟨13⁄4⟩
        val span = Fractions.spans(text).single()
        assertEquals(FractionSpan(2, 5, 7), span)
        assertEquals("13", span.top(text))
        assertEquals("4", span.bottom(text))
        assertTrue(span.inTop(4))
        assertFalse(span.inTop(6))
        assertNull(Fractions.spanAt(text, 2)) // before ⟨
        assertNull(Fractions.spanAt(text, 8)) // after ⟩
        assertEquals(span, Fractions.spanEndingAt(text, 8))
        // A cursor inside a part goes to the end of that part
        assertEquals(5, Fractions.snap(text, 3))
        assertEquals(7, Fractions.snap(text, 6))
        assertEquals(1, Fractions.snap(text, 1))
    }

    @Test
    fun brokenMarkersAreLeftAlone() {
        assertEquals(emptyList<FractionSpan>(), Fractions.spans("⟨3⁄4"))
        assertNull(ExactMath.evaluate(Fractions.toPlain("⟨3⁄4")))
    }
}
