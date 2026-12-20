package app.bdaniel.loyscan

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.bdaniel.loyscan.data.pass.PassScan

/**
 * A Wallet pass opened with or shared to LoyScan (#22): read first, then its barcode goes on to the store picker, as a
 * shared picture's does. Without one, it says why and offers to enter the number by hand.
 */
@Composable
fun SharedPassScreen(
    directions: SharedFileDirections,
    viewModel: SharedPassViewModel = hiltViewModel(),
) {
    val scan by viewModel.state.collectAsState()

    LaunchedEffect(scan) {
        (scan as? PassScan.Found)?.let { directions.onScanned(it.barcode) }
    }

    SharedFileScreen(
        reading = R.string.reading_pass,
        problem = when (scan) {
            null, is PassScan.Found -> null
            is PassScan.NoBarcode -> R.string.shared_pass_no_barcode
            PassScan.NotAPass -> R.string.shared_pass_not_a_pass
            PassScan.Unreadable -> R.string.shared_pass_unreadable
            PassScan.TimedOut -> R.string.shared_pass_timed_out
        },
        directions = directions,
    )
}
