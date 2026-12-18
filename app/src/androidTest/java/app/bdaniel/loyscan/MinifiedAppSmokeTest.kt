package app.bdaniel.loyscan

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.SystemClock
import android.widget.EditText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The release build after R8 (#73), driven end to end on a device: add a card by typing (with a new custom store),
 * open it, edit it, delete it, and run the scanner's camera on the way; and read a shared picture of a barcode into the
 * card form (#105), so zxing-cpp decodes a barcode and builds its result under R8. Run against the `smoke` build type,
 * which is the release build signed with the debug key: `./gradlew connectedSmokeAndroidTest`
 * (wiki/workflows/build-and-run.md).
 *
 * The app is driven from outside through UiAutomator, by the text and content descriptions the user sees, so the test
 * depends on none of the app's classes, which R8 has renamed or removed. A text the app has as a string resource is
 * looked up by its name ([string]), so the test passes on a phone in Hungarian too (#72). The run uninstalls the smoke app afterwards,
 * so the store and card it adds don't outlive it. A failed wait names the package in front, lists the app's texts on
 * screen and leaves a screenshot in `/data/local/tmp/smoke-failure.png` (`adb pull` it).
 */
@RunWith(AndroidJUnit4::class)
class MinifiedAppSmokeTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val packageName = instrumentation.targetContext.packageName

    @Before
    fun launchTheApp() {
        // The scanner then opens the camera rather than asking; the camera preview opening is part of the check.
        instrumentation.uiAutomation.grantRuntimePermission(packageName, Manifest.permission.CAMERA)
        val launch = instrumentation.targetContext.packageManager.getLaunchIntentForPackage(packageName)!!
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        instrumentation.targetContext.startActivity(launch)
        await(By.text(string("card_list_title")))
    }

    @Test
    fun theSmokeApp_runsUnderItsOwnId() {
        // The release ID plus the smoke suffix, so it installs beside a real install (#323).
        assertEquals("app.bdaniel.loyscan.smoke", packageName)
        // Its own name beside the release and debug, and release's version: no "-debug" (#322).
        val packageManager = instrumentation.targetContext.packageManager
        assertEquals("LoyScan Smoke", instrumentation.targetContext.applicationInfo.loadLabel(packageManager).toString())
        val versionName = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
        assertTrue("versionName $versionName", Regex("""\d+\.\d+\.\d+""").matches(versionName))
    }

    @Test
    fun workManagersDefaultInputMerger_isMadeByName() {
        // #331: before it runs any worker (Glance draws the widget in one), WorkManager makes the request's input
        // merger from its class name with the no-argument constructor. When R8 removed that constructor every worker
        // failed before it started, and the widget kept its loading spinner. Looked up in the app's own class loader,
        // by name, as WorkManager does. OverwritingInputMerger is the default, the one Glance's requests carry; R8
        // removes the unused ArrayCreatingInputMerger altogether, as WorkManager's rules allow.
        val merger = Class.forName("androidx.work.OverwritingInputMerger", true, instrumentation.targetContext.classLoader)
        merger.getDeclaredConstructor().newInstance()
    }

    @Test
    fun aCardTyped_opens_isEdited_andIsDeleted() {
        // Add: "Other card" scans first (#188), then a custom store, then the number typed in.
        click(By.desc(string("add_card")))
        click(By.text(string("other_card")))
        await(By.text(string("scan_card")))
        // Stay while the camera runs: each frame goes through the analyzer and zxing-cpp's JNI read (no barcode in
        // view, so it finds none). A crash there under R8 ends the process, and the scanner is no longer on screen.
        SystemClock.sleep(CAMERA_FRAMES_MS)
        await(By.text(string("scan_card")))
        click(By.text(string("enter_manually")))
        await(By.text(string("new_store")))
        fields()[0].text = STORE
        click(By.text(string("create")))
        await(By.text(string("save")))
        fields()[0].text = NUMBER
        fields()[1].text = LABEL
        click(By.text(string("save")))

        // The new card opens.
        await(By.text(string("card_added")))
        await(By.text(LABEL))
        await(By.text(NUMBER))

        // Edit its label.
        click(By.desc(string("edit")))
        await(By.text(string("save")))
        fields()[1].text = EDITED_LABEL
        click(By.text(string("save")))
        await(By.text(EDITED_LABEL))

        // Delete it: back on the list, which has no card left.
        click(By.desc(string("delete")))
        await(By.text(plural("delete_cards_question", 1)))
        click(By.text(string("delete")))
        await(By.text(string("card_list_title")))
        await(By.text(string("no_cards_yet")))
    }

    @Test
    fun aSharedPictureOfABarcode_isReadIntoTheCardForm() {
        // #105: a barcode zxing-cpp has to decode, which the camera's empty frames never give it. The picture goes
        // straight to ShareActivity, as the system's share sheet sends it once "LoyScan" is picked (#84), through the
        // app's own FileProvider: the photo directory is the one folder it serves, and a content:// URI is the only kind
        // a share is read from.
        val picture = File(instrumentation.targetContext.filesDir, "card_photos/smoke-barcode.png")
        try {
            picture.parentFile!!.mkdirs()
            picture.outputStream().use { ean13Picture(BARCODE).compress(Bitmap.CompressFormat.PNG, 100, it) }
            val share = Intent(Intent.ACTION_SEND)
                // The class, not only the package: "Set as store logo" (#151) is a second share target in the app, and
                // a share that matches both opens Android's resolver in front of the test (#325). The class keeps the
                // namespace's name; only the package carries the smoke build's suffix.
                .setComponent(ComponentName(packageName, "app.bdaniel.loyscan.ShareActivity"))
                .setType("image/png")
                .putExtra(Intent.EXTRA_STREAM, Uri.parse("content://$packageName.photos/card_photos/${picture.name}"))
                .addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or
                        Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            instrumentation.targetContext.startActivity(share)

            // The picker holds the scan; "Other card" carries it on to a new store's form.
            click(By.text(string("other_card")))
            await(By.text(string("new_store")))
            fields()[0].text = SHARED_STORE
            click(By.text(string("create")))
            await(By.text(string("scanned_format", "EAN-13")))
            await(By.text(BARCODE))
        } finally {
            picture.delete()
        }
    }

    /**
     * The app's string [name] as the app shows it in the device's language (#72). Looked up by name, since the app's
     * `R` class is renamed by R8; resource shrinking keeps the names (`res/raw/smoke_test_keep.xml`).
     */
    private fun string(name: String, vararg args: Any): String {
        val resources = instrumentation.targetContext.resources
        val id = resources.getIdentifier(name, "string", packageName)
        check(id != 0) { "The app has no string resource $name" }
        return resources.getString(id, *args)
    }

    /** The app's plural [name] for [count], as [string] finds a string. */
    private fun plural(name: String, count: Int): String {
        val resources = instrumentation.targetContext.resources
        val id = resources.getIdentifier(name, "plurals", packageName)
        check(id != 0) { "The app has no plurals resource $name" }
        return resources.getQuantityString(id, count, count)
    }

    /** The screen's text fields, top to bottom, once there is one. */
    private fun fields(): List<UiObject2> {
        await(By.clazz(EditText::class.java))
        return device.findObjects(By.clazz(EditText::class.java))
    }

    private fun click(selector: BySelector) = await(selector).click()

    private fun await(selector: BySelector): UiObject2 =
        device.wait(Until.findObject(selector), TIMEOUT_MS)
            ?: run {
                // Read before the screenshot, which takes a moment: a system dialog in front (the share resolver, the
                // lock screen) belongs to another package, so the list below leaves it out (#325).
                val inFront = device.currentPackageName ?: "?"
                instrumentation.uiAutomation.executeShellCommand("screencap -p /data/local/tmp/smoke-failure.png").close()
                throw AssertionError("Not on screen: $selector. In front: $inFront. On screen: ${onScreen()}")
            }

    /** What the screen shows, for a failure message: every text and content description, top to bottom. */
    private fun onScreen(): String = device.findObjects(By.pkg(packageName))
        .flatMap { listOfNotNull(it.text, it.contentDescription) }
        .joinToString(" | ")

    /**
     * An EAN-13 barcode of [number] (13 digits, check digit included), drawn with the platform's graphics only: the
     * app's own ZXing classes are renamed by R8, so the test can't call them.
     */
    private fun ean13Picture(number: String): Bitmap {
        val digits = number.map { it.digitToInt() }
        val modules = buildString {
            append("101")
            for (i in 1..6) {
                val left = EAN_L[digits[i]]
                append(if (EAN_PARITY[digits[0]][i - 1] == 'G') left.complement().reversed() else left)
            }
            append("01010")
            for (i in 7..12) append(EAN_L[digits[i]].complement())
            append("101")
        }
        val width = (modules.length + 2 * QUIET_MODULES) * MODULE_PX
        val bitmap = Bitmap.createBitmap(width, BAR_HEIGHT_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap).apply { drawColor(Color.WHITE) }
        val black = Paint().apply { color = Color.BLACK }
        modules.forEachIndexed { i, module ->
            if (module == '1') {
                val left = ((QUIET_MODULES + i) * MODULE_PX).toFloat()
                canvas.drawRect(left, 0f, left + MODULE_PX, BAR_HEIGHT_PX.toFloat(), black)
            }
        }
        return bitmap
    }

    private fun String.complement() = map { if (it == '1') '0' else '1' }.joinToString("")

    private companion object {
        const val TIMEOUT_MS = 10_000L
        const val CAMERA_FRAMES_MS = 3_000L
        const val STORE = "Smoke Test Store"
        const val NUMBER = "12345678"
        const val LABEL = "Smoke card"
        const val EDITED_LABEL = "Smoke card edited"
        const val SHARED_STORE = "Smoke Share Store"

        /** A valid EAN-13 (GS1's example number): 590123412345 and its check digit 7. */
        const val BARCODE = "5901234123457"

        /** EAN-13's left-hand (odd parity, "L") digit patterns; "R" is their complement, "G" the reversed "R". */
        val EAN_L = listOf(
            "0001101", "0011001", "0010011", "0111101", "0100011",
            "0110001", "0101111", "0111011", "0110111", "0001011",
        )

        /** Which of the left six digits use "L" or "G", chosen by the first digit, which isn't drawn itself. */
        val EAN_PARITY = listOf(
            "LLLLLL", "LLGLGG", "LLGGLG", "LLGGGL", "LGLLGG",
            "LGGLLG", "LGGGLL", "LGLGLG", "LGLGGL", "LGGLGL",
        )
        const val MODULE_PX = 6
        const val QUIET_MODULES = 15
        const val BAR_HEIGHT_PX = 300
    }
}
