package com.bdaniel.loyscan.ui

import com.bdaniel.loyscan.data.photos.LogoPicture
import kotlin.math.roundToInt

/**
 * How a logo's plain background is cut away (#252), or `null` when there is none to cut: the picture is all clear, or
 * more than half of its box edge already is (a logo on transparency). The box is the one around its non-clear pixels,
 * so the clear bars of a logo framed zoomed out are skipped and the white box inside them is cut. The background colour
 * is the most common colour along the box edge among its opaque pixels (any non-clear one when none is opaque), even
 * when no colour has a majority. Each pixel's CIE76 distance from it is worked out here, once, so [BackgroundCut.at]
 * only thresholds and fills as the tolerance moves.
 */
fun backgroundCut(picture: LogoPicture): BackgroundCut? {
    val width = picture.width
    val pixels = picture.pixels
    var left = width
    var top = picture.height
    var right = -1
    var bottom = -1
    pixels.forEachIndexed { i, pixel ->
        if (pixel ushr 24 != 0) {
            val x = i % width
            val y = i / width
            if (x < left) left = x
            if (x > right) right = x
            if (y < top) top = y
            if (y > bottom) bottom = y
        }
    }
    if (right < 0) return null
    val edge = boxEdge(width, left, top, right, bottom)
    val clear = edge.count { pixels[it] ushr 24 == 0 }
    if (clear * 2 > edge.size) return null
    val opaque = edge.filter { pixels[it] ushr 24 == 0xFF }
    val voters = opaque.ifEmpty { edge.filter { pixels[it] ushr 24 != 0 } }
    val background = voters.groupingBy { pixels[it] and RGB }.eachCount().maxBy { it.value }.key
    val backgroundLab = lab(background)
    // Logos have few colours; a photo crop has many, but at most 512 × 512.
    val distances = HashMap<Int, Double>()
    val distance = DoubleArray(pixels.size) { i ->
        distances.getOrPut(pixels[i] and RGB) { distance(lab(pixels[i]), backgroundLab) }
    }
    return BackgroundCut(picture, background, distance, edge)
}

/**
 * A logo's background, found by [backgroundCut], ready to be cut at any tolerance. [at] makes a new picture; the one it
 * came from is not changed.
 */
class BackgroundCut internal constructor(
    private val picture: LogoPicture,
    /** The background's colour, `0xRRGGBB`. */
    val background: Int,
    private val distance: DoubleArray,
    private val edge: IntArray,
) {
    /**
     * The logo with its background cut at [tolerance], a CIE76 ΔE: every pixel within it of the background colour and
     * connected to the box edge through such pixels or clear ones (a flood fill, so a white letter inside the logo stays)
     * turns clear. A pixel next to that region, within [tolerance] + [RAMP], keeps part of its opacity, growing linearly
     * with its distance, and its colour has the background's share taken out (un-mixed), so no pale fringe stays on a
     * dark tile. The other pixels are kept as they are.
     */
    fun at(tolerance: Double): LogoPicture {
        val width = picture.width
        val height = picture.height
        val pixels = picture.pixels
        fun passable(i: Int) = pixels[i] ushr 24 == 0 || distance[i] <= tolerance
        val reached = BooleanArray(pixels.size)
        val queue = IntArray(pixels.size)
        var tail = 0
        for (i in edge) if (!reached[i] && passable(i)) { reached[i] = true; queue[tail++] = i }
        var head = 0
        while (head < tail) {
            forEachNeighbour(queue[head++], width, height) { n ->
                if (!reached[n] && passable(n)) { reached[n] = true; queue[tail++] = n }
            }
        }
        val out = pixels.copyOf()
        for (k in 0 until tail) {
            val i = queue[k]
            out[i] = 0
            forEachNeighbour(i, width, height) { n ->
                if (!reached[n] && out[n] == pixels[n]) out[n] = ramped(pixels[n], distance[n], tolerance)
            }
        }
        return LogoPicture(width, height, out)
    }

    /** [pixel], [distance] from the background, as it shows next to the cut at [tolerance]: as it is beyond the ramp. */
    private fun ramped(pixel: Int, distance: Double, tolerance: Double): Int {
        if (pixel ushr 24 == 0 || distance >= tolerance + RAMP) return pixel
        val share = (distance - tolerance) / RAMP
        val alpha = ((pixel ushr 24) * share).roundToInt()
        if (alpha == 0) return 0
        // The pixel taken as share × logo + (1 − share) × background: the logo's colour solved for.
        fun channel(shift: Int): Int {
            val c = pixel shr shift and 0xFF
            val b = background shr shift and 0xFF
            return ((c - (1 - share) * b) / share).roundToInt().coerceIn(0, 255)
        }
        return (alpha shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    /** Calls [action] with each of pixel [i]'s four neighbours inside the picture; inline, so nothing is allocated per pixel. */
    private inline fun forEachNeighbour(i: Int, width: Int, height: Int, action: (Int) -> Unit) {
        val x = i % width
        val y = i / width
        if (x > 0) action(i - 1)
        if (x < width - 1) action(i + 1)
        if (y > 0) action(i - width)
        if (y < height - 1) action(i + width)
    }
}

/** How far past the tolerance, in ΔE, a pixel next to the cut keeps part of its opacity: the cut's soft edge. */
const val RAMP = 10.0

private const val RGB = 0xFFFFFF

/** The indices of the pixels along the box from ([left], [top]) to ([right], [bottom]), each once. */
private fun boxEdge(width: Int, left: Int, top: Int, right: Int, bottom: Int): IntArray {
    val edge = LinkedHashSet<Int>()
    for (x in left..right) { edge += top * width + x; edge += bottom * width + x }
    for (y in top..bottom) { edge += y * width + left; edge += y * width + right }
    return edge.toIntArray()
}
