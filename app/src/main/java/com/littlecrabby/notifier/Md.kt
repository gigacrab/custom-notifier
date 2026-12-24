package com.littlecrabby.notifier

/** What a line of the note is. */
enum class Kind { HEADING, TEXT, BULLET, NUMBER, TASK, CODE, RULE, TABLE, GAP }

/** How a stretch of text inside a line looks. */
enum class Look { BOLD, ITALIC, STRIKE, CODE, LINK, MARK }

data class Bit(val from: Int, val to: Int, val look: Look)

data class Row(
    val kind: Kind,
    val text: String = "",
    val bits: List<Bit> = emptyList(),
    /** Heading level (1 to 6), or how deep a list item is nested (from 0). */
    val level: Int = 0,
    val done: Boolean = false,
    /** "3." for a numbered item. */
    val mark: String = "",
    /** How many quote bars stand in front of the line. */
    val quote: Int = 0,
)

/**
 * Turns Markdown, as Obsidian writes it, into rows for the widget.
 * Plain Kotlin with no Android code, so it can be tested anywhere.
 */
object Md {
    private val heading = Regex("^ {0,3}(#{1,6})[ \\t]+(.*?)(?:[ \\t]+#+)?[ \\t]*$")
    private val rule = Regex("^ {0,3}([-*_])[ \\t]*(?:\\1[ \\t]*){2,}$")
    private val task = Regex("^([ \\t]*)(?:[-*+]|\\d{1,9}[.)])[ \\t]+\\[(.)](?:[ \\t]+(.*))?$")
    private val bullet = Regex("^([ \\t]*)[-*+](?:[ \\t]+(.*))?$")
    private val number = Regex("^([ \\t]*)(\\d{1,9})[.)](?:[ \\t]+(.*))?$")
    private val fence = Regex("^[ \\t]*(`{3,}|~{3,})[ \\t]*([^`]*)$")
    private val quoted = Regex("^ {0,3}>[ \\t]?(.*)$")
    private val callout = Regex("^\\[!([\\w-]+)][+-]?[ \\t]*(.*)$")
    private val separator = Regex("^[ \\t]*\\|?[ \\t]*:?-+:?[ \\t]*(?:\\|[ \\t]*:?-+:?[ \\t]*)*\\|?[ \\t]*$")
    private val underline = Regex("^ {0,3}(=+|-{2,})[ \\t]*$")
    private val blockId = Regex("[ \\t]\\^[A-Za-z0-9-]+[ \\t]*$")
    private val comment = Regex("%%.*?%%|<!--.*?-->", RegexOption.DOT_MATCHES_ALL)

    /** Code blocks that Obsidian plugins turn into something else. Their source would only be noise. */
    private val computed = setOf("dataview", "dataviewjs", "tasks", "query", "mermaid", "chart", "button", "tracker", "base")

    fun parse(source: String, hideDone: Boolean = false): List<Row> = rows(clean(source), hideDone)

    private fun clean(source: String): List<String> {
        val text = source.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        var lines = text.split('\n')
        if (lines[0].trim() == "---") {
            val end = (1 until lines.size).firstOrNull { lines[it].trim() == "---" || lines[it].trim() == "..." }
            if (end != null) lines = lines.drop(end + 1)
        }
        if (lines.none { "%%" in it || "<!--" in it }) return lines
        return comment.replace(lines.joinToString("\n"), "").split('\n')
    }

    private fun rows(lines: List<String>, hideDone: Boolean): List<Row> {
        val out = ArrayList<Row>()
        val depths = ArrayList<Int>()
        var blank = false
        var hidden = -1
        var i = 0

        fun add(row: Row) {
            val last = out.lastOrNull()?.kind
            val wantsGap = blank || row.kind == Kind.HEADING
            if (wantsGap && last != null && last != Kind.GAP && last != Kind.HEADING) out += Row(Kind.GAP)
            blank = false
            out += row
        }

        fun depth(indent: Int): Int {
            while (depths.isNotEmpty() && indent < depths.last()) depths.removeAt(depths.lastIndex)
            if (depths.isEmpty() || indent >= depths.last() + 2) depths += indent
            return depths.size - 1
        }

        while (i < lines.size) {
            val line = lines[i]
            if (line.isBlank()) { blank = true; i++; continue }
            val indent = width(line)
            if (hidden >= 0) {
                if (indent > hidden) { i++; continue }
                hidden = -1
            }

            val open = fence.matchEntire(line)
            if (open != null) {
                val (ticks, info) = open.destructured
                val end = (i + 1 until lines.size).firstOrNull { val t = lines[it].trim(); t.length >= ticks.length && t.all { c -> c == ticks[0] } } ?: lines.size
                val lang = info.trim().substringBefore(' ').lowercase()
                if (lang in computed) add(note("[$lang block: open in Obsidian to see it]"))
                else for (k in i + 1 until end) add(Row(Kind.CODE, lines[k].replace("\t", "    ")))
                i = end + 1
                continue
            }

            if (quoted.matches(line)) {
                val inner = ArrayList<String>()
                while (i < lines.size) inner += quoted.matchEntire(lines[i++])?.groupValues?.get(1) ?: run { i--; null } ?: break
                val title = callout.matchEntire(inner[0].trim())
                val shown = ArrayList<Row>()
                if (title != null) {
                    val (type, text) = title.destructured
                    val (plain, bits) = inline(text.ifBlank { type.replaceFirstChar { it.uppercase() } })
                    shown += Row(Kind.TEXT, plain, bits + Bit(0, plain.length, Look.BOLD))
                    inner.removeAt(0)
                }
                shown += rows(inner, hideDone)
                shown.forEach { add(it.copy(quote = it.quote + 1)) }
                depths.clear()
                continue
            }

            val head = heading.matchEntire(line)
            if (head != null) {
                val (plain, bits) = inline(head.groupValues[2])
                add(Row(Kind.HEADING, plain, bits, level = head.groupValues[1].length))
                depths.clear(); i++; continue
            }

            if (rule.matches(line)) { add(Row(Kind.RULE)); depths.clear(); i++; continue }

            val box = task.matchEntire(line)
            if (box != null) {
                val state = box.groupValues[2]
                val done = state == "x" || state == "X" || state == "-"
                val level = depth(indent)
                if (done && hideDone) { hidden = indent; i++; continue }
                val (plain, bits) = inline(box.groupValues[3])
                add(Row(Kind.TASK, plain, bits, level, done)); i++; continue
            }

            val dot = bullet.matchEntire(line)
            if (dot != null) {
                val (plain, bits) = inline(dot.groupValues[2])
                add(Row(Kind.BULLET, plain, bits, depth(indent))); i++; continue
            }

            val num = number.matchEntire(line)
            if (num != null) {
                val (plain, bits) = inline(num.groupValues[3])
                add(Row(Kind.NUMBER, plain, bits, depth(indent), mark = num.groupValues[2] + ".")); i++; continue
            }

            if ('|' in line && i + 1 < lines.size && '-' in lines[i + 1] && ('|' in lines[i + 1]) && separator.matches(lines[i + 1])) {
                val (plain, bits) = cells(line)
                add(Row(Kind.TABLE, plain, bits + Bit(0, plain.length, Look.BOLD)))
                i += 2
                while (i < lines.size && '|' in lines[i] && lines[i].isNotBlank()) { val (p, b) = cells(lines[i++]); add(Row(Kind.TABLE, p, b)) }
                depths.clear(); continue
            }

            val inList = depths.isNotEmpty() && indent > 0
            if (!inList) {
                depths.clear()
                val under = lines.getOrNull(i + 1)?.let { underline.matchEntire(it) }
                if (under != null) {
                    val (plain, bits) = inline(line.trim())
                    add(Row(Kind.HEADING, plain, bits, level = if (under.groupValues[1][0] == '=') 1 else 2))
                    i += 2; continue
                }
            }
            val (plain, bits) = inline(line.trim())
            if (plain.isNotEmpty()) add(Row(Kind.TEXT, plain, bits, level = if (inList) depths.size else 0))
            i++
        }
        while (out.lastOrNull()?.kind == Kind.GAP) out.removeAt(out.lastIndex)
        return out
    }

    private fun note(text: String) = Row(Kind.TEXT, text, listOf(Bit(0, text.length, Look.ITALIC)))

    private fun width(line: String): Int {
        var n = 0
        for (c in line) when (c) { ' ' -> n++; '\t' -> n += 4 - n % 4; else -> return n }
        return n
    }

    private fun cells(line: String): Pair<String, List<Bit>> {
        val parts = ArrayList<String>()
        val part = StringBuilder()
        var i = 0
        var links = 0
        val body = line.trim().removePrefix("|").let { if (it.endsWith("|") && !it.endsWith("\\|")) it.dropLast(1) else it }
        while (i < body.length) {
            if (body.startsWith("\\|", i)) { part.append('|'); i += 2; continue }
            if (body.startsWith("[[", i)) links++
            if (body.startsWith("]]", i)) links--
            if (body[i] == '|' && links <= 0) { parts += part.toString(); part.clear() } else part.append(body[i])
            i++
        }
        parts += part.toString()
        val text = StringBuilder()
        val bits = ArrayList<Bit>()
        parts.map { it.trim() }.forEachIndexed { k, cell ->
            if (k > 0) text.append("  ·  ")
            write(cell, text, bits)
        }
        return text.toString() to bits
    }

    /** Reads the styling inside one line. */
    fun inline(source: String): Pair<String, List<Bit>> {
        val text = StringBuilder()
        val bits = ArrayList<Bit>()
        write(blockId.replace(source, "").trim(), text, bits)
        return text.toString() to bits
    }

    private val tags = Regex("^</?(?:u|b|i|em|strong|kbd|sub|sup|span|mark|small|font|div|p|center|details|summary|a|img|s|del|ins)(?:\\s[^<>]*)?/?>", RegexOption.IGNORE_CASE)
    private val lineBreak = Regex("^<br\\s*/?>", RegexOption.IGNORE_CASE)
    private val entities = mapOf("&amp;" to "&", "&lt;" to "<", "&gt;" to ">", "&quot;" to "\"", "&nbsp;" to "\u00A0", "&#39;" to "'", "&apos;" to "'", "&mdash;" to "—", "&ndash;" to "–", "&hellip;" to "…")
    private val hashtag = Regex("^#[\\p{L}\\p{N}_/-]*[\\p{L}_/-][\\p{L}\\p{N}_/-]*")
    private val url = Regex("^https?://[^\\s<>\\])]+")
    private val pictures = setOf("png", "jpg", "jpeg", "gif", "webp", "svg", "bmp", "avif")

    private fun write(s: String, text: StringBuilder, bits: MutableList<Bit>) {
        fun styled(from: Int, vararg looks: Look) { if (text.length > from) looks.forEach { bits += Bit(from, text.length, it) } }
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length && !s[i + 1].isLetterOrDigit() && !s[i + 1].isWhitespace()) { text.append(s[i + 1]); i += 2; continue }

            if (c == '`') {
                val n = run(s, i)
                val end = closing(s, i + n, n)
                if (end >= 0) {
                    val from = text.length
                    val code = s.substring(i + n, end)
                    text.append(if (code.length > 2 && code.startsWith(' ') && code.endsWith(' ')) code.substring(1, code.length - 1) else code)
                    styled(from, Look.CODE)
                    i = end + n
                } else { text.append(s, i, i + n); i += n }
                continue
            }

            if (s.startsWith("[[", i) || s.startsWith("![[", i)) {
                val at = if (c == '!') i + 3 else i + 2
                val end = s.indexOf("]]", at)
                if (end > at) {
                    val target = s.substring(at, end)
                    val from = text.length
                    if (c == '!') {
                        val name = target.substringBefore('|')
                        text.append(if (name.substringAfterLast('.', "").lowercase() in pictures) "[Image: $name]" else "[Embedded: $name]")
                        styled(from, Look.ITALIC)
                    } else {
                        val alias = target.substringAfter('|', "")
                        text.append(alias.ifBlank { target.substringBefore('|').trimStart('#').replace("#", " > ") })
                        styled(from, Look.LINK)
                    }
                    i = end + 2; continue
                }
            }

            if (c == '[' || (c == '!' && i + 1 < s.length && s[i + 1] == '[')) {
                val open = if (c == '!') i + 1 else i
                val shut = matching(s, open, '[', ']')
                if (shut > 0 && s.startsWith("[^", open) && c == '[') { i = shut + 1; if (i < s.length && s[i] == ':') { text.append(s, open + 2, shut); } ; continue }
                if (shut > 0 && shut + 1 < s.length && s[shut + 1] == '(') {
                    val end = matching(s, shut + 1, '(', ')')
                    if (end > 0) {
                        val from = text.length
                        if (c == '!') {
                            text.append("[Image" + s.substring(open + 1, shut).substringBefore('|').let { if (it.isBlank()) "" else ": $it" } + "]")
                            styled(from, Look.ITALIC)
                        } else { write(s.substring(open + 1, shut), text, bits); styled(from, Look.LINK) }
                        i = end + 1; continue
                    }
                }
            }

            if (c == '<') {
                val rest = s.substring(i)
                val br = lineBreak.find(rest)
                if (br != null) { text.append('\n'); i += br.value.length; continue }
                if (rest.startsWith("<http") && '>' in rest) {
                    val from = text.length
                    text.append(rest, 1, rest.indexOf('>')); styled(from, Look.LINK)
                    i += rest.indexOf('>') + 1; continue
                }
                val tag = tags.find(rest)
                if (tag != null) { i += tag.value.length; continue }
            }

            if (c == '&') {
                val e = entities.entries.firstOrNull { s.startsWith(it.key, i) }
                if (e != null) { text.append(e.value); i += e.key.length; continue }
            }

            if (c == '#' && (i == 0 || s[i - 1].isWhitespace())) {
                val tag = hashtag.find(s.substring(i))
                if (tag != null) { val from = text.length; text.append(tag.value); styled(from, Look.LINK); i += tag.value.length; continue }
            }

            if (c == 'h' && (i == 0 || !s[i - 1].isLetterOrDigit())) {
                val link = url.find(s.substring(i))
                if (link != null) { val from = text.length; text.append(link.value); styled(from, Look.LINK); i += link.value.length; continue }
            }

            if (s.startsWith("~~", i) || s.startsWith("==", i)) {
                val end = pair(s, i, s.substring(i, i + 2))
                if (end > 0) {
                    val from = text.length
                    write(s.substring(i + 2, end), text, bits)
                    styled(from, if (c == '~') Look.STRIKE else Look.MARK)
                    i = end + 2; continue
                }
            }

            if (c == '*' || c == '_') {
                val n = run(s, i)
                val wordBefore = c == '_' && i > 0 && s[i - 1].isLetterOrDigit()
                var used = 0
                if (!wordBefore) for (k in minOf(n, 3) downTo 1) {
                    val end = emphasis(s, i + k, c, k)
                    if (end > 0) {
                        val from = text.length
                        write(s.substring(i + k, end), text, bits)
                        if (k != 1) styled(from, Look.BOLD)
                        if (k != 2) styled(from, Look.ITALIC)
                        used = end + k; break
                    }
                }
                if (used > 0) i = used else { text.append(s, i, i + n); i += n }
                continue
            }

            text.append(c); i++
        }
    }

    private fun run(s: String, at: Int): Int { var n = at; while (n < s.length && s[n] == s[at]) n++; return n - at }

    /** Finds a run of exactly [n] backticks. */
    private fun closing(s: String, from: Int, n: Int): Int {
        var i = from
        while (i < s.length) { if (s[i] == '`') { val k = run(s, i); if (k == n) return i; i += k } else i++ }
        return -1
    }

    private fun matching(s: String, at: Int, open: Char, shut: Char): Int {
        var deep = 0
        var i = at
        while (i < s.length) {
            when (s[i]) { '\\' -> i++; open -> deep++; shut -> if (--deep == 0) return i }
            i++
        }
        return -1
    }

    private fun pair(s: String, at: Int, sign: String): Int {
        val from = at + sign.length
        if (from >= s.length || s[from].isWhitespace()) return -1
        val end = s.indexOf(sign, from + 1)
        return if (end > from && !s[end - 1].isWhitespace()) end else -1
    }

    private fun emphasis(s: String, from: Int, sign: Char, n: Int): Int {
        if (from >= s.length || s[from].isWhitespace()) return -1
        var i = from
        while (i < s.length) {
            when {
                s[i] == '\\' -> i += 2
                s[i] == '`' -> { val k = run(s, i); val end = closing(s, i + k, k); i = if (end >= 0) end + k else i + k }
                s[i] == sign -> {
                    val k = run(s, i)
                    val fits = if (n == 1) k == 1 || k == 3 else k >= n
                    val at = if (n == 1 && k == 3) i + 2 else if (n == 2 && k == 3) i + 1 else i
                    val word = sign == '_' && at + n < s.length && s[at + n].isLetterOrDigit()
                    if (fits && at > from && !s[i - 1].isWhitespace() && !word) return at
                    i += k
                }
                else -> i++
            }
        }
        return -1
    }
}
