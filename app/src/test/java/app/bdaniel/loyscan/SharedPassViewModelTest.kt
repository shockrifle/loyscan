package app.bdaniel.loyscan

import android.net.Uri
import android.os.Parcel
import androidx.core.os.bundleOf
import androidx.lifecycle.SavedStateHandle
import androidx.navigation.testing.invoke
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.bdaniel.loyscan.data.pass.BundledPass
import app.bdaniel.loyscan.data.pass.MAX_BUNDLED_PASSES
import app.bdaniel.loyscan.data.pass.MAX_PASS_LABEL_LENGTH
import app.bdaniel.loyscan.data.pass.MAX_PASS_MESSAGE_LENGTH
import app.bdaniel.loyscan.data.pass.MAX_PASS_NAME_LENGTH
import app.bdaniel.loyscan.data.pass.PassDetails
import app.bdaniel.loyscan.data.pass.PassScan
import app.bdaniel.loyscan.domain.BarcodeFormat
import app.bdaniel.loyscan.domain.ScannedBarcode
import app.bdaniel.loyscan.testing.FakePassReader
import app.bdaniel.loyscan.testing.MainDispatcherRule
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Reads its route (`SharedPass.uri`), which needs a Bundle, so it runs on Robolectric (#22). */
@RunWith(AndroidJUnit4::class)
class SharedPassViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val reader = FakePassReader()
    private val savedStateHandle = SavedStateHandle(route = SharedPass(PASS_URI))

    @Test
    fun thePass_isReadOnce_andWhileItIsTheStateIsReading() = runTest {
        reader.gate = CompletableDeferred()

        val viewModel = SharedPassViewModel(savedStateHandle, reader)

        viewModel.state.test {
            assertThat(awaitItem()).isNull()
            assertThat(reader.reads).containsExactly(Uri.parse(PASS_URI))

            reader.result = PassScan.Found(QR_SCAN)
            reader.gate!!.complete(Unit)
            assertThat(awaitItem()).isEqualTo(PassScan.Found(QR_SCAN))
        }
        assertThat(reader.reads).hasSize(1)
    }

    @Test
    fun eachProblem_isTheState() = runTest {
        for (problem in listOf(PassScan.NoBarcode(), PassScan.NotAPass, PassScan.Unreadable, PassScan.TimedOut)) {
            val viewModel = SharedPassViewModel(SavedStateHandle(route = SharedPass(PASS_URI)), FakePassReader(problem))

            assertThat(viewModel.state.value).isEqualTo(problem)
        }
    }

    @Test
    fun afterProcessDeath_theBarcodeReadIsKept_andThePassIsNotReadAgain() = runTest {
        reader.result = PassScan.Found(QR_SCAN)
        SharedPassViewModel(savedStateHandle, reader)
        val restoredReader = FakePassReader()

        val restored = SharedPassViewModel(snapshotOf(savedStateHandle), restoredReader)

        assertThat(restored.state.value).isEqualTo(PassScan.Found(QR_SCAN))
        assertThat(restoredReader.reads).isEmpty()
    }

    @Test
    fun afterProcessDeath_aProblemIsKept_andThePassIsNotReadAgain() = runTest {
        for (problem in listOf(PassScan.NoBarcode(), PassScan.NotAPass, PassScan.Unreadable, PassScan.TimedOut)) {
            val handle = SavedStateHandle(route = SharedPass(PASS_URI))
            SharedPassViewModel(handle, FakePassReader(problem))
            val restoredReader = FakePassReader()

            val restored = SharedPassViewModel(snapshotOf(handle), restoredReader)

            assertThat(restored.state.value).isEqualTo(problem)
            assertThat(restoredReader.reads).isEmpty()
        }
    }

    @Test
    fun afterProcessDeath_aPassesDetailsAreKept_withItsBarcode_orWithoutOne() = runTest { // #22 slice 2
        for (scan in listOf(PassScan.Found(QR_SCAN, DETAILS), PassScan.NoBarcode(DETAILS), PassScan.Found(QR_SCAN, PassDetails(label = "Only a label")))) {
            val handle = SavedStateHandle(route = SharedPass(PASS_URI))
            SharedPassViewModel(handle, FakePassReader(scan))

            val restored = SharedPassViewModel(snapshotOf(handle), FakePassReader())

            assertThat(restored.state.value).isEqualTo(scan)
        }
    }

    @Test
    fun afterProcessDeath_aBundlesPassesAreKept_andTheBundleIsNotReadAgain() = runTest { // #22 slice 4
        val bundle = PassScan.Bundle(
            listOf(BundledPass(QR_SCAN, DETAILS), BundledPass(null, PassDetails(label = "Only a label")), BundledPass(QR_SCAN, PassDetails())),
        )
        SharedPassViewModel(savedStateHandle, FakePassReader(bundle))
        val restoredReader = FakePassReader()

        val restored = SharedPassViewModel(snapshotOf(savedStateHandle), restoredReader)

        assertThat(restored.state.value).isEqualTo(bundle)
        assertThat(restoredReader.reads).isEmpty()
    }

    @Test
    fun aBundleOf20PassesAtTheirCaps_savesUnder256KiB() { // #22 slice 4: the saved state must stay small
        val longest = PassDetails(
            name = "\u0001".repeat(MAX_PASS_NAME_LENGTH),
            color = "#142864",
            label = "\u0001".repeat(MAX_PASS_LABEL_LENGTH),
            logo = "pass-logo-1234567890",
        )
        val pass = BundledPass(ScannedBarcode("\u0001".repeat(MAX_PASS_MESSAGE_LENGTH), BarcodeFormat.QR_CODE), longest)
        SharedPassViewModel(savedStateHandle, FakePassReader(PassScan.Bundle(List(MAX_BUNDLED_PASSES) { pass })))

        val parcel = Parcel.obtain()
        try {
            parcel.writeBundle(bundleOf(*savedStateHandle.keys().map { it to savedStateHandle.get<Any?>(it) }.toTypedArray()))
            assertThat(parcel.dataSize()).isLessThan(256 * 1024)
        } finally {
            parcel.recycle()
        }
    }

    @Test
    fun afterProcessDeath_whileReading_thePassIsReadAgain() = runTest {
        reader.gate = CompletableDeferred()
        SharedPassViewModel(savedStateHandle, reader)
        val restoredReader = FakePassReader(PassScan.Found(QR_SCAN))

        val restored = SharedPassViewModel(snapshotOf(savedStateHandle), restoredReader)

        assertThat(restoredReader.reads).containsExactly(Uri.parse(PASS_URI))
        assertThat(restored.state.value).isEqualTo(PassScan.Found(QR_SCAN))
    }

    private fun snapshotOf(handle: SavedStateHandle) = SavedStateHandle(handle.keys().associateWith { handle.get<Any?>(it) })
}

private const val PASS_URI = "content://downloads/my_downloads/7"
private val QR_SCAN = ScannedBarcode("Ödön-7", BarcodeFormat.QR_CODE)
private val DETAILS = PassDetails(name = "Példa Bolt", color = "#142864", label = "Törzsvásárlói kártya", logo = "pass-logo-1")
