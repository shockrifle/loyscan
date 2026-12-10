package com.bdaniel.loyscan.ui.barcode

import com.bdaniel.loyscan.domain.BarcodeFormat
import com.bdaniel.loyscan.domain.Gs1
import com.bdaniel.loyscan.domain.cardnumber.CheckDigitAlgorithm
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import com.google.zxing.WriterException
import com.google.zxing.common.BitMatrix
import com.google.zxing.oned.UPCEReader
import com.google.zxing.BarcodeFormat as ZxingFormat

/** A barcode ready to draw: a grid of dark (`true`) and light modules, quiet zone included. */
class EncodedBarcode(
    /** The format actually encoded, which differs from the card's when it had to fall back. */
    val format: BarcodeFormat,
    /**
     * The content encoded, with the check digit ZXing's EAN and UPC writers add to a number one digit short (#54). How a
     * symbology writes it is not part of it: the GS1 mark (a leading FNC1, a GS1 QR code's `%%`), Codabar's start and
     * stop characters, Code 39's two-character pairs for letters outside its basic set.
     */
    val content: String,
    private val matrix: BitMatrix,
    /** Light modules added on each side. ZXing is asked for none, since its own are too narrow or missing. */
    private val margin: Int = quietZoneModules(format),
) {
    val width: Int get() = matrix.width + 2 * margin
    val height: Int get() = if (isLinear) matrix.height else matrix.height + 2 * margin

    /** A one-row (1D) barcode, to be stretched to any height; otherwise modules are square. */
    val isLinear: Boolean get() = format !in TWO_DIMENSIONAL

    /**
     * A matrix code: QR, Data Matrix or Aztec, GS1 ones included, of the format drawn. The card screen caps its width
     * (#212). Usually square, but ZXing can pick a rectangular Data Matrix (up to 3:1); PDF417, a stacked code, isn't
     * one.
     */
    val isMatrixCode: Boolean get() = !isLinear && format != BarcodeFormat.PDF_417

    operator fun get(x: Int, y: Int): Boolean {
        val mx = x - margin
        val my = if (isLinear) y else y - margin
        return mx in 0 until matrix.width && my in 0 until matrix.height && matrix[mx, my]
    }

    private companion object {
        val TWO_DIMENSIONAL = setOf(
            BarcodeFormat.AZTEC, BarcodeFormat.DATA_MATRIX, BarcodeFormat.GS1_DATA_MATRIX, BarcodeFormat.PDF_417,
            BarcodeFormat.QR_CODE, BarcodeFormat.GS1_QR_CODE,
        )

        /**
         * Each symbology's minimum quiet zone, a little more where the spec allows one module. 1D: 11 covers
         * EAN-13's left side (the largest), Code 128 and ITF need 10, UPC 9. ZXing at size 0 gives 1D codes 4-5 a
         * side and Aztec and Data Matrix none, and the screen's padding alone is less than a module of a 2D code
         * drawn at full width.
         */
        fun quietZoneModules(format: BarcodeFormat): Int = when (format) {
            BarcodeFormat.QR_CODE, BarcodeFormat.GS1_QR_CODE -> 4
            BarcodeFormat.AZTEC, BarcodeFormat.DATA_MATRIX, BarcodeFormat.GS1_DATA_MATRIX, BarcodeFormat.PDF_417 -> 2
            else -> 11
        }
    }
}

/** Turns barcode content into modules with ZXing core. Pure JVM code, no Android. */
object BarcodeEncoder {

    /**
     * The widest 1D barcode drawn, in modules, quiet zones included: one whole pixel a module on the card screen of a
     * small phone, 296dp wide (360dp less the card's and the white surface's 16dp padding) at 2× density (#285).
     * Wider, its modules would be thinner than a pixel and no scanner could read it, so the format counts as one that
     * can't hold the content and the next one in the chain is tried. 2D codes need no limit: QR version 40 is 185
     * modules wide, inside the card screen's 160dp cap at 2×.
     */
    const val MAX_LINEAR_MODULES = 592

    /**
     * Encodes [content] in [format]; if that format can't hold it (no ZXing writer, as for DataBar, or content the
     * format rejects), in CODE_128, then in QR. GS1 data on a GS1 card falls back to GS1-128, then GS1 QR, so it keeps
     * its GS1 mark (#45). Other content, e.g. a number typed for a DataBar store, gets no FNC1: a GS1 till would
     * reject it.
     * A 1D barcode wider than [MAX_LINEAR_MODULES] counts as one the format can't hold (#285).
     * `null` for empty content, or content too long for every format in the chain: QR holds at most 2953 bytes or 7089
     * digits, and the 1D formats are capped by width (#36, #285).
     */
    fun encode(content: String, format: BarcodeFormat): EncodedBarcode? {
        if (content.isEmpty()) return null
        val fallbacks = if (format.isGs1 && Gs1.humanReadable(content) != null) GS1_FALLBACKS else FALLBACKS
        return (listOf(format) + fallbacks).distinct().firstNotNullOfOrNull { tryEncode(content, it) }
    }

    /**
     * Whether [content] is drawn in [format] exactly as it is: no fallback, and no check digit added. ZXing's EAN and UPC
     * writers accept the number without its check digit and compute one, so a typed number one digit short would be
     * drawn as a different, valid-looking number (#47 review).
     */
    fun holdsAsIs(content: String, format: BarcodeFormat): Boolean =
        encode(content, format)?.let { it.format == format && it.content == content } == true

    /**
     * Whether [format] itself holds [content], but in a 1D barcode wider than [MAX_LINEAR_MODULES], so [encode] falls
     * back: the card form says the number is too long, not that it isn't valid (#285).
     */
    fun tooWideToRead(content: String, format: BarcodeFormat): Boolean =
        content.isNotEmpty() && encodeIn(content, format)?.isTooWide() == true

    /**
     * [this], which ZXing encoded in [format], with the check digit ZXing's EAN and UPC writers add to a number one digit
     * short. They compute it as GTIN does, over the UPC-A expansion for UPC-E (ZXing's `UPCEWriter`).
     */
    private fun String.completedFor(format: BarcodeFormat): String {
        if (FULL_LENGTH[format] != length + 1) return this
        val payload = if (format == BarcodeFormat.UPC_E) UPCEReader.convertUPCEtoUPCA(this) else this
        return this + CheckDigitAlgorithm.GTIN_MOD10.compute(payload)
    }

    /** The length with the check digit, for the formats whose ZXing writer also takes one digit fewer. */
    private val FULL_LENGTH = mapOf(
        BarcodeFormat.EAN_8 to 8,
        BarcodeFormat.EAN_13 to 13,
        BarcodeFormat.UPC_A to 12,
        BarcodeFormat.UPC_E to 8,
    )

    private val FALLBACKS = listOf(BarcodeFormat.CODE_128, BarcodeFormat.QR_CODE)
    private val GS1_FALLBACKS = listOf(BarcodeFormat.GS1_128, BarcodeFormat.GS1_QR_CODE)

    private fun tryEncode(content: String, format: BarcodeFormat): EncodedBarcode? =
        encodeIn(content, format)?.takeUnless { it.isTooWide() }

    private fun EncodedBarcode.isTooWide(): Boolean = isLinear && width > MAX_LINEAR_MODULES

    /** [content] in [format] itself, whatever its width; `null` when ZXing can't write it in that format. */
    private fun encodeIn(content: String, format: BarcodeFormat): EncodedBarcode? {
        val zxingFormat = format.toZxing() ?: return null
        if (zxingFormat == ZxingFormat.CODE_128 && content.any { it in CODE_128_ESCAPES }) return null
        return try {
            // Size 0: the smallest matrix, one pixel per module (and one row for 1D); the screen scales it.
            val matrix = MultiFormatWriter()
                .encode(content.withFnc1For(format).asBytesFor(zxingFormat), zxingFormat, 0, 0, hintsFor(format))
            EncodedBarcode(format, content.completedFor(format), matrix)
        } catch (e: WriterException) {
            null
        } catch (e: IllegalArgumentException) {
            // ZXing's 1D writers reject content they can't hold (wrong length, bad check digit, bad character).
            null
        }
    }

    /**
     * Never a charset hint: with one ZXing writes an ECI segment, which a card's own barcode doesn't have and a till
     * may pass on as a prefix ("\000026") or reject (#214). Text ISO-8859-1 can't hold goes in as bytes instead
     * ([asBytesFor]).
     */
    private fun hintsFor(format: BarcodeFormat): Map<EncodeHintType, Any> = NO_MARGIN.plus(gs1HintsFor(format))

    /**
     * For a 2D code, text ISO-8859-1 (ZXing's default) can't hold becomes its UTF-8 bytes, one character per byte, so
     * ZXing writes those bytes in byte mode with no ECI, as printed cards do (#214). Latin-1 text stays one byte per
     * letter, as before. 1D writers get the text as it is: they reject non-ASCII, and a UTF-8 lead byte U+00F1–F4
     * would be a Code 128 function character ([CODE_128_ESCAPES]).
     */
    private fun String.asBytesFor(format: ZxingFormat): String =
        if (format !in BYTE_MODE_FORMATS || Charsets.ISO_8859_1.newEncoder().canEncode(this)) this
        else String(toByteArray(Charsets.UTF_8), Charsets.ISO_8859_1)

    private val BYTE_MODE_FORMATS =
        setOf(ZxingFormat.AZTEC, ZxingFormat.DATA_MATRIX, ZxingFormat.PDF_417, ZxingFormat.QR_CODE)

    /**
     * GS1 Data Matrix and GS1 QR start with FNC1, which `GS1_FORMAT` adds. The Data Matrix writer reads it only in its
     * compact mode, which also writes each GS (U+001D) as FNC1 (ZXing 3.5.3 `DataMatrixWriter`). In a QR code a GS in
     * byte mode is already how GS1 writes FNC1.
     */
    private fun gs1HintsFor(format: BarcodeFormat): Map<EncodeHintType, Any> = when (format) {
        BarcodeFormat.GS1_DATA_MATRIX ->
            mapOf(EncodeHintType.GS1_FORMAT to true, EncodeHintType.DATA_MATRIX_COMPACT to true)
        BarcodeFormat.GS1_QR_CODE -> mapOf(EncodeHintType.GS1_FORMAT to true)
        else -> emptyMap()
    }

    /**
     * GS1-128 is Code 128 with a leading FNC1. ZXing's Code 128 writer ignores `EncodeHintType.GS1_FORMAT` (only its
     * 2D writers read it); it writes FNC1 for the escape character U+00F1 instead. A scan holds the FNC1 between two
     * GS1 fields as GS (U+001D), as scanners send it (#42); it is drawn as FNC1 too, not as a literal GS.
     */
    private fun String.withFnc1For(format: BarcodeFormat): String = when {
        format == BarcodeFormat.GS1_128 -> CODE_128_FNC1 + replace(Gs1.SEPARATOR, CODE_128_FNC1)
        // In a GS1 QR code's alphanumeric mode, which ZXing picks when every character fits it, a single % is FNC1
        // and %% is the % sign. ZXing doesn't escape it.
        format == BarcodeFormat.GS1_QR_CODE && all { it in QR_ALPHANUMERIC } -> replace("%", "%%")
        else -> this
    }

    /** The characters of a QR code's alphanumeric mode. */
    private val QR_ALPHANUMERIC = ('0'..'9') + ('A'..'Z') + " $%*+-./:".toList()

    private const val CODE_128_FNC1 = 'ñ'

    /**
     * ZXing's Code 128 writer writes FNC1–FNC4 for U+00F1–U+00F4 (`ñ` `ò` `ó` `ô`) without an error, so content holding
     * one of these letters would be drawn with a function character in its place (#46). Such content skips Code 128.
     */
    private val CODE_128_ESCAPES = CODE_128_FNC1..'ô'

    /** [EncodedBarcode] adds the quiet zone. */
    private val NO_MARGIN = mapOf(EncodeHintType.MARGIN to 0)

    private fun BarcodeFormat.toZxing(): ZxingFormat? = when (this) {
        BarcodeFormat.AZTEC -> ZxingFormat.AZTEC
        BarcodeFormat.CODABAR -> ZxingFormat.CODABAR
        BarcodeFormat.CODE_39 -> ZxingFormat.CODE_39
        BarcodeFormat.CODE_93 -> ZxingFormat.CODE_93
        // GS1-128 is Code 128 with a leading FNC1 (withFnc1For).
        BarcodeFormat.CODE_128, BarcodeFormat.GS1_128 -> ZxingFormat.CODE_128
        BarcodeFormat.DATA_MATRIX, BarcodeFormat.GS1_DATA_MATRIX -> ZxingFormat.DATA_MATRIX
        BarcodeFormat.EAN_8 -> ZxingFormat.EAN_8
        BarcodeFormat.EAN_13 -> ZxingFormat.EAN_13
        BarcodeFormat.ITF -> ZxingFormat.ITF
        BarcodeFormat.PDF_417 -> ZxingFormat.PDF_417
        BarcodeFormat.QR_CODE, BarcodeFormat.GS1_QR_CODE -> ZxingFormat.QR_CODE
        BarcodeFormat.UPC_A -> ZxingFormat.UPC_A
        BarcodeFormat.UPC_E -> ZxingFormat.UPC_E
        // ZXing core has readers but no writers for DataBar.
        BarcodeFormat.DATABAR, BarcodeFormat.DATABAR_EXPANDED, BarcodeFormat.DATABAR_LIMITED -> null
    }
}
