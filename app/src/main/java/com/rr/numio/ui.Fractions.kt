package com.rr.numio.ui

import java.math.BigDecimal
import java.math.BigInteger

/**
 * Stacked fractions (issue #8).
 *
 * In the expression text a fraction is kept as ⟨top⁄bottom⟩, for example ⟨3⁄4⟩, so the
 * expression and history stay plain text. The display draws it stacked; the maths reads it
 * as (top÷bottom). Each part holds digits only, and may be empty while it's being typed.
 */
const val FRACTION_KEY = "a/b"

internal const val FRAC_OPEN = '⟨'
internal const val FRAC_BAR = '⁄'
internal const val FRAC_CLOSE = '⟩'

/** One fraction in the text: the indexes of its ⟨, ⁄ and ⟩. */
internal data class FractionSpan(val open: Int, val bar: Int, val close: Int) {
    fun top(text: String) = text.substring(open + 1, bar)
    fun bottom(text: String) = text.substring(bar + 1, close)

    /** True when the cursor is inside: in the top part (open+1..bar) or the bottom part (bar+1..close). */
    fun holds(cursor: Int) = cursor in (open + 1)..close
    fun inTop(cursor: Int) = cursor in (open + 1)..bar
}

internal object Fractions {
    /** Most digits in one part, so the display never gets an absurdly wide fraction. */
    const val MAX_PART_DIGITS = 9

    /** Biggest top or bottom shown in an answer; past this the answer stays a decimal. */
    private const val MAX_ANSWER_DIGITS = 12

    fun spans(text: String): List<FractionSpan> {
        val found = mutableListOf<FractionSpan>()
        var i = 0
        while (i < text.length) {
            if (text[i] == FRAC_OPEN) {
                val bar = text.indexOf(FRAC_BAR, i + 1)
                val close = if (bar >= 0) text.indexOf(FRAC_CLOSE, bar + 1) else -1
                if (bar < 0 || close < 0) break
                found += FractionSpan(i, bar, close)
                i = close + 1
            } else {
                i++
            }
        }
        return found
    }

    fun spanAt(text: String, cursor: Int): FractionSpan? = spans(text).firstOrNull { it.holds(cursor) }

    /** The fraction that ends right before the cursor, like ⟨1⁄2⟩| */
    fun spanEndingAt(text: String, cursor: Int): FractionSpan? =
        spans(text).firstOrNull { it.close + 1 == cursor }

    fun hasFraction(text: String) = FRAC_OPEN in text

    /** A part still empty, like ⟨3⁄⟩: no answer until it's filled in. */
    fun hasEmptyPart(text: String) = "$FRAC_OPEN$FRAC_BAR" in text || "$FRAC_BAR$FRAC_CLOSE" in text

    /** A cursor inside a fraction always sits at the end of its part. */
    fun snap(text: String, cursor: Int): Int {
        val span = spanAt(text, cursor) ?: return cursor
        return if (span.inTop(cursor)) span.bar else span.close
    }

    /** ⟨3⁄4⟩ becomes (3÷4), the form the maths understands. */
    fun toPlain(text: String): String {
        if (!hasFraction(text)) return text
        val sb = StringBuilder()
        var last = 0
        for (span in spans(text)) {
            sb.append(text, last, span.open)
            sb.append('(').append(span.top(text)).append('÷').append(span.bottom(text)).append(')')
            last = span.close + 1
        }
        sb.append(text, last, text.length)
        return sb.toString()
    }

    /** Builds the text for an answer like -5/6: "-⟨5⁄6⟩". */
    fun format(numerator: BigInteger, denominator: BigInteger): String {
        val sign = if (numerator.signum() < 0) "-" else ""
        return "$sign$FRAC_OPEN${numerator.abs()}$FRAC_BAR$denominator$FRAC_CLOSE"
    }

    private val ANSWER = Regex("^(-?)$FRAC_OPEN(\\d+)$FRAC_BAR(\\d+)$FRAC_CLOSE$")

    /**
     * How an answer is shown: bigger than 1 becomes a mixed number, so 44304⁄5 reads as
     * 8860 4⁄5. Only for showing; the answer itself stays 44304⁄5, so reusing it is exact.
     * Anything that isn't a lone fraction answer comes back unchanged.
     */
    fun mixed(answer: String): String {
        val match = ANSWER.matchEntire(answer) ?: return answer
        val (sign, top, bottom) = match.destructured
        val n = top.toBigInteger()
        val d = bottom.toBigInteger()
        if (d.signum() == 0 || n < d) return answer
        val (whole, rest) = n.divideAndRemainder(d)
        if (rest.signum() == 0) return answer
        return "$sign$whole$FRAC_OPEN$rest$FRAC_BAR$d$FRAC_CLOSE"
    }

    /**
     * The exact answer as a fraction, when the expression has a fraction in it and only uses
     * + − × ÷ ^ ² % and brackets. Null when the answer is a whole number, when something like
     * sin or √ is used (no exact fraction), or when the fraction would be too long to show.
     */
    fun answer(expression: String): String? {
        if (!hasFraction(expression)) return null
        val value = Rational.evaluate(toPlain(expression)) ?: return null
        if (value.den == BigInteger.ONE) return null
        if (value.num.abs().toString().length > MAX_ANSWER_DIGITS) return null
        if (value.den.toString().length > MAX_ANSWER_DIGITS) return null
        return format(value.num, value.den)
    }
}

/** An exact fraction num/den, always in lowest terms with den > 0. */
internal class Rational private constructor(val num: BigInteger, val den: BigInteger) {

    operator fun plus(o: Rational) = of(num * o.den + o.num * den, den * o.den)
    operator fun minus(o: Rational) = of(num * o.den - o.num * den, den * o.den)
    operator fun times(o: Rational) = of(num * o.num, den * o.den)
    operator fun div(o: Rational): Rational {
        if (o.num.signum() == 0) throw ArithmeticException("÷ 0")
        return of(num * o.den, den * o.num)
    }
    operator fun unaryMinus() = of(num.negate(), den)

    fun pow(exponent: Int): Rational {
        if (exponent >= 0) return of(num.pow(exponent), den.pow(exponent))
        if (num.signum() == 0) throw ArithmeticException("0 to a negative power")
        return of(den.pow(-exponent), num.pow(-exponent))
    }

    companion object {
        private val ONE_HUNDRED = BigInteger.valueOf(100)
        private const val MAX_BITS = 4000
        private const val MAX_POWER = 64

        fun of(num: BigInteger, den: BigInteger): Rational {
            if (den.signum() == 0) throw ArithmeticException("÷ 0")
            if (num.bitLength() > MAX_BITS || den.bitLength() > MAX_BITS) throw ArithmeticException("Too big")
            val g = num.gcd(den).let { if (it.signum() == 0) BigInteger.ONE else it }
            var n = num / g
            var d = den / g
            if (d.signum() < 0) {
                n = n.negate()
                d = d.negate()
            }
            return Rational(n, d)
        }

        /** Exact value of a plain expression, or null when it can't be done exactly. */
        fun evaluate(expression: String): Rational? {
            if (expression.isEmpty() || !expression.all { it in "0123456789.+-×÷%()^²" }) return null
            return try {
                Parser(expression).parse()
            } catch (e: NumberFormatException) {
                null
            } catch (e: ArithmeticException) {
                null
            }
        }

        /** Same grammar as ExactMath, minus the functions and constants. */
        private class Parser(private val s: String) {
            private var pos = 0

            fun parse(): Rational {
                val value = expression()
                if (pos != s.length) throw NumberFormatException("Unexpected '${s[pos]}'")
                return value
            }

            private fun peek(): Char? = if (pos < s.length) s[pos] else null

            private fun expression(): Rational {
                var value = term()
                while (peek() == '+' || peek() == '-') {
                    val op = s[pos++]
                    val right = term()
                    value = if (op == '+') value + right else value - right
                }
                return value
            }

            private fun term(): Rational {
                var value = unary()
                while (peek() == '×' || peek() == '÷') {
                    val op = s[pos++]
                    val right = unary()
                    value = if (op == '×') value * right else value / right
                }
                return value
            }

            private fun unary(): Rational {
                if (peek() == '-') {
                    pos++
                    return -unary()
                }
                return power()
            }

            private fun power(): Rational {
                val base = postfix()
                if (peek() == '^') {
                    pos++
                    val exponent = unary()
                    if (exponent.den != BigInteger.ONE || exponent.num.abs() > BigInteger.valueOf(MAX_POWER.toLong())) {
                        throw ArithmeticException("Not a small whole power")
                    }
                    return base.pow(exponent.num.toInt())
                }
                return base
            }

            private fun postfix(): Rational {
                var value = atom()
                while (true) {
                    value = when (peek()) {
                        '%' -> value / of(ONE_HUNDRED, BigInteger.ONE)
                        '²' -> value * value
                        else -> return value
                    }
                    pos++
                }
            }

            private fun atom(): Rational {
                val c = peek() ?: throw NumberFormatException("Unexpected end")
                return when {
                    c == '(' -> {
                        pos++
                        val value = expression()
                        if (peek() != ')') throw NumberFormatException("Missing )")
                        pos++
                        value
                    }
                    c in '0'..'9' || c == '.' -> number()
                    else -> throw NumberFormatException("Unexpected '$c'")
                }
            }

            private fun number(): Rational {
                val start = pos
                while (pos < s.length && (s[pos] in '0'..'9' || s[pos] == '.')) pos++
                val d = BigDecimal(s.substring(start, pos))
                return if (d.scale() > 0) {
                    of(d.unscaledValue(), BigInteger.TEN.pow(d.scale()))
                } else {
                    of(d.toBigIntegerExact(), BigInteger.ONE)
                }
            }
        }
    }
}
