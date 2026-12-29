package app.bdaniel.loyscan.testing

import android.net.Uri
import java.io.InputStream
import java.io.OutputStream
import app.bdaniel.loyscan.data.photos.CardPhotos
import app.bdaniel.loyscan.data.photos.LogoPicture
import app.bdaniel.loyscan.data.photos.PhotoCapture
import app.bdaniel.loyscan.data.photos.PhotoCrop
import kotlinx.coroutines.CompletableDeferred

/**
 * In-memory [CardPhotos]: [stored] holds the names of the photos that exist. Cropped photos are named `photo-1`, `photo-2`…,
 * captures `capture-1`, `capture-2`… (stored too: the file exists for the camera app to write).
 */
class FakeCardPhotos(vararg stored: String) : CardPhotos {

    val stored = stored.toMutableSet()

    /** The pictures staged so far, in order; a staged file is named `staged-1`, `staged-2`… and exists. */
    val staged = mutableListOf<Uri>()

    /** When set, [stage] throws it instead of copying, as an unreadable picture does. */
    var importFailure: Exception? = null

    /** When set, [stage] suspends until it completes, as a copy in progress does. */
    var importGate: CompletableDeferred<Unit>? = null

    /** As the real one, refuses an SVG (a Uri whose path ends `.svg`): only [stageLogo] takes one (#211). */
    override suspend fun stage(picture: Uri): String {
        importGate?.await()
        importFailure?.let { throw it }
        if (picture.path.orEmpty().endsWith(".svg")) throw java.io.IOException("Not a picture: $picture")
        return staging(picture)
    }

    /** As [stage], but an SVG is taken too, as the real one draws it (#211); listed in [staged] with the rest. */
    override suspend fun stageLogo(picture: Uri): String {
        importGate?.await()
        importFailure?.let { throw it }
        return staging(picture)
    }

    private fun staging(picture: Uri): String {
        staged += picture
        return "staged-${staged.size + stagedPhotos.size}".also { stored += it }
    }

    /** The stored photos copied in for a crop so far, in order; a copy is named `staged-N` too, counted with [staged]. */
    val stagedPhotos = mutableListOf<String>()

    /** As [stage], from a stored photo: fails with [importFailure], waits for [importGate], and throws when [name] isn't stored. */
    override suspend fun stagePhoto(name: String): String {
        importGate?.await()
        importFailure?.let { throw it }
        if (name !in stored) throw java.io.FileNotFoundException(name)
        stagedPhotos += name
        return "staged-${staged.size + stagedPhotos.size}".also { copy ->
            stored += copy
            logos[name]?.let { logos[copy] = it } // a copy reads as what it copied (#252)
            logoPixels[name]?.let { logoPixels[copy] = it }
        }
    }

    /** The crops made so far, in order: the staged name and the frame it was cropped to. */
    val cropped = mutableListOf<Pair<String, PhotoCrop>>()

    /** When set, [crop] throws it and deletes the staged source, as a picture that can't be encoded does. */
    var cropFailure: Exception? = null

    override suspend fun crop(name: String, crop: PhotoCrop): String {
        cropped += name to crop
        stored -= name // the staged source goes, however the crop ends
        cropFailure?.let { throw it }
        return "photo-${cropped.size}".also { stored += it }
    }

    /** The logos cropped so far, in order: the staged name and the frame. A logo is named `logo-1`, `logo-2`… */
    val croppedLogos = mutableListOf<Pair<String, PhotoCrop>>()

    /** When set, [cropLogo] suspends until it completes, as encoding a logo does. */
    var cropGate: CompletableDeferred<Unit>? = null

    override suspend fun cropLogo(name: String, crop: PhotoCrop): String {
        cropGate?.await()
        croppedLogos += name to crop
        stored -= name // the staged source goes, however the crop ends
        cropFailure?.let { throw it }
        return "logo-${croppedLogos.size}".also { stored += it }
    }

    /** The pixels [logoPixels] gives for a logo's name; any other is `null`, as a file that can't be read. */
    val logoPixels = mutableMapOf<String, IntArray>()

    override suspend fun logoPixels(name: String): IntArray? = logoPixels[name]

    /**
     * The pictures [readLogo] gives for a logo's name, a stored one only (#252); any other is `null`, as a file that
     * can't be read. A logo [storeLogo] stores is added here, and its pixels to [logoPixels], so it reads back.
     */
    val logos = mutableMapOf<String, LogoPicture>()

    override suspend fun readLogo(name: String): LogoPicture? = logos[name]?.takeIf { name in stored }

    /** The pictures stored as logos so far, in order (#252); one is named `cut-1`, `cut-2`… */
    val storedLogos = mutableListOf<LogoPicture>()

    /** When set, [storeLogo] throws it and stores nothing, as a logo that can't be written. */
    var storeLogoFailure: Exception? = null

    /** When set, [storeLogo] suspends until it completes, as encoding a logo does. */
    var storeLogoGate: CompletableDeferred<Unit>? = null

    override suspend fun storeLogo(picture: LogoPicture): String {
        storeLogoGate?.await()
        storeLogoFailure?.let { throw it }
        storedLogos += picture
        return "cut-${storedLogos.size}".also {
            stored += it
            logos[it] = picture
            logoPixels[it] = picture.pixels
        }
    }

    /** The pass logos stored so far, in order (#22 slice 3); one is named `pass-logo-1`, `pass-logo-2`… */
    val passLogos = mutableListOf<ByteArray>()

    /** Pass logos [storePassLogo] refuses, as bytes that aren't a picture: compared by content. */
    val undecodable = mutableListOf<ByteArray>()

    override suspend fun storePassLogo(picture: ByteArray): String {
        if (undecodable.any { it.contentEquals(picture) }) throw java.io.IOException("Not a picture")
        passLogos += picture
        return "pass-logo-${passLogos.size}".also { stored += it }
    }

    override suspend fun delete(names: Collection<String>) {
        stored -= names.toSet()
    }

    override fun discard(names: Collection<String>) {
        stored -= names.toSet()
    }

    /** Every name [exists] was asked about, in order. */
    val existsCalls = mutableListOf<String>()

    /** When set, [exists] suspends until it completes, as a file check on the disk does. */
    var existsGate: CompletableDeferred<Unit>? = null

    override suspend fun exists(name: String): Boolean {
        existsCalls += name
        existsGate?.await()
        return name in stored
    }

    /** The files imported from a backup archive so far, in order, as read; an import is named `imported-1`, `imported-2`… */
    val imported = mutableListOf<ByteArray>()

    override suspend fun importFile(from: InputStream): String {
        importGate?.await()
        importFailure?.let { throw it }
        imported += from.readBytes()
        return "imported-${imported.size}".also { stored += it }
    }

    /** What [exportFile] writes for a stored name: these bytes, else the name's own bytes. */
    val contents = mutableMapOf<String, ByteArray>()

    override suspend fun exportFile(name: String, to: OutputStream) {
        if (name !in stored) throw java.io.FileNotFoundException(name)
        to.write(contents[name] ?: name.toByteArray())
    }

    /** The captures made so far, in order. */
    val captures = mutableListOf<PhotoCapture>()

    override fun newCapture(): PhotoCapture {
        val name = "capture-${captures.size + 1}"
        return PhotoCapture(name, Uri.parse("content://photos.test/$name")).also { captures += it; stored += name }
    }
}
