package com.littlecrabby.notifier

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MdTest {
    private fun show(source: String, hideDone: Boolean = false) = Md.parse(source, hideDone).joinToString("\n") { r ->
        val head = when (r.kind) {
            Kind.HEADING -> "H${r.level}"; Kind.TEXT -> "P${r.level}"; Kind.BULLET -> "B${r.level}"; Kind.NUMBER -> "N${r.level}[${r.mark}]"
            Kind.TASK -> "T${r.level}${if (r.done) "x" else "o"}"; Kind.CODE -> "C"; Kind.RULE -> "R"; Kind.TABLE -> "TB"; Kind.GAP -> "."
        }
        ">".repeat(r.quote) + head + (if (r.text.isEmpty()) "" else " ${r.text}") + r.bits.joinToString("") { " {${r.text.substring(it.from, it.to)}:${it.look}}" }
    }

    private fun check(source: String, vararg lines: String) = assertEquals(lines.joinToString("\n"), show(source))
    private fun line(source: String, text: String, vararg bits: String) {
        val (plain, found) = Md.inline(source)
        assertEquals(text, plain)
        assertEquals(bits.toList().sorted(), found.map { "${plain.substring(it.from, it.to)}:${it.look}" }.sorted())
    }

    @Test fun todoList() = check(
        "---\ntags: [todo]\n---\n# To-do\n\n## Today\n- [ ] Finish lab report\n- [x] Reply to Mei\n\t- [ ] Attach **notes**\n- [ ] Pick up parcel\n\n## This week\n* [ ] Book dentist\n",
        "H1 To-do", "H2 Today", "T0o Finish lab report", "T0x Reply to Mei", "T1o Attach notes {notes:BOLD}", "T0o Pick up parcel", ".", "H2 This week", "T0o Book dentist",
    )

    @Test fun hidingDoneTasksHidesWhatIsUnderThem() = assertEquals(
        "T0o a\nT0o c",
        show("- [ ] a\n- [x] b\n    - [ ] child\n    more\n- [ ] c\n- [X] d\n- [-] e", hideDone = true),
    )

    @Test fun nestedLists() = check(
        "- a\n  - b\n    - c\n  - d\n- e\n1. one\n   1. sub\n2) two",
        "B0 a", "B1 b", "B2 c", "B1 d", "B0 e", "N0[1.] one", "N1[1.] sub", "N0[2.] two",
    )

    @Test fun tabsAndContinuationLines() = check("- a\n\t- b\n\t  more\nplain", "B0 a", "B1 b", "P2 more", "P0 plain")

    @Test fun otherTaskStates() = check("- [/] half\n- [-] cancelled\n+ [ ]\n- [] not a task", "T0o half", "T0x cancelled", "T0o", "B0 [] not a task")

    @Test fun headingsAndRules() = check(
        "# One #\n###### Six\n####### Seven\n#tag not heading\n\nTitle\n===\nSub\n---\n\n---\n* * *\ntext",
        "H1 One", "H6 Six", "P0 ####### Seven", "P0 #tag not heading {#tag:LINK}", ".", "H1 Title", "H2 Sub", "R", "R", "P0 text",
    )

    @Test fun codeBlocks() = check(
        "```kotlin\nval a = 1\n\t# not a heading\n```\n~~~\n- [ ] raw\n~~~\n```dataview\nLIST FROM #x\n```\n```\nnever closed",
        "C val a = 1", "C     # not a heading", "C - [ ] raw", "P0 [dataview block: open in Obsidian to see it] {[dataview block: open in Obsidian to see it]:ITALIC}", "C never closed",
    )

    @Test fun quotesAndCallouts() = check(
        "> quoted\n> - [ ] task\n\n> [!warning] Careful\n> body\n\n> [!tip]-\n>> deeper",
        ">P0 quoted", ">T0o task", ".", ">P0 Careful {Careful:BOLD}", ">P0 body", ".", ">P0 Tip {Tip:BOLD}", ">>P0 deeper",
    )

    @Test fun tables() = check(
        "| Day | Task |\n|:--|--:|\n| Mon | [[Note\\|gym]] |\n| Tue | a \\| b |\n\nafter",
        "TB Day  ·  Task {Day  ·  Task:BOLD}", "TB Mon  ·  gym {gym:LINK}", "TB Tue  ·  a | b", ".", "P0 after",
    )

    @Test fun commentsAndBlankLines() = check("a\n\n\n\nb %%hidden%%\n%%\nlong\ncomment\n%%\n<!-- x -->\nc", "P0 a", ".", "P0 b", ".", "P0 c")

    @Test fun emptyAndOddFiles() {
        check("", *arrayOf())
        assertEquals("", show("\n\n\n"))
        assertEquals("P0 a\nP0 b", show("\uFEFFa\r\nb\r"))
        assertEquals("R\nP0 only", show("---\nonly"))
        assertEquals("", show("---\na: 1\n---"))
    }

    @Test fun emphasis() {
        line("a **b** *c* ***d*** _e_ __f__", "a b c d e f", "b:BOLD", "c:ITALIC", "d:BOLD", "d:ITALIC", "e:ITALIC", "f:BOLD")
        line("**bold with *italic* inside**", "bold with italic inside", "bold with italic inside:BOLD", "italic:ITALIC")
        line("snake_case_name and 2 * 3 * 4", "snake_case_name and 2 * 3 * 4")
        line("**open and *also", "**open and *also")
        line("~~gone~~ ==kept== ~one~", "gone kept ~one~", "gone:STRIKE", "kept:MARK")
        line("\\*not\\* \\[x\\] C:\\dir", "*not* [x] C:\\dir")
    }

    @Test fun codeSpans() {
        line("run `a **b**` and ``c ` d``", "run a **b** and c ` d", "a **b**:CODE", "c ` d:CODE")
        line("a ` lonely", "a ` lonely")
    }

    @Test fun links() {
        line("[site](https://a.b/c_(d)) end", "site end", "site:LINK")
        line("[**b**](x)", "b", "b:BOLD", "b:LINK")
        line("see https://a.b/c?d=1, ok", "see https://a.b/c?d=1, ok", "https://a.b/c?d=1,:LINK")
        line("[[Page]] [[Dir/Page#Part|name]] [[P#H]]", "Page name P > H", "Page:LINK", "name:LINK", "P > H:LINK")
        line("![[a.png|100]] ![[Note]] ![alt](b.jpg)", "[Image: a.png] [Embedded: Note] [Image: alt]", "[Image: a.png]:ITALIC", "[Embedded: Note]:ITALIC", "[Image: alt]:ITALIC")
        line("[x] and [y]", "[x] and [y]")
        line("fact[^1] here", "fact here")
        line("<https://a.b>", "https://a.b", "https://a.b:LINK")
    }

    @Test fun tagsHtmlAndIds() {
        line("#work/now 5 #1 a#b", "#work/now 5 #1 a#b", "#work/now:LINK")
        line("<u>a</u> b<br>c 1 < 2 &amp; 3", "a b\nc 1 < 2 & 3")
        line("Buy milk ^abc-12", "Buy milk")
        line("Pay rent 📅 2026-12-31 ⏫", "Pay rent 📅 2026-12-31 ⏫")
    }

    @Test fun neverCrashesOnRandomText() {
        val parts = listOf("*", "**", "_", "`", "``", "[", "]", "(", ")", "[[", "]]", "!", "|", "~~", "==", "#", "- [ ] ", "- ", "1. ", "> ", "\n", " ", "\t", "a", "Z9", "<", ">", "&amp;", "%%", "---", "```", "\\", "^x", "é", "📅")
        val random = java.util.Random(7)
        repeat(60_000) {
            val s = buildString { repeat(random.nextInt(24)) { append(parts[random.nextInt(parts.size)]) } }
            for (row in Md.parse(s, it % 2 == 0)) for (b in row.bits) assertTrue("$s -> $row", b.from in 0 until b.to && b.to <= row.text.length)
        }
    }
}
