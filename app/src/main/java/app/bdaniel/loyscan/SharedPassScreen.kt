package app.bdaniel.loyscan

import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.bdaniel.loyscan.data.pass.BundledPass
import app.bdaniel.loyscan.data.pass.PassDetails
import app.bdaniel.loyscan.data.pass.PassScan

/**
 * A Wallet pass opened with or shared to LoyScan (#22): read first, then its barcode goes on to the store picker, as a
 * shared picture's does. Without one, it says why and offers to enter the number by hand. A bundle of passes lists them,
 * and the one tapped goes on (#22 slice 4).
 */
@Composable
fun SharedPassScreen(
    directions: SharedPassDirections,
    viewModel: SharedPassViewModel = hiltViewModel(),
) {
    val scan by viewModel.state.collectAsState()

    LaunchedEffect(scan) {
        (scan as? PassScan.Found)?.let { directions.onScanned(it.barcode, it.details) }
    }

    (scan as? PassScan.Bundle)?.let { bundle ->
        PassBundleList(bundle.passes, onPass = directions.toBundledPass, onBack = directions.toBack)
        return
    }

    SharedFileScreen(
        reading = R.string.reading_pass,
        problem = when (scan) {
            null, is PassScan.Found, is PassScan.Bundle -> null
            is PassScan.NoBarcode -> R.string.shared_pass_no_barcode
            PassScan.NotAPass -> R.string.shared_pass_not_a_pass
            PassScan.Unreadable -> R.string.shared_pass_unreadable
            PassScan.TimedOut -> R.string.shared_pass_timed_out
        },
        // A pass without a barcode still pre-fills the forms (#22 slice 2); a file that gave no pass has nothing to give.
        onManualEntry = { directions.toManualEntry((scan as? PassScan.NoBarcode)?.details ?: PassDetails()) },
        onBack = directions.toBack,
    )
}

/**
 * A bundle's [passes] (#22 slice 4), in its order: each row its name over its description, one alone when the other is
 * blank, or "Pass N" when both are. Long texts are cut with an ellipsis.
 */
@Composable
private fun PassBundleList(passes: List<BundledPass>, onPass: (BundledPass) -> Unit, onBack: () -> Unit) {
    SharedFileScaffold(onBack) { innerPadding ->
        LazyColumn(contentPadding = innerPadding) {
            itemsIndexed(passes) { index, pass ->
                val name = pass.details.name
                val label = pass.details.label
                ListItem(
                    headlineContent = {
                        Text(
                            name ?: label ?: stringResource(R.string.pass_in_bundle, index + 1),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    supportingContent = if (name != null && label != null) {
                        { Text(label, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                    } else {
                        null
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable { onPass(pass) },
                )
            }
        }
    }
}
