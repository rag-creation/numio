package com.rr.numio.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.rr.numio.data.AppDatabase
import com.rr.numio.data.HistoryEntity
import com.rr.numio.data.HistoryRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import net.objecthunter.exp4j.ExpressionBuilder

/** What each scientific key types. A function key types its name and an opening bracket. */
private val FUNCTION_KEYS = mapOf(
    "sin" to "sin(", "cos" to "cos(", "tan" to "tan(",
    "sin⁻¹" to "sin⁻¹(", "cos⁻¹" to "cos⁻¹(", "tan⁻¹" to "tan⁻¹(",
    "ln" to "ln(", "log" to "log(", "√" to "√(", "|x|" to "abs(",
    "eˣ" to "e^(", "10ˣ" to "10^(", "1/x" to "1÷("
)

/** Function names the cursor treats as one piece: ⌫ deletes all of "sin(", taps can't land inside it. */
private val FUNCTION_NAMES = listOf("sin⁻¹(", "cos⁻¹(", "tan⁻¹(", "sin(", "cos(", "tan(", "ln(", "log(", "abs(", "√(")

/** Characters that mean the old exp4j fallback can't be trusted (it would work in radians). */
private fun hasScientificSymbols(expression: String) =
    expression.any { it in 'a'..'z' || it == 'π' || it == '√' || it == '²' || it == '!' }

data class CalculatorUiState(
    val expression: String = "",
    val result: String = "",
    /** The answer as an exact fraction like "⟨5⁄6⟩", when it has one (see [Fractions.answer]). */
    val fraction: String? = null,
    /** True after tapping a fraction answer: show the decimal instead. */
    val showDecimal: Boolean = false,
    /** Where the next key goes. Tap the expression to move it; normally it's at the end. */
    val cursor: Int = 0,
    /** True after tapping the expression: the cursor stays visible (even at the end) until = or AC. */
    val showCursor: Boolean = false,
    /** True: sin, cos and tan work in degrees; false: in radians. */
    val degrees: Boolean = true,
    val isHistoryVisible: Boolean = false,
    val isEasterEggVisible: Boolean = false
)

class CalculatorViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = HistoryRepository(
        AppDatabase.getInstance(application).historyDao()
    )

    private val _uiState = MutableStateFlow(CalculatorUiState())
    val uiState: StateFlow<CalculatorUiState> = _uiState

    private var justEvaluated = false
    private var lastEvaluatedDegrees: Boolean? = null

    val history: StateFlow<List<HistoryEntity>> = repository.history.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    private val operators = setOf("+", "-", "×", "÷", "^", "%")

    fun onKeyPress(key: String) {
        val label = if (key == "xʸ") "^" else key
        if (label == FRACTION_KEY) {
            onFractionKey()
            return
        }
        var current = _uiState.value
        var cursor = current.cursor.coerceIn(0, current.expression.length)
        val inFraction = Fractions.spanAt(current.expression, cursor)
        if (inFraction != null && label != "C" && label != "AC" && label != "=" && !justEvaluated) {
            val isDigit = label.length == 1 && label[0].isDigit()
            if (isDigit) {
                val part = if (inFraction.inTop(cursor)) inFraction.top(current.expression)
                else inFraction.bottom(current.expression)
                if (part.length >= Fractions.MAX_PART_DIGITS) return
            } else if (label == ".") {
                return // a fraction holds whole numbers only
            } else {
                // Anything else finishes the fraction and goes after it
                cursor = inFraction.close + 1
                current = current.copy(cursor = cursor)
            }
        }
        // Keys work on the text left of the cursor; the text right of it stays as it is.
        val before = current.expression.substring(0, cursor)
        val after = current.expression.substring(cursor)
        when (label) {
            "AC" -> {
                justEvaluated = false
                _uiState.value = current.copy(
                    expression = "", result = "", fraction = null, showDecimal = false,
                    cursor = 0, showCursor = false
                )
            }
            "C" -> {
                justEvaluated = false
                fractionBackspace(current, cursor)?.let {
                    _uiState.value = it
                    return
                }
                // A function like "sin(" goes in one tap
                val cut = FUNCTION_NAMES.firstOrNull { before.endsWith(it) }?.length ?: 1
                val newBefore = before.dropLast(cut)
                val newExpr = newBefore + after
                _uiState.value = withPreview(current, newExpr, newBefore.length)
            }
            "=" -> evaluate()
            else -> {
                // x² and ! carry on from the last answer, like an operator
                val isOperator = label in operators || label == "x²" || label == "!"
                val (base, rest) = when {
                    justEvaluated && isOperator ->
                        (if (current.result.isNotEmpty() && current.result != "Error") current.fraction ?: current.result
                        else current.expression) to ""
                    justEvaluated -> "" to ""
                    else -> before to after
                }
                justEvaluated = false
                var newBefore = appendInput(base, label)
                var newAfter = rest
                if (label == "()" && newBefore == "$base)" && rest.startsWith(")")) {
                    // A ")" is already right after the cursor: step over it, don't add another.
                    newBefore = base + ")"
                    newAfter = rest.drop(1)
                } else if (label in binaryOps && newBefore != base &&
                    rest.firstOrNull()?.toString() in binaryOps
                ) {
                    // Cursor before an operator (11|+12) and a new operator typed: replace it.
                    newAfter = rest.drop(1)
                }
                val newExpression = newBefore + newAfter
                _uiState.value = withPreview(current, newExpression, newBefore.length)
            }
        }
    }

    /** Tapping the expression puts the cursor there, to fix or add a number in the middle. */
    fun moveCursor(position: Int) {
        val current = _uiState.value
        val newCursor = Fractions.snap(
            current.expression,
            snapOutOfFunction(current.expression, position.coerceIn(0, current.expression.length))
        )
        if (newCursor == current.cursor && current.showCursor && !justEvaluated) return
        justEvaluated = false
        _uiState.value = withPreview(current, current.expression, newCursor).copy(showCursor = true)
    }

    /** Tapping the top or bottom of a stacked fraction puts the cursor at the end of that part. */
    fun moveCursorIntoFraction(index: Int, bottom: Boolean) {
        val current = _uiState.value
        val span = Fractions.spans(current.expression).getOrNull(index) ?: return
        justEvaluated = false
        val newCursor = if (bottom) span.close else span.bar
        _uiState.value = withPreview(current, current.expression, newCursor).copy(showCursor = true)
    }

    /** Tapping a fraction answer switches between 5⁄6 and 0.833333333. */
    fun toggleAnswerForm() {
        val current = _uiState.value
        if (current.fraction == null) return
        _uiState.value = current.copy(showDecimal = !current.showDecimal)
    }

    /**
     * The fraction key. Outside a fraction it starts one: a number typed just before becomes
     * the top (3 → 3 over an empty bottom), otherwise both parts start empty.
     * In the top part it moves down to the bottom; in the bottom part it steps out.
     */
    private fun onFractionKey() {
        var current = _uiState.value
        if (justEvaluated) {
            justEvaluated = false
            current = current.copy(expression = "", cursor = 0)
        }
        val expr = current.expression
        val cursor = current.cursor.coerceIn(0, expr.length)
        val span = Fractions.spanAt(expr, cursor)
        if (span != null) {
            if (span.inTop(cursor)) {
                if (span.top(expr).isEmpty()) return // type the top number first
                _uiState.value = current.copy(cursor = span.close)
            } else {
                _uiState.value = current.copy(cursor = span.close + 1)
            }
            return
        }
        val before = expr.substring(0, cursor)
        val after = expr.substring(cursor)
        val digits = before.takeLastWhile { it.isDigit() }
        val charBeforeDigits = before.getOrNull(before.length - digits.length - 1)
        val newBefore: String
        val newAfter: String
        if (digits.isNotEmpty() && charBeforeDigits != '.' && digits.length <= Fractions.MAX_PART_DIGITS) {
            newBefore = before.dropLast(digits.length) + FRAC_OPEN + digits + FRAC_BAR
            newAfter = "$FRAC_CLOSE$after"
        } else {
            val t = before.trimEnd('.')
            val afterValue = t.lastOrNull()?.let { it.isDigit() || it in ")%πe²!$FRAC_CLOSE" } == true
            newBefore = (if (afterValue) "$t×" else before) + FRAC_OPEN
            newAfter = "$FRAC_BAR$FRAC_CLOSE$after"
        }
        _uiState.value = withPreview(current, newBefore + newAfter, newBefore.length)
    }

    /**
     * ⌫ in and around a fraction. Right after one it steps into the bottom part; at the start of
     * an empty bottom it turns 3⁄_ back into 3; an empty fraction goes away. Returns null when the
     * cursor isn't at one of those spots, so ⌫ works as usual (deleting a digit inside a part too).
     */
    private fun fractionBackspace(current: CalculatorUiState, cursor: Int): CalculatorUiState? {
        val expr = current.expression
        Fractions.spanEndingAt(expr, cursor)?.let { span ->
            return current.copy(cursor = span.close, showCursor = true)
        }
        val span = Fractions.spanAt(expr, cursor) ?: return null
        val top = span.top(expr)
        val bottom = span.bottom(expr)
        val outside = expr.substring(0, span.open) to expr.substring(span.close + 1)
        return when (cursor) {
            span.bar + 1 -> when {
                bottom.isNotEmpty() -> current.copy(cursor = span.bar)
                else -> withPreview(current, outside.first + top + outside.second, span.open + top.length)
            }
            span.open + 1 -> when {
                bottom.isNotEmpty() || top.isNotEmpty() -> current.copy(cursor = span.open)
                else -> withPreview(current, outside.first + outside.second, span.open)
            }
            else -> null
        }
    }

    /**
     * The state with a new expression and cursor, and its live answer. When the answer would
     * only repeat what's typed (just 30961⁄25, nothing to work out), no answer is shown, so the
     * same fraction isn't drawn twice. 85⁄55 still shows 17⁄11, and 7⁄2 still shows 3 1⁄2,
     * since that's new information.
     */
    private fun withPreview(current: CalculatorUiState, expression: String, cursor: Int): CalculatorUiState {
        val fraction = previewFraction(expression)
        val result = evaluatePreview(expression)
        val repeatsTyped = if (fraction != null) Fractions.mixed(fraction) == expression else result == expression
        return current.copy(
            expression = expression,
            cursor = cursor,
            result = if (repeatsTyped) "" else result,
            fraction = if (repeatsTyped) null else fraction,
            showDecimal = false
        )
    }

    /** A tap in the middle of "sin(" moves to the nearer side of it, so a function is never split. */
    private fun snapOutOfFunction(expression: String, position: Int): Int {
        var i = 0
        while (i < expression.length) {
            val name = FUNCTION_NAMES.firstOrNull { expression.startsWith(it, i) }
            if (name == null) {
                i++
                continue
            }
            val end = i + name.length
            if (position > i && position < end) return if (position - i < end - position) i else end
            i = end
        }
        return position
    }

    fun toggleAngleMode() {
        val current = _uiState.value
        val switched = current.copy(degrees = !current.degrees)
        // sin and friends never give a fraction answer, so only the decimal can change
        _uiState.value = switched.copy(result = evaluatePreview(current.expression, switched.degrees))
    }

    private val binaryOps = setOf("+", "-", "×", "÷", "^")

    private fun appendInput(expr: String, label: String): String {
        val last = expr.lastOrNull()?.toString()
        // After % or ) a new number means multiply: 5%2 → 5%×2, (2+3)4 → (2+3)×4
        // The same after π, e, ² and !
        val afterClosed = last == "%" || last == ")" || last == "π" || last == "e" || last == "²" || last == "!" ||
            last == FRAC_CLOSE.toString()
        return when {
            label in FUNCTION_KEYS || label == "π" || label == "e" -> {
                // Right after a value, a function or constant multiplies: 2π → 2×π, 3sin( → 3×sin(
                val text = FUNCTION_KEYS[label] ?: label
                val t = expr.trimEnd('.')
                val afterValue = t.lastOrNull()?.let { it.isDigit() || it in ")%πe²!$FRAC_CLOSE" } == true
                if (afterValue) "$t×$text" else expr + text
            }
            label == "x²" || label == "!" -> {
                val t = expr.trimEnd('.')
                val afterValue = t.lastOrNull()?.let { it.isDigit() || it in ")%πe²!$FRAC_CLOSE" } == true
                if (afterValue) t + (if (label == "x²") "²" else "!") else expr
            }
            label == "()" -> {
                // One smart key: closes an open bracket after a number, otherwise opens one.
                // A bracket right after a number multiplies: 2( → 2×(
                val stillOpen = expr.count { it == '(' } - expr.count { it == ')' }
                val c = expr.lastOrNull()
                val afterValue = c != null && (c.isDigit() || c in ").%πe²!$FRAC_CLOSE")
                when {
                    stillOpen > 0 && afterValue -> expr.trimEnd('.') + ")"
                    afterValue -> expr.trimEnd('.') + "×("
                    else -> "$expr("
                }
            }
            label in binaryOps -> {
                if (label == "-" && (last == null || last in setOf("×", "÷", "^", "("))) {
                    return expr + "-"
                }
                val trimmed = expr.trimEnd { it.toString() in binaryOps || it == '.' }
                // Nothing to work on yet: right at the start, or right after "("
                if (trimmed.isEmpty() || trimmed.last() == '(') expr else trimmed + label
            }
            label == "%" -> {
                val trimmed = expr.trimEnd { it.toString() in binaryOps || it == '.' }
                if (trimmed.isEmpty() || trimmed.last() == '%' || trimmed.last() == '(') expr
                else "$trimmed%"
            }
            label == "." -> {
                val currentNumber = expr.takeLastWhile { it.isDigit() || it == '.' }
                when {
                    '.' in currentNumber -> expr
                    currentNumber.isEmpty() -> expr + (if (afterClosed) "×0." else "0.")
                    else -> "$expr."
                }
            }
            else -> if (afterClosed) "$expr×$label" else expr + label
        }
    }
    fun toggleHistory() {
        _uiState.value = _uiState.value.copy(isHistoryVisible = !_uiState.value.isHistoryVisible)
    }

    fun clearHistory() {
        viewModelScope.launch { repository.clear() }
    }

    fun reuseHistoryEntry(entry: HistoryEntity) {
        justEvaluated = true
        _uiState.value = _uiState.value.copy(
            expression = entry.result,
            result = "",
            fraction = null,
            showDecimal = false,
            cursor = entry.result.length,
            showCursor = false,
            isHistoryVisible = false
        )
    }

    fun triggerEasterEgg() {
        _uiState.value = _uiState.value.copy(isEasterEggVisible = true)
    }

    fun dismissEasterEgg() {
        _uiState.value = _uiState.value.copy(isEasterEggVisible = false)
    }

    private fun isCompleteExpression(expr: String): Boolean {
        if (expr.isBlank()) return false
        if (Fractions.hasEmptyPart(expr)) return false
        val trailingOperator = Regex("[+\\-×÷^(]$")
        if (trailingOperator.containsMatchIn(expr)) return false
        // Editing in the middle can leave broken spots, like deleting the 1 in 45-1+124
        // gives 45-+124. Show no answer until it's fixed, instead of a wrong one.
        if (expr.first() in "+×÷^%)²!") return false
        for (i in 1 until expr.length) {
            val a = expr[i - 1]
            val b = expr[i]
            val aIsOp = a in "+-×÷^"
            when {
                // two signs in a row; only a minus after × ÷ ^ ( is fine (2×-3, (-3))
                b in "+×÷^" && (aIsOp || a == '(') -> return false
                b == '-' && a in "+-" -> return false
                // % or ) right after a sign or "("
                b in "%)²!" && (aIsOp || a == '(') -> return false
            }
        }
        return true
    }

    /** Adds the ")" still missing at the end, so (2+3 can already show 5. */
    private fun closeBrackets(expr: String): String {
        val stillOpen = expr.count { it == '(' } - expr.count { it == ')' }
        return if (stillOpen > 0) expr + ")".repeat(stillOpen) else expr
    }

    private fun evaluatePreview(expression: String, degrees: Boolean = _uiState.value.degrees): String {
        if (!isCompleteExpression(expression)) return ""
        return calculate(closeBrackets(expression), degrees) ?: ""
    }

    private fun previewFraction(expression: String): String? {
        if (!isCompleteExpression(expression)) return null
        return Fractions.answer(closeBrackets(expression))
    }

    private fun evaluate() {
        val current = _uiState.value
        if (justEvaluated && current.result.isNotEmpty() && current.result != "Error" && lastEvaluatedDegrees == current.degrees) return
        val typed = current.expression
        if (!isCompleteExpression(typed)) {
            _uiState.value = _uiState.value.copy(result = "Error", fraction = null)
            return
        }
        val expression = closeBrackets(typed)
        val resStr = calculate(expression, _uiState.value.degrees)
        if (resStr == null) {
            _uiState.value = _uiState.value.copy(result = "Error", fraction = null)
            return
        }
        val fraction = Fractions.answer(expression)
        justEvaluated = true
        lastEvaluatedDegrees = _uiState.value.degrees
        _uiState.value = _uiState.value.copy(
            expression = expression,
            result = resStr,
            fraction = fraction,
            showDecimal = false,
            cursor = expression.length,
            showCursor = false
        )

        viewModelScope.launch {
            repository.save(expression = expression, result = fraction ?: resStr)
        }
    }

    /**
     * The answer as display text, or null when it can't be worked out.
     * Keypad maths is done exactly (see [ExactMath]); exp4j is only the fallback,
     * e.g. for a result like 1.5E20 reused from history.
     */
    private fun calculate(typed: String, degrees: Boolean): String? {
        val expression = Fractions.toPlain(typed)
        ExactMath.evaluate(expression, degrees)?.let { return formatExact(it) }
        // Anything with sin, ln, π and so on that ExactMath refused is an error, not a job for exp4j
        if (hasScientificSymbols(expression)) return null
        return try {
            val sanitized = expression
                .replace("×", "*")
                .replace("÷", "/")
                .replace("%", "/100")

            val res = ExpressionBuilder(sanitized)
                .build()
                .evaluate()

            if (res.isNaN() || res.isInfinite()) null else formatNumber(res)
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        fun factory(application: Application): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return CalculatorViewModel(application) as T
                }
            }
    }
}