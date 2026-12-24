package app.bdaniel.loyscan.ui.barcode

import app.bdaniel.loyscan.domain.BarcodeFormat

/**
 * A card's link (#25, `CardLink.of`) as the QR code "Show as QR" draws, or `null` for a link a QR code can't hold. ZXing's
 * QR writer uses error correction L, the level that holds the most: 2,953 bytes at version 40.
 * [BarcodeEncoder.encode] falls back to Code 128 when QR can't hold the content; no link fits Code 128's width, but
 * only a QR code is kept, so a fallback is never shown as the link's code.
 */
fun cardLinkQrCode(link: String): EncodedBarcode? =
    BarcodeEncoder.encode(link, BarcodeFormat.QR_CODE)?.takeIf { it.format == BarcodeFormat.QR_CODE }
