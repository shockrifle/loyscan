package app.bdaniel.loyscan.testing

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.robolectric.shadows.ShadowLooper

/**
 * The timeout every `waitUntil*` in the tests passes: their 1 s default timed out on a slow CI runner (#56).
 * `WaitTimeoutsTest` fails on a wait that doesn't pass it (#59).
 */
const val WAIT_TIMEOUT_MS = 10_000L

/**
 * Taps the store picker's row [name] once it is there. The picker shows its title before its rows have loaded, so a tap
 * straight after waiting for the title can find no node (#217).
 */
fun ComposeTestRule.pickStore(name: String) {
    waitUntil(WAIT_TIMEOUT_MS) { onAllNodes(hasText(name)).fetchSemanticsNodes().isNotEmpty() }
    onNodeWithText(name).performClick()
}

/**
 * The pixel [read] picks from a capture of [node], once it is [expected], or the last one read when [WAIT_TIMEOUT_MS]
 * runs out: assert it is [expected], so a wrong drawing fails naming the colour it found. A pixel test waits for the
 * pixel itself, not for the image loader's memory cache: Coil fills the cache on its own thread before the result
 * reaches the main looper, so a capture straight after that wait could still read the background (#330). Each try
 * idles the main looper, where the result arrives. A [node] not there yet, such as a logo on a screen still loading its
 * card, is waited for too.
 */
fun ComposeTestRule.pixelOnceDrawn(node: SemanticsMatcher, expected: Color, read: (PixelMap) -> Color): Color {
    var last: Color? = null
    try {
        waitUntil(WAIT_TIMEOUT_MS) {
            ShadowLooper.idleMainLooper()
            onAllNodes(node, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() && run {
                last = read(onNode(node, useUnmergedTree = true).captureToImage().toPixelMap())
                last == expected
            }
        }
    } catch (_: ComposeTimeoutException) {
        // The caller's assertion reports the colour found.
    }
    return checkNotNull(last) { "No node matched ${node.description} within $WAIT_TIMEOUT_MS ms" }
}

/**
 * The lines of [source], a Kotlin file, with a `waitUntil*` call that doesn't pass [WAIT_TIMEOUT_MS] in its arguments,
 * and so waits on the 1 s default. Comments, strings and imports are skipped.
 */
fun waitsOnTheDefaultTimeout(source: String): List<Int> {
    val code = blankCommentsAndStrings(source).lines()
        .joinToString("\n") { if (it.trimStart().startsWith("import ")) " ".repeat(it.length) else it }
    return WAIT_CALL.findAll(code).filterNot { call ->
        val open = call.range.last + 1
        code[open] == '(' && WAIT_TIMEOUT_NAME in code.substring(open, closingParen(code, open))
    }.map { call -> code.substring(0, call.range.first).count { it == '\n' } + 1 }.toList()
}

/** A call to `waitUntil` or one of its siblings, up to its `(` or trailing `{`; a `fun` declaring one isn't a call. */
private val WAIT_CALL = Regex("""(?<!fun )\bwaitUntil\w*\s*(?=[({])""")
private const val WAIT_TIMEOUT_NAME = "WAIT_TIMEOUT_MS"

/** The index of the `)` closing the `(` at [open], or the end of [code]. */
private fun closingParen(code: String, open: Int): Int {
    var depth = 0
    for (i in open until code.length) {
        when (code[i]) {
            '(' -> depth++
            ')' -> if (--depth == 0) return i
        }
    }
    return code.length
}
