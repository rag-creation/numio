package com.rr.numio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em

/** A stacked fraction's numbers are this size of the text around them. */
private const val PART_SCALE = 0.62f

/** How tall a stacked fraction is, in ems of the text around it. */
private const val FRACTION_HEIGHT_EM = 1.75f

/**
 * Text with stacked fractions, ready for a Text: each ⟨a⁄b⟩ becomes one placeholder (one
 * character in [text]), drawn by [fractionContent]. Also maps cursor positions between the
 * expression and [text], since one fraction is several characters in the expression.
 */
internal class MathLayout(expression: String) {
    val spans: List<FractionSpan> = Fractions.spans(expression)
    val text: AnnotatedString
    private val exprToShown = IntArray(expression.length + 1)
    private val shownToExpr: IntArray

    init {
        val back = ArrayList<Int>()
        var shown = 0
        var i = 0
        var next = 0
        text = buildAnnotatedString {
            while (i < expression.length) {
                val span = spans.getOrNull(next)
                if (span != null && i == span.open) {
                    for (j in span.open..span.close) exprToShown[j] = shown
                    back += span.open
                    appendInlineContent(id(next), "�")
                    shown++
                    i = span.close + 1
                    next++
                } else {
                    exprToShown[i] = shown
                    back += i
                    append(expression[i])
                    shown++
                    i++
                }
            }
        }
        exprToShown[expression.length] = shown
        back += expression.length
        shownToExpr = back.toIntArray()
    }

    val hasFractions get() = spans.isNotEmpty()

    /** Where an expression cursor is in [text]. Inside a fraction: the fraction's own spot. */
    fun toShown(cursor: Int) = exprToShown[cursor.coerceIn(0, exprToShown.size - 1)]

    /** The expression position for a tap at [offset] in [text] (before or after a fraction). */
    fun toExpression(offset: Int) = shownToExpr[offset.coerceIn(0, shownToExpr.size - 1)]

    fun id(index: Int) = "fraction$index"
}

/** Width of a stacked fraction in ems of the text around it: the longer part, plus room. */
private fun fractionWidthEm(top: String, bottom: String): Float {
    val digits = maxOf(top.length, bottom.length, 1)
    return digits * 0.6f * PART_SCALE + 0.45f
}

/**
 * The inline content for each fraction in [layout]. [caretIn] says which part of which
 * fraction shows the blinking cursor (index to bottom?); [onTapPart] gets taps on a part.
 */
internal fun fractionContent(
    expression: String,
    layout: MathLayout,
    fontSize: TextUnit,
    color: Color,
    caretColor: Color = Color.Transparent,
    caretIn: Pair<Int, Boolean>? = null,
    onTapPart: ((index: Int, bottom: Boolean) -> Unit)? = null
): Map<String, InlineTextContent> = layout.spans.mapIndexed { index, span ->
    val top = span.top(expression)
    val bottom = span.bottom(expression)
    layout.id(index) to InlineTextContent(
        Placeholder(
            width = fractionWidthEm(top, bottom).em,
            height = FRACTION_HEIGHT_EM.em,
            placeholderVerticalAlign = PlaceholderVerticalAlign.Center
        )
    ) {
        StackedFraction(
            top = top,
            bottom = bottom,
            partSize = fontSize * PART_SCALE,
            color = color,
            caretColor = caretColor,
            caretInBottom = caretIn?.takeIf { it.first == index }?.second,
            onTapPart = onTapPart?.let { tap -> { isBottom: Boolean -> tap(index, isBottom) } }
        )
    }
}.toMap()

/** One fraction, number over number. An empty part shows a small box to fill in. */
@Composable
private fun StackedFraction(
    top: String,
    bottom: String,
    partSize: TextUnit,
    color: Color,
    caretColor: Color,
    caretInBottom: Boolean?,
    onTapPart: ((Boolean) -> Unit)?
) {
    val tapModifier = if (onTapPart != null) {
        Modifier.pointerInput(Unit) {
            detectTapGestures { position -> onTapPart(position.y > size.height / 2f) }
        }
    } else {
        Modifier
    }
    Column(
        modifier = Modifier.fillMaxSize().then(tapModifier),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        FractionPart(top, partSize, color, caretColor, caret = caretInBottom == false)
        Box(
            modifier = Modifier
                .padding(vertical = 2.dp)
                .fillMaxWidth(0.92f)
                .height(2.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(color)
        )
        FractionPart(bottom, partSize, color, caretColor, caret = caretInBottom == true)
    }
}

@Composable
private fun FractionPart(text: String, size: TextUnit, color: Color, caretColor: Color, caret: Boolean) {
    val density = LocalDensity.current
    val lineDp = with(density) { (size * 1.1f).toDp() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (text.isEmpty()) {
            Box(
                modifier = Modifier
                    .size(width = lineDp * 0.62f, height = lineDp * 0.85f)
                    .border(1.5.dp, if (caret) caretColor else color.copy(alpha = 0.45f), RoundedCornerShape(3.dp))
            )
        } else {
            Text(
                text = text,
                fontSize = size,
                lineHeight = size * 1.1f,
                color = color,
                maxLines = 1,
                softWrap = false
            )
            if (caret) {
                Box(
                    modifier = Modifier
                        .padding(start = 1.dp)
                        .width(2.dp)
                        .height(lineDp * 0.8f)
                        .background(caretColor)
                )
            }
        }
    }
}

/**
 * Read-only text that draws any fractions stacked: answers and history. With a fraction in it
 * the whole line is set at [fontSize] × [fractionScale], so the small stacked numbers stay readable.
 */
@Composable
internal fun MathText(
    text: String,
    fontSize: TextUnit,
    color: Color,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight? = null,
    textAlign: TextAlign? = null,
    fractionScale: Float = 1.3f
) {
    val layout = MathLayout(text)
    if (!layout.hasFractions) {
        Text(
            text = text,
            fontSize = fontSize,
            fontWeight = fontWeight,
            textAlign = textAlign,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier
        )
        return
    }
    val size = fontSize * fractionScale
    Text(
        text = layout.text,
        inlineContent = fractionContent(text, layout, size, color),
        fontSize = size,
        fontWeight = fontWeight,
        textAlign = textAlign,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Clip,
        modifier = modifier
    )
}

/** The sci-panel key for fractions: two little boxes over a line. */
@Composable
internal fun FractionKeyIcon(labelSize: Float, color: Color) {
    val box = Modifier
        .size(width = (labelSize * 0.62f).dp, height = (labelSize * 0.42f).dp)
        .border(1.5.dp, color, RoundedCornerShape(2.dp))
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(box)
        Box(
            modifier = Modifier
                .padding(vertical = 2.dp)
                .size(width = (labelSize * 0.9f).dp, height = 2.dp)
                .background(color)
        )
        Box(box)
    }
}
