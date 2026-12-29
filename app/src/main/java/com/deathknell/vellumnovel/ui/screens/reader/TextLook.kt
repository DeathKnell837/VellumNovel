package com.deathknell.vellumnovel.ui.screens.reader

import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.data.local.ReaderFontOption
import com.deathknell.vellumnovel.data.local.ReaderTextAlign
import com.deathknell.vellumnovel.data.reader.BookPage
import com.deathknell.vellumnovel.data.reader.LineMap
import com.deathknell.vellumnovel.data.reader.Paginator
import com.deathknell.vellumnovel.data.reader.TextBlock
import com.deathknell.vellumnovel.data.repository.LoadedChapter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.ceil

/** The settings of the Text panel. They change on screen at once and are saved when a finger lifts. */
@Immutable
data class TextSettings(
    val font: ReaderFontOption = ReaderFontOption.SANS,
    val size: Float = 14f,
    val lineHeight: Float = 1.42f,
    val paragraphGap: Float = 10f,
    val margin: Float = 18f,
    val align: ReaderTextAlign = ReaderTextAlign.LEFT,
    val boldStarts: Boolean = false
) {
    companion object {
        fun of(p: AppPreferences) = TextSettings(
            font = p.readerFont,
            size = p.fontSizeSp,
            lineHeight = p.lineHeightMultiplier,
            paragraphGap = p.paragraphSpacingDp,
            margin = p.horizontalMarginDp,
            align = p.textAlign,
            boldStarts = p.bionicReading
        )
    }
}

/**
 * Everything that decides where a line of text ends: font, size and room. The list, the pages and
 * the sums that find a place again all use the same one. Colour isn't part of it, so a new theme
 * lays out nothing again.
 */
class TextLook(
    val settings: TextSettings,
    val widthPx: Int,
    val pageHeightPx: Int,
    private val measurer: TextMeasurer,
    private val newMeasurer: () -> TextMeasurer,
    density: Density
) {
    val body: TextStyle = run {
        val justify = settings.align == ReaderTextAlign.JUSTIFY
        TextStyle(
            fontFamily = when (settings.font) {
                ReaderFontOption.SERIF, ReaderFontOption.CURSIVE -> FontFamily.Serif
                ReaderFontOption.MONO -> FontFamily.Monospace
                ReaderFontOption.SANS, ReaderFontOption.OPEN_SPACED -> FontFamily.SansSerif
            },
            fontStyle = if (settings.font == ReaderFontOption.CURSIVE) FontStyle.Italic else FontStyle.Normal,
            fontSize = settings.size.sp,
            lineHeight = (settings.size * settings.lineHeight).sp,
            letterSpacing = if (settings.font == ReaderFontOption.OPEN_SPACED) 0.55.sp else 0.08.sp,
            textAlign = if (justify) TextAlign.Justify else TextAlign.Start,
            hyphens = if (justify) Hyphens.Auto else Hyphens.None,
            // Balancing whole paragraphs takes a slow phone two to three times as long and only
            // shows when both edges are straight.
            lineBreak = if (justify) LineBreak.Paragraph else LineBreak.Simple
        )
    }
    val title: TextStyle = TextStyle(
        fontFamily = body.fontFamily,
        fontStyle = body.fontStyle,
        fontWeight = FontWeight.Bold,
        fontSize = (settings.size + 6f).sp,
        lineHeight = ((settings.size + 6f) * 1.3f).sp
    )
    val gapPx: Int = with(density) { settings.paragraphGap.dp.roundToPx() }
    private val titleRoomPx: Int = with(density) { TITLE_EXTRA.toPx() + 16.sp.toPx() }.toInt()

    fun textOf(block: TextBlock): AnnotatedString =
        if (settings.boldStarts) boldStarts(block.text) else AnnotatedString(block.text)

    fun measure(block: TextBlock): TextLayoutResult = measurer.lay(textOf(block), body)

    /** Pixels from the top of the block to the line that holds a letter. */
    fun lineTop(block: TextBlock, charInBlock: Int): Int {
        val laid = measure(block)
        return laid.getLineTop(laid.getLineForOffset(charInBlock.coerceIn(0, block.text.length))).toInt()
    }

    /** First letter and first letter after it of the line at a height, counted in the block. */
    fun lineAt(block: TextBlock, y: Int): IntRange {
        val laid = measure(block)
        val line = laid.getLineForVerticalPosition(y + 1f)
        return laid.getLineStart(line) until laid.getLineEnd(line).coerceAtLeast(laid.getLineStart(line) + 1)
    }

    fun titleHeight(chapter: LoadedChapter): Int = titleHeight(measurer, chapter)

    private fun titleHeight(m: TextMeasurer, chapter: LoadedChapter): Int =
        m.lay(AnnotatedString(chapter.title), title).size.height + titleRoomPx

    /**
     * Cuts a chapter into pages off the main thread. [early] gets the pages around [wantedBlock] as
     * soon as they are there, also off the main thread, so a long chapter opens without a wait.
     */
    suspend fun pages(chapter: LoadedChapter, wantedBlock: Int, early: (List<BookPage>) -> Unit): List<BookPage> =
        withContext(Dispatchers.Default) {
            val out = ArrayList<BookPage>()
            // A measurer isn't safe to share between threads.
            val own = newMeasurer()
            val blocks = chapter.text.blocks
            var shownEarly = false
            Paginator(
                pageHeight = pageHeightPx,
                titleHeight = titleHeight(own, chapter),
                gapAfter = { if (blocks[it].endsParagraph) gapPx else 0 },
                lines = {
                    ensureActive()
                    Lines(own.lay(textOf(blocks[it]), body))
                }
            ).paginate(blocks.size) { page ->
                out.add(page)
                if (!shownEarly && (page.parts.firstOrNull()?.block ?: 0) > wantedBlock) {
                    shownEarly = true
                    early(out.toList())
                }
            }
            out
        }

    private fun TextMeasurer.lay(text: AnnotatedString, style: TextStyle): TextLayoutResult =
        measure(text = text, style = style, constraints = Constraints(maxWidth = widthPx.coerceAtLeast(1)))

    private class Lines(private val laid: TextLayoutResult) : LineMap {
        override val lineCount get() = laid.lineCount
        override fun top(line: Int) = laid.getLineTop(line)
        override fun bottom(line: Int) = laid.getLineBottom(line)
        override fun startChar(line: Int) = laid.getLineStart(line)
    }

    companion object {
        /** Room under a chapter title: the line with its length, and air. */
        val TITLE_EXTRA = 30.dp
        private val WORDS = Regex("\\S+")

        /** Bold first letters of every word, which some people find easier to follow. */
        fun boldStarts(text: String): AnnotatedString = buildAnnotatedString {
            var at = 0
            for (m in WORDS.findAll(text)) {
                append(text, at, m.range.first)
                val word = m.value
                val bold = when {
                    word.length <= 2 -> 1
                    word.length <= 5 -> 2
                    word.length <= 8 -> 3
                    else -> ceil(word.length * 0.42).toInt()
                }
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(word.substring(0, bold)) }
                append(word.substring(bold))
                at = m.range.last + 1
            }
            append(text, at, text.length)
        }
    }
}
