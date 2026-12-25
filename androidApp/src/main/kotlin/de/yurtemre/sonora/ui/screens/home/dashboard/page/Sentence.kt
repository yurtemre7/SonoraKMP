package de.yurtemre.sonora.ui.screens.home.dashboard.page

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import de.yurtemre.sonora.ui.components.AlbumArt
import de.yurtemre.sonora.ui.components.AppDropdownMenu
import kotlin.math.roundToInt

/** A word on offer in the menu of a [Bit.Word]. */
internal class WordOption(val text: String, val note: String, val selected: Boolean, val pick: () -> Unit)

/** What is put into the places of a sentence. */
internal sealed interface Bit {
    /** The name of music, underlined; a tap opens it. [art] is drawn in front of it, as tall as the letters. */
    class Name(val text: String, val art: Art? = null, val onClick: () -> Unit) : Bit
    class Art(val path: String?, val title: String, val artist: String?)
    /** A word on a coloured ground that opens a menu with other words for its place. */
    class Word(val text: String, val options: List<WordOption>) : Bit
    /** A drawing [widthEm] letters wide and one tall. TalkBack gets nothing: the sentence says it. */
    class Drawing(val widthEm: Float, val content: @Composable () -> Unit) : Bit
    class Plain(val text: String) : Bit
}

/** A character from the private use area for each place, so the text can be cut there after it was formatted. */
private const val MARK = '\uE000'
internal val Marks: Array<Any> = Array(5) { (MARK + it).toString() }

private class Drawn(val range: TextRange, val word: Boolean)

/**
 * A sentence in large type. [template] is a string resource formatted with [Marks]; [bits] go where the marks are, in
 * whatever order the language puts them. Type that is too large for its longest word shrinks until the word fits.
 */
@Composable
internal fun Sentence(template: String, bits: List<Bit>, style: TextStyle, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val room = constraints.maxWidth
        val fitted = remember(template, bits, style, room, density) {
            val words = longestWords(template, bits)
            val widest = words.maxOfOrNull { (word, extra) ->
                measurer.measure(word, style, softWrap = false, maxLines = 1).size.width + with(density) { style.fontSize.toPx() } * extra
            } ?: 0f
            val scale = if (widest > room && room > 0) (room / widest * 0.98f).coerceAtLeast(0.4f) else 1f
            if (scale == 1f) style else style.copy(fontSize = style.fontSize * scale, lineHeight = style.lineHeight * scale)
        }
        SentenceText(template, bits, fitted, cs.onSurface)
    }
}

/** Every unbreakable piece with the extra ems its decoration needs. */
private fun longestWords(template: String, bits: List<Bit>): List<Pair<String, Float>> = buildList {
    template.split(' ', *Marks.map { (it as String)[0] }.toCharArray()).forEach { add(it to 0f) }
    bits.forEach { b ->
        when (b) {
            is Bit.Name -> b.text.split(' ').forEachIndexed { i, w -> add(w to if (i == 0 && b.art != null) 1.2f else 0f) }
            is Bit.Word -> add(b.text to 0.6f)
            is Bit.Plain -> b.text.split(' ').forEach { add(it to 0f) }
            is Bit.Drawing -> Unit
        }
    }
    // Languages without spaces break anywhere, so a long run of their letters is no obstacle.
}.filterNot { (w, _) -> w.any { it.code >= 0x3040 } }

@Composable
private fun SentenceText(template: String, bits: List<Bit>, style: TextStyle, color: Color) {
    val cs = MaterialTheme.colorScheme
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var open by remember { mutableStateOf<Int?>(null) }
    val drawn = ArrayList<Drawn>()
    val inline = HashMap<String, InlineTextContent>()
    // A pressed or focused name shows it on its ground; the lines and the coloured words are drawn below.
    val nameStyles = TextLinkStyles(
        style = SpanStyle(), pressedStyle = SpanStyle(background = cs.surfaceContainerHighest), focusedStyle = SpanStyle(background = cs.surfaceContainerHighest),
        hoveredStyle = SpanStyle(),
    )
    val wordStyles = TextLinkStyles(SpanStyle(color = cs.onSecondary))
    val text = buildAnnotatedString {
        fun put(bit: Bit, index: Int) {
            when (bit) {
                is Bit.Plain -> append(bit.text)
                is Bit.Drawing -> {
                    inline["d$index"] = InlineTextContent(Placeholder(bit.widthEm.em, 0.9.em, PlaceholderVerticalAlign.TextCenter)) { bit.content() }
                    appendInlineContent("d$index", " ")
                }
                is Bit.Name -> withLink(LinkAnnotation.Clickable("n$index", nameStyles) { bit.onClick() }) {
                    if (bit.art != null) {
                        inline["a$index"] = InlineTextContent(Placeholder(0.86.em, 0.86.em, PlaceholderVerticalAlign.TextCenter)) {
                            AlbumArt(bit.art.path, bit.art.title, Modifier.fillMaxSize(), RoundedCornerShape(5.dp), decorative = true, artist = bit.art.artist, placeholderText = false)
                        }
                        appendInlineContent("a$index", " ")
                        append(NBSP)
                    }
                    val from = length
                    append(bit.text)
                    drawn += Drawn(TextRange(from, length), word = false)
                }
                is Bit.Word -> {
                    val from = length
                    withLink(LinkAnnotation.Clickable("w$index", wordStyles) { open = index }) {
                        // The spaces are the ground's margin; none of them may be a place to break the line.
                        append(NBSP); append(bit.text.replace(' ', NBSP)); append(NBSP)
                    }
                    drawn += Drawn(TextRange(from, length), word = true)
                }
            }
        }
        withStyle(SpanStyle(color = color)) {
            template.forEach { c ->
                val at = c - MARK
                if (at in bits.indices) put(bits[at], at) else append(c)
            }
        }
    }
    Box {
        Text(
            text, style = style, inlineContent = inline, onTextLayout = { layout = it },
            modifier = Modifier.fillMaxWidth().drawBehind {
                val l = layout?.takeIf { it.layoutInput.text.length == text.length } ?: return@drawBehind
                val em = l.layoutInput.style.fontSize.let { if (it.isSp) it.toPx() else 0f }
                for (d in drawn) for ((line, box) in l.boxes(d.range)) {
                    if (d.word) {
                        val base = l.getLineBaseline(line)
                        drawRoundRect(
                            cs.secondary, Offset(box.left, base - em * 1.0f), Size(box.width, em * 1.38f), CornerRadius(8.dp.toPx()),
                        )
                    } else drawRect(cs.primary, Offset(box.left, l.getLineBaseline(line) + em * 0.11f), Size(box.width, 3.dp.toPx()))
                }
            },
        )
        open?.let { index ->
            val word = bits.getOrNull(index) as? Bit.Word ?: return@let
            val box = layout?.let { l -> drawn.filter { it.word }.getOrNull(bits.take(index).count { it is Bit.Word })?.let { l.boxes(it.range).lastOrNull()?.second } }
            Box(Modifier.offset { IntOffset(box?.left?.roundToInt() ?: 0, box?.bottom?.roundToInt() ?: 0) }) {
                AppDropdownMenu(true, { open = null }) {
                    word.options.forEach { o ->
                        DropdownMenuItem(
                            text = {
                                Column(Modifier.padding(vertical = 4.dp)) {
                                    Text(o.text, style = MaterialTheme.typography.titleMedium)
                                    Text(o.note, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                                }
                            },
                            trailingIcon = { if (o.selected) Icon(Icons.Rounded.Check, null) },
                            modifier = Modifier.semantics { selected = o.selected },
                            onClick = { open = null; o.pick() },
                        )
                    }
                }
            }
        }
    }
}

private const val NBSP = '\u00A0'

/** The parts of [range] on each line it runs over, as (line, box). */
private fun TextLayoutResult.boxes(range: TextRange): List<Pair<Int, Rect>> {
    if (range.collapsed || range.end > layoutInput.text.length) return emptyList()
    return (getLineForOffset(range.start)..getLineForOffset(range.end - 1)).mapNotNull { line ->
        val from = maxOf(range.start, getLineStart(line))
        val to = minOf(range.end, getLineEnd(line, visibleEnd = true))
        if (from >= to) return@mapNotNull null
        val first = getBoundingBox(from)
        val last = getBoundingBox(to - 1)
        line to Rect(minOf(first.left, last.left), first.top, maxOf(first.right, last.right), first.bottom)
    }
}
