package app.bdaniel.loyscan

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.bdaniel.loyscan.data.pass.PassDetails
import app.bdaniel.loyscan.data.pass.PassReader
import app.bdaniel.loyscan.data.pass.PassScan
import app.bdaniel.loyscan.domain.BarcodeFormat
import app.bdaniel.loyscan.domain.ScannedBarcode
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Reads the Wallet pass opened with or shared to LoyScan (#22) with the [PassReader]. [state] is `null` while it is
 * read. What the read found is kept in the [SavedStateHandle], so the pass isn't read again after process death.
 */
@HiltViewModel
class SharedPassViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    passReader: PassReader,
) : ViewModel() {

    private val _state = MutableStateFlow(savedStateHandle.restoredPassScan())
    val state: StateFlow<PassScan?> = _state.asStateFlow()

    init {
        if (_state.value == null) {
            val uri = Uri.parse(savedStateHandle.toRoute<SharedPass>().uri)
            viewModelScope.launch {
                val scan = passReader.read(uri)
                savedStateHandle.save(scan)
                _state.value = scan
            }
        }
    }
}

private const val RESULT_KEY = "result"
private const val CONTENT_KEY = "content"
private const val FORMAT_KEY = "format"

private const val NAME_KEY = "name"
private const val COLOR_KEY = "color"
private const val LABEL_KEY = "label"
private const val LOGO_KEY = "logo"

private fun SavedStateHandle.save(scan: PassScan) {
    if (scan is PassScan.Found) {
        set(CONTENT_KEY, scan.barcode.content)
        set(FORMAT_KEY, scan.barcode.format.name)
    }
    val details = (scan as? PassScan.Found)?.details ?: (scan as? PassScan.NoBarcode)?.details
    if (details != null) {
        set(NAME_KEY, details.name)
        set(COLOR_KEY, details.color)
        set(LABEL_KEY, details.label)
        set(LOGO_KEY, details.logo)
    }
    set(
        RESULT_KEY,
        when (scan) {
            is PassScan.Found -> "found"
            is PassScan.NoBarcode -> "none"
            PassScan.NotAPass -> "not a pass"
            PassScan.Unreadable -> "unreadable"
            PassScan.TimedOut -> "timed out"
        },
    )
}

/** A pass's barcode is never GS1 ([readPassFile]), so only its content and format are kept, with its details (#22). */
private fun SavedStateHandle.restoredPassScan(): PassScan? = when (get<String>(RESULT_KEY)) {
    "found" -> PassScan.Found(
        ScannedBarcode(get<String>(CONTENT_KEY)!!, BarcodeFormat.valueOf(get<String>(FORMAT_KEY)!!)),
        restoredDetails(),
    )
    "none" -> PassScan.NoBarcode(restoredDetails())
    "not a pass" -> PassScan.NotAPass
    "unreadable" -> PassScan.Unreadable
    "timed out" -> PassScan.TimedOut
    else -> null
}

private fun SavedStateHandle.restoredDetails() = PassDetails(get(NAME_KEY), get(COLOR_KEY), get(LABEL_KEY), get(LOGO_KEY))
