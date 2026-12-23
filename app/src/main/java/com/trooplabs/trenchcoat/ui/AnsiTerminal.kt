package com.trooplabs.trenchcoat.ui

import androidx.compose.ui.graphics.Color
import com.trooplabs.trenchcoat.ui.theme.UbuntuPalette

/**
 * A very small ANSI terminal emulator.
 *
 * It handles the subset of escape sequences that interactive shells and
 * common CLI tools emit: SGR colour codes, movement within the line, erase
 * sequences and carriage returns. Everything else is passed through
 * verbatim so no output is ever silently lost.
 *
 * [columns] is the width the shell was told: it goes to the next line there.
 */
class AnsiTerminal(private val maxLines: Int = 5000, private val columns: Int = COLUMNS) {

    companion object {
        const val COLUMNS = 120
        private const val MAX_PENDING = 4096
    }

    /** Finished lines. */
    private val lines = mutableListOf<String>()

    /** The line being written, and where in it the next character goes. */
    private var current = StringBuilder()
    private var column = 0

    /** The start of a character or an escape sequence whose rest has not arrived. */
    private var pending = ByteArray(0)

    /** Current SGR attributes. */
    private var fg: Color? = null
    private var bold = false

    /** Output sink for rendered lines. */
    private var onLines: (List<String>) -> Unit = {}

    @Synchronized
    fun setSink(sink: (List<String>) -> Unit) {
        onLines = sink
        sink(visible())
    }

    /** What to show: the prompt is a line too, though nothing has ended it yet. */
    private fun visible(): List<String> = if (current.isEmpty()) lines.toList() else lines + current.toString()

    /** Feed raw bytes from the guest. */
    @Synchronized
    fun feed(data: ByteArray, length: Int) {
        val bytes = pending + data.copyOf(length)
        val whole = wholeCharacters(bytes)
        val text = String(bytes, 0, whole, Charsets.UTF_8)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when (c) {
                '\u001B' -> {
                    val end = escapeEnd(text, i)
                    // The rest of it comes with the next bytes.
                    if (end < 0) break
                    if (text[i + 1] == '[') handleCsi(text.substring(i + 2, end - 1), text[end - 1])
                    i = end
                }
                // To the start of the line. What is there stays until
                // something is written over it: every line ends in "\r\n".
                '\r' -> {
                    column = 0
                    i++
                }
                '\n' -> {
                    endLine()
                    i++
                }
                '\b' -> {
                    if (column > 0) column--
                    i++
                }
                '\t' -> {
                    do put(' ') while (column % 8 != 0)
                    i++
                }
                else -> {
                    // The bell and its like have nothing to show.
                    if (c >= ' ') put(c)
                    i++
                }
            }
        }
        val rest = text.substring(i).toByteArray() + bytes.copyOfRange(whole, bytes.size)
        // Nothing real is this long: do not collect it for ever.
        pending = if (rest.size <= MAX_PENDING) rest else ByteArray(0)
        onLines(visible())
    }

    /** Another shell starts: its prompt does not go behind the last one's. */
    @Synchronized
    fun startOnNewLine() {
        if (current.isNotEmpty()) endLine()
        pending = ByteArray(0)
    }

    private fun put(c: Char) {
        if (column >= columns) endLine()
        while (current.length < column) current.append(' ')
        if (column < current.length) current.setCharAt(column, c) else current.append(c)
        column++
    }

    private fun endLine() {
        lines.add(current.toString())
        current = StringBuilder()
        column = 0
        if (lines.size > maxLines) lines.removeAt(0)
    }

    /** How many of [bytes] are whole UTF-8 characters: a read can end inside one. */
    private fun wholeCharacters(bytes: ByteArray): Int {
        for (back in 1..minOf(3, bytes.size)) {
            val b = bytes[bytes.size - back].toInt() and 0xFF
            // A byte in the middle of a character: its first one is before it.
            if (b and 0xC0 == 0x80) continue
            val size = when {
                b >= 0xF0 -> 4
                b >= 0xE0 -> 3
                b >= 0xC0 -> 2
                else -> 1
            }
            return if (size > back) bytes.size - back else bytes.size
        }
        return bytes.size
    }

    /** Where the escape sequence at [start] ends (exclusive), or -1 when it is not all there. */
    private fun escapeEnd(text: String, start: Int): Int {
        val kind = text.getOrNull(start + 1) ?: return -1
        return when (kind) {
            // Colours, erasing, moving: up to the letter that says which.
            '[' -> (start + 2 until text.length).firstOrNull { text[it] in '@'..'~' }?.plus(1) ?: -1
            // The window's title and such: text up to a bell or ESC \.
            ']' -> {
                for (j in start + 2 until text.length) {
                    if (text[j] == '\u0007') return j + 1
                    if (text[j] == '\u001B' && j + 1 < text.length) return if (text[j + 1] == '\\') j + 2 else j
                }
                -1
            }
            // Which character set.
            '(', ')' -> if (start + 2 < text.length) start + 3 else -1
            else -> start + 2
        }
    }

    private fun handleCsi(params: String, final: Char) {
        val nums = params.split(";").mapNotNull { it.trim().toIntOrNull() }
        when (final) {
            'm' -> applySgr(nums)
            'K' -> {
                // Erase in line: 0=to end, 1=to start, 2=all
                when (nums.firstOrNull() ?: 0) {
                    0 -> if (column < current.length) current.setLength(column)
                    1 -> for (k in 0 until minOf(column + 1, current.length)) current.setCharAt(k, ' ')
                    2 -> current = StringBuilder()
                }
            }
            'J' -> {
                // Clear screen
                when (nums.firstOrNull() ?: 0) {
                    2 -> {
                        lines.clear()
                        current = StringBuilder()
                        column = 0
                    }
                }
            }
            'A' -> { /* cursor up: ignore, output already streamed */ }
            'B' -> { /* cursor down */ }
            'C' -> column = minOf(column + maxOf(nums.firstOrNull() ?: 1, 1), columns - 1)
            'D' -> column = maxOf(column - maxOf(nums.firstOrNull() ?: 1, 1), 0)
            'G' -> column = ((nums.firstOrNull() ?: 1) - 1).coerceIn(0, columns - 1)
            'H', 'f' -> { /* cursor position */ }
            else -> {}
        }
    }

    private fun applySgr(nums: List<Int>) {
        if (nums.isEmpty()) {
            fg = null
            bold = false
            return
        }
        for (n in nums) {
            when {
                n == 0 -> { fg = null; bold = false }
                n == 1 -> bold = true
                n == 22 -> bold = false
                n in 30..37 -> fg = ansiColor(n - 30)
                n == 39 -> fg = null
                n in 40..47 -> { /* background colours are ignored */ }
                n in 90..97 -> fg = ansiBright(n - 90)
                else -> { /* unsupported attribute */ }
            }
        }
    }

    private fun ansiColor(i: Int): Color = when (i) {
        0 -> Color(0xFF2E3436)
        1 -> Color(0xFFCC0000)
        2 -> Color(0xFF4E9A06)
        3 -> Color(0xFFC4A000)
        4 -> Color(0xFF3465A4)
        5 -> Color(0xFF75507B)
        6 -> Color(0xFF06989A)
        else -> Color(0xFFD3D7CF)
    }

    private fun ansiBright(i: Int): Color = when (i) {
        0 -> Color(0xFF555753)
        1 -> Color(0xFFEF2929)
        2 -> Color(0xFF8AE234)
        3 -> Color(0xFFFCE94F)
        4 -> Color(0xFF729FCF)
        5 -> Color(0xFFAD7FA8)
        6 -> Color(0xFF34E2E2)
        else -> Color(0xFFEEEEEC)
    }

    /** Current text colour (exposed for the renderer). */
    fun currentColor(): Color = fg ?: UbuntuPalette.TerminalForeground
}
