package com.deathknell.vellumnovel.data.engine

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser
import org.jsoup.parser.Tag
import org.jsoup.select.NodeFilter
import org.jsoup.select.NodeTraversor

/** Turns a web page or an EPUB chapter into plain paragraphs, one blank line between them. */
internal object ChapterHtml {
    private const val BR = '\uE000'

    private val TAG = Regex(
        "</?(p|div|br|html|body|h[1-6]|section|article|blockquote|span|table|script|style|i|em|b|strong|u|font|center|a|img|hr|ul|ol|li|pre)\\b[^<>]*>",
        RegexOption.IGNORE_CASE
    )
    private val BLOCK_TAG = Regex("<(p|div|br|html|body|h[1-6]|section|article|blockquote|table|hr|ul|ol|li|pre)\\b", RegexOption.IGNORE_CASE)
    private val ENTITY = Regex("&(?:[a-zA-Z]{2,8}|#\\d{1,7}|#[xX][0-9a-fA-F]{1,6});")
    private val STORY_ANGLE = Regex("<([A-Za-z][A-Za-z0-9'-]*)([^<>\\n]{0,80})>")
    private val HIDDEN_CLASS = Regex("\\.([A-Za-z_][\\w-]*)\\s*\\{[^\\{\\}]*display\\s*:\\s*none", RegexOption.IGNORE_CASE)
    private val HIDDEN_STYLE = Regex("display\\s*:\\s*none", RegexOption.IGNORE_CASE)

    private const val NEVER_STORY = "script, noscript, iframe, svg, button, select, input, textarea, nav, " +
        ".mw-editsection, .ws-noexport, .gen_header, .headertemplate, .footertemplate, .noprint, .toc, .navbox, " +
        ".chapter-nav, .post-navigation, .sharedaddy, .ad, .ads"

    private val BLOCKS = setOf(
        "p", "div", "section", "article", "main", "header", "footer", "aside", "center", "form", "figure", "figcaption",
        "h1", "h2", "h3", "h4", "h5", "h6", "blockquote", "ul", "ol", "li", "dl", "dt", "dd", "address",
        "tbody", "thead", "tfoot", "tr", "td", "th", "table", "details", "summary"
    )

    /** Plain text for [text], whatever it is. The second value says if anything had to be taken apart. */
    fun toPlain(text: String): Pair<String, Boolean> = when {
        text.indexOf('<') >= 0 && TAG.containsMatchIn(text) -> extract(text) to true
        text.indexOf('&') >= 0 && ENTITY.containsMatchIn(text) -> Parser.unescapeEntities(text, false) to true
        else -> text to false
    }

    fun extract(html: String): String {
        val doc = Jsoup.parse(keepStoryAngles(html))
        dropPageParts(doc)
        // In plain text with a few <i> tags the line breaks are real. In a real page they are not.
        val collector = Collector(keepNewlines = !BLOCK_TAG.containsMatchIn(html))
        NodeTraversor.filter(collector, doc.body())
        collector.flush()
        return collector.blocks.joinToString("\n\n")
    }

    /** <Sword of Light> in a story is not a tag. Left alone, the parser would throw it away. */
    private fun keepStoryAngles(html: String): String {
        val start = html.take(400)
        if (start.contains("<html", true) || start.contains("<?xml", true) || start.contains("<!doctype", true)) return html
        return STORY_ANGLE.replace(html) { m ->
            val name = m.groupValues[1]
            val rest = m.groupValues[2]
            val words = name[0].isUpperCase() && rest.startsWith(' ') && '=' !in rest && rest.trim() != "/"
            val lone = name.length == 1 && name[0].isUpperCase() && rest.isEmpty() && name != "P" && !html.contains("</$name>", true)
            if (words || lone || (!Tag.isKnownTag(name.lowercase()) && '=' !in rest && !html.contains("</$name>", true))) {
                "&lt;$name$rest&gt;"
            } else {
                m.value
            }
        }
    }

    private fun dropPageParts(doc: Document) {
        val hidden = HashSet<String>()
        for (style in doc.select("style")) HIDDEN_CLASS.findAll(style.data()).forEach { hidden += it.groupValues[1] }
        doc.select("style").remove()
        doc.select(NEVER_STORY).remove()
        doc.select("[hidden]").remove()
        doc.select("[style]").filter { HIDDEN_STYLE.containsMatchIn(it.attr("style")) }.forEach { it.remove() }
        for (name in hidden) doc.getElementsByClass(name).remove()
        for (part in doc.select("header, footer, form")) {
            val all = part.text().length
            val links = part.select("a").sumOf { it.text().length }
            if (all < 200 || links * 2 > all) part.remove()
        }
    }

    private class Collector(private val keepNewlines: Boolean) : NodeFilter {
        val blocks = ArrayList<String>()
        private val run = StringBuilder()
        private var bullet = false

        override fun head(node: Node, depth: Int): NodeFilter.FilterResult {
            if (node is TextNode) {
                run.append(node.wholeText)
                return NodeFilter.FilterResult.CONTINUE
            }
            if (node !is Element) return NodeFilter.FilterResult.CONTINUE
            when (val tag = node.normalName()) {
                "br" -> run.append(BR)
                "hr" -> {
                    flush()
                    blocks += "* * *"
                }
                "pre" -> {
                    flush()
                    val text = node.wholeText().trimEnd()
                    if (text.isNotBlank()) blocks += text
                    return NodeFilter.FilterResult.SKIP_ENTIRELY
                }
                "table" -> {
                    flush()
                    val rows = dataRows(node)
                    if (rows != null) {
                        if (rows.isNotEmpty()) blocks += rows.joinToString("\n")
                        return NodeFilter.FilterResult.SKIP_ENTIRELY
                    }
                }
                in BLOCKS -> {
                    flush()
                    if (tag == "li") bullet = true
                }
            }
            return NodeFilter.FilterResult.CONTINUE
        }

        override fun tail(node: Node?, depth: Int): NodeFilter.FilterResult {
            if (node is Element && node.normalName() in BLOCKS) {
                flush()
                bullet = false
            }
            return NodeFilter.FilterResult.CONTINUE
        }

        fun flush() {
            if (run.isEmpty()) return
            val text = tidy(run)
            run.setLength(0)
            if (text.isEmpty()) return
            blocks += if (bullet) "• $text" else text
            bullet = false
        }

        /** Rows of a real table, or null when the table only lays out the page. */
        private fun dataRows(table: Element): List<String>? {
            if (table.selectFirst("table table") != null) return null
            val cells = table.select("td, th")
            if (cells.any { it.select("p").size > 2 || it.text().length > 400 }) return null
            return table.select("tr").mapNotNull { row ->
                val parts = row.select("td, th").map { cell -> tidy(cellText(cell)) }.filter { it.isNotEmpty() }
                when (parts.size) {
                    0 -> null
                    1 -> parts[0]
                    else -> parts.joinToString(" | ") { it.replace('\n', ' ') }
                }
            }
        }

        private fun cellText(cell: Element): CharSequence {
            val sb = StringBuilder()
            NodeTraversor.traverse({ node, _ ->
                if (node is TextNode) sb.append(node.wholeText)
                else if (node is Element && (node.normalName() == "br" || (node !== cell && node.normalName() in BLOCKS && sb.isNotBlank()))) sb.append(BR)
            }, cell)
            return sb
        }

        /** Spaces collapsed, lines trimmed. A no-break space stays, the broken-letter repair needs it. */
        private fun tidy(s: CharSequence): String {
            val out = StringBuilder(s.length)
            for (c in s) {
                when {
                    c == BR || (keepNewlines && c == '\n') -> {
                        while (out.isNotEmpty() && out.last() == ' ') out.setLength(out.length - 1)
                        out.append('\n')
                    }
                    c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\u000C' ->
                        if (out.isNotEmpty() && out.last() != ' ' && out.last() != '\n') out.append(' ')
                    else -> out.append(c)
                }
            }
            return out.toString().trim { it == ' ' || it == '\n' }.let { if (it.isBlank()) "" else it }
        }
    }
}
