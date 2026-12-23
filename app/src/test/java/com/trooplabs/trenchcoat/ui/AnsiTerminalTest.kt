package com.trooplabs.trenchcoat.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** The Console shows what the shell writes. */
class AnsiTerminalTest {
    private var shown = listOf<String>()

    private fun terminal(columns: Int = 120, maxLines: Int = 5000) =
        AnsiTerminal(maxLines, columns).apply { setSink { shown = it } }

    private fun AnsiTerminal.feed(text: String) = text.toByteArray().let { feed(it, it.size) }

    @Test
    fun linesFromATerminalEndInCrLfAndKeepTheirText() {
        terminal().feed("one\r\ntwo\r\n")
        assertEquals(listOf("one", "two"), shown)
    }

    @Test
    fun thePromptIsShownThoughItsLineHasNotEnded() {
        val t = terminal()
        // What bash sends: bracketed paste on, the window's title, the prompt.
        t.feed("\u001B[?2004h\u001B]0;root@localhost: ~\u0007root@localhost:~# ")
        assertEquals(listOf("root@localhost:~# "), shown)
        t.feed("echo hi\r\n\u001B[?2004l\rhi\r\n")
        assertEquals(listOf("root@localhost:~# echo hi", "hi"), shown)
    }

    @Test
    fun progressIsWrittenOverTheSameLine() {
        val t = terminal()
        t.feed("Reading... 5%\rReading... 100%\r\n")
        assertEquals(listOf("Reading... 100%"), shown)
        // Shorter than what it replaces: the rest goes when it is erased.
        t.feed("a long line\rshort\u001B[K\r\n")
        assertEquals("short", shown.last())
    }

    @Test
    fun coloursAndCharacterSetsLeaveNothingBehind() {
        terminal().feed("\u001B[01;34mbin\u001B[0m \u001B(B\u001B[1;32mok\u001B[m\r\n")
        assertEquals(listOf("bin ok"), shown)
    }

    @Test
    fun aReadMayEndAnywhere() {
        val bytes = "\u001B[01;34mGrüße 你好 👋\u001B[0m\r\n\u001B]0;title\u001B\\done\r\n".toByteArray()
        for (cut in 1 until bytes.size) {
            val t = terminal()
            t.feed(bytes.copyOfRange(0, cut), cut)
            t.feed(bytes.copyOfRange(cut, bytes.size), bytes.size - cut)
            assertEquals("cut at $cut", listOf("Grüße 你好 👋", "done"), shown)
        }
    }

    @Test
    fun aLongCommandGoesOnToTheNextLine() {
        // Readline fills the line, then writes a space and goes back to
        // the start of the next one.
        terminal(columns = 10).feed("0123456789 \rabc\r\n")
        assertEquals(listOf("0123456789", "abc"), shown)
    }

    @Test
    fun backspaceAndClear() {
        val t = terminal()
        t.feed("lsx\b\u001B[K -l")
        assertEquals(listOf("ls -l"), shown)
        t.feed("\r\nout\r\n\u001B[H\u001B[2J# ")
        assertEquals(listOf("# "), shown)
    }

    @Test
    fun anotherShellStartsOnItsOwnLine() {
        val t = terminal()
        t.feed("# ")
        t.startOnNewLine()
        t.feed("# ")
        assertEquals(listOf("# ", "# "), shown)
        t.feed("\r\n")
        t.startOnNewLine()
        t.feed("# ")
        assertEquals("no empty line in between", listOf("# ", "# ", "# "), shown)
    }

    @Test
    fun theOldestLinesGo() {
        val t = terminal(maxLines = 3)
        (1..5).forEach { t.feed("$it\r\n") }
        assertEquals(listOf("3", "4", "5"), shown)
    }
}
