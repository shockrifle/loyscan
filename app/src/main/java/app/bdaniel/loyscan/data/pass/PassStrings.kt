package app.bdaniel.loyscan.data.pass

/**
 * A Wallet pass's `<lang>.lproj/pass.strings` (#22): Apple's `.strings` format, `"key" = "value";` entries with
 * `/* */` and `//` comments, in UTF-16 or UTF-8 by its byte-order mark (UTF-8 without one). Values may use the escapes
 * `\"`, `\\`, `\n`, `\r`, `\t` and `\U`/`\u` with four hex digits. An entry that breaks the format ends the file: the entries
 * before it are kept, as a pass's text then falls back to the text as written.
 */
fun parsePassStrings(bytes: ByteArray): Map<String, String> = StringsParser(decode(bytes)).entries()

private fun decode(bytes: ByteArray): String {
    fun at(i: Int) = bytes.getOrNull(i)?.toInt()?.and(0xFF)
    return when {
        at(0) == 0xFF && at(1) == 0xFE -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        at(0) == 0xFE && at(1) == 0xFF -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        at(0) == 0xEF && at(1) == 0xBB && at(2) == 0xBF -> String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        else -> bytes.decodeToString()
    }
}

private class StringsParser(private val text: String) {
    private var at = 0

    fun entries(): Map<String, String> {
        val entries = LinkedHashMap<String, String>()
        while (true) {
            skipSpaceAndComments()
            if (at >= text.length) return entries
            val key = quoted() ?: return entries
            if (!expect('=')) return entries
            val value = quoted() ?: return entries
            if (!expect(';')) return entries
            entries[key] = value
        }
    }

    private fun expect(char: Char): Boolean {
        skipSpaceAndComments()
        if (text.getOrNull(at) != char) return false
        at++
        return true
    }

    /** A quoted string with its escapes decoded, or `null` when there is none here or it isn't closed. */
    private fun quoted(): String? {
        skipSpaceAndComments()
        if (text.getOrNull(at) != '"') return null
        at++
        val value = StringBuilder()
        while (at < text.length) {
            when (val char = text[at++]) {
                '"' -> return value.toString()
                '\\' -> {
                    when (val escaped = text.getOrNull(at++) ?: return null) {
                        'n' -> value.append('\n')
                        't' -> value.append('\t')
                        'r' -> value.append('\r')
                        'U', 'u' -> {
                            val hex = text.substring(at, minOf(at + 4, text.length))
                            val code = hex.takeIf { it.length == 4 }?.toIntOrNull(16) ?: return null
                            value.append(code.toChar())
                            at += 4
                        }
                        else -> value.append(escaped) // \" and \\, and any other character as itself
                    }
                }
                else -> value.append(char)
            }
        }
        return null
    }

    private fun skipSpaceAndComments() {
        while (at < text.length) {
            when {
                text[at].isWhitespace() -> at++
                text.startsWith("//", at) -> at = text.indexOf('\n', at).let { if (it < 0) text.length else it + 1 }
                text.startsWith("/*", at) -> at = text.indexOf("*/", at + 2).let { if (it < 0) text.length else it + 2 }
                else -> return
            }
        }
    }
}
