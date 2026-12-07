package com.bdaniel.loyscan.data.photos

/**
 * A store logo's pixels (#252): [width] × [height] ARGB colours, row by row, not premultiplied. Compared by identity: a
 * picture is made once and not changed.
 */
class LogoPicture(val width: Int, val height: Int, val pixels: IntArray) {
    init {
        require(width > 0 && height > 0 && pixels.size == width * height) { "a $width × $height picture needs ${width * height} pixels, not ${pixels.size}" }
    }
}
