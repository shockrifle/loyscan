package app.bdaniel.loyscan

import android.app.ActivityManager
import android.content.ComponentName
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.core.content.IntentCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.toRoute
import app.bdaniel.loyscan.data.share.MAX_FRAGMENT
import app.bdaniel.loyscan.lock.AppLockGate
import app.bdaniel.loyscan.lock.AppLockViewModel
import app.bdaniel.loyscan.lock.Authenticator
import app.bdaniel.loyscan.lock.LocalAuthenticator
import app.bdaniel.loyscan.shortcuts.CardShortcutUpdater
import app.bdaniel.loyscan.shortcuts.OpenCardShortcutActivity
import app.bdaniel.loyscan.ui.ScreenOrientation
import app.bdaniel.loyscan.ui.theme.LoyScanTheme
import app.bdaniel.loyscan.widget.CardWidgetUpdater
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

@OptIn(ExperimentalSharedTransitionApi::class)
@AndroidEntryPoint
open class MainActivity : FragmentActivity() {

    /** The app lock's prompt (#20). A FragmentActivity because AndroidX Biometric's prompt runs in a fragment. */
    @Inject
    lateinit var authenticator: Authenticator

    /** Keeps the launcher shortcuts in step with the cards while this activity is started (#23). */
    @Inject
    lateinit var shortcutUpdater: CardShortcutUpdater

    /** Keeps the home-screen widget in step with the cards for as long as the process lives (#11). */
    @Inject
    lateinit var widgetUpdater: CardWidgetUpdater

    /** The app lock (#20): this activity's, so a rotation keeps it and a new activity starts locked. */
    private val appLock: AppLockViewModel by viewModels()

    /** Pictures shared to LoyScan (#77), each opened once by [AppNavigation]. */
    private val sharedPictures = Channel<Uri>(Channel.UNLIMITED)

    /** Wallet passes opened with or shared to LoyScan (#22), each opened once by [AppNavigation]. */
    private val sharedPasses = Channel<Uri>(Channel.UNLIMITED)

    /** Shared cards' links opened with LoyScan (#25), each opened once by [AppNavigation]. */
    private val sharedLinks = Channel<String>(Channel.UNLIMITED)

    /** Pictures shared to LoyScan as a store logo (#151), each opened once by [AppNavigation]. */
    private val sharedLogos = Channel<Uri>(Channel.UNLIMITED)

    /** Cards the home-screen widget asked to open (#11), each opened once by [AppNavigation]. */
    private val openCards = Channel<OpenCard>(Channel.UNLIMITED)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A recreated activity (rotation, process death) has the launch intent again, but its flow is already open, or
        // still waits behind the app lock and comes back from the saved state (#364).
        if (savedInstanceState != null) {
            restoreWaiting(savedInstanceState)
        } else {
            intent.sharedPicture()?.let { picture ->
                if (intent.sharesAsStoreLogo()) sharedLogos.trySend(picture) else sharedPictures.trySend(picture)
            }
            intent.sharedPass()?.let(sharedPasses::trySend)
            intent.sharedCardLink()?.let(sharedLinks::trySend)
            intent.openCard()?.let(openCards::trySend)
        }
        addOnNewIntentListener { intent ->
            // A share reaches this activity again only if its sender asked for SINGLE_TOP. Opening it here would
            // replace what is open, e.g. a half-filled card form (#83), so it goes to a LoyScan of its own.
            if (intent.sharedPicture() != null || intent.sharedPass() != null || intent.sharedCardLink() != null) {
                intent.forwardToATaskOfItsOwn(this)
            }
            // A widget tap is a deliberate request for one card, so it opens it over the list, in place of whatever
            // is open (#11, #213).
            intent.openCard()?.let(openCards::trySend)
        }
        // The launcher shortcuts follow the cards while LoyScan is on screen, where every change to them is made (#23);
        // outside the lock, which leaves them published as it leaves the widget.
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { shortcutUpdater.observe() } }
        // The widget follows them too, from the first screen on. Not from LoyScanApplication, which Android could start for a
        // backup or a restore (#319). It observes nothing when no widget is placed; the receiver picks up one added later.
        widgetUpdater.ensureObserving()
        // While the lock is on, recents shows no content and screenshots are blocked (#20). Followed for the activity's
        // whole life, not only while started, so the flag is in place before recents takes its picture.
        lifecycleScope.launch {
            appLock.hidesWindow.collect { hides ->
                if (hides) window.addFlags(FLAG_SECURE) else window.clearFlags(FLAG_SECURE)
            }
        }
        enableEdgeToEdge()
        setContent {
            LoyScanTheme {
                // Screens use transparent Scaffolds so shared elements morph cleanly;
                // the single theme-aware background lives here instead.
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    // While locked the app isn't composed: a share or a widget tap waits in its channel (#20).
                    AppLockGate(appLock, authenticator) {
                        // Settings' app lock switch asks the same prompt (#20).
                        CompositionLocalProvider(LocalAuthenticator provides authenticator) {
                            SharedTransitionLayout {
                                AppNavigation(
                                    sharedPictures = sharedPictures.receiveAsFlow(),
                                    sharedLogos = sharedLogos.receiveAsFlow(),
                                    sharedPasses = sharedPasses.receiveAsFlow(),
                                    sharedLinks = sharedLinks.receiveAsFlow(),
                                    openCards = openCards.receiveAsFlow(),
                                    onUnfinishedFlow = ::onUnfinishedFlow,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Keeps what still waits behind the app lock for the activity Android makes in place of this one (#364). What
     * [AppNavigation] has opened no longer waits, so it isn't opened again. The items themselves are kept, not read from
     * the intent again: a widget tap that reached the running activity isn't in it.
     */
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(WAITING_PICTURES, sharedPictures.waiting().mapTo(ArrayList(), Uri::toString))
        outState.putStringArrayList(WAITING_LOGOS, sharedLogos.waiting().mapTo(ArrayList(), Uri::toString))
        outState.putStringArrayList(WAITING_PASSES, sharedPasses.waiting().mapTo(ArrayList(), Uri::toString))
        outState.putStringArrayList(WAITING_LINKS, ArrayList(sharedLinks.waiting()))
        val cards = openCards.waiting()
        outState.putStringArrayList(WAITING_CARD_IDS, cards.mapTo(ArrayList(), OpenCard::cardId))
        outState.putStringArrayList(WAITING_CARD_COLORS, cards.mapTo(ArrayList(), OpenCard::color))
    }

    private fun restoreWaiting(state: Bundle) {
        fun saved(key: String): List<String> = state.getStringArrayList(key).orEmpty()
        saved(WAITING_PICTURES).forEach { sharedPictures.trySend(Uri.parse(it)) }
        saved(WAITING_LOGOS).forEach { sharedLogos.trySend(Uri.parse(it)) }
        saved(WAITING_PASSES).forEach { sharedPasses.trySend(Uri.parse(it)) }
        saved(WAITING_LINKS).forEach(sharedLinks::trySend)
        saved(WAITING_CARD_IDS).zip(saved(WAITING_CARD_COLORS), ::OpenCard).forEach(openCards::trySend)
    }

    /** Told on every screen opened whether it holds an [unfinished] flow: nothing to do in LoyScan's own task (#85). */
    protected open fun onUnfinishedFlow(unfinished: Boolean) = Unit

    override fun onStart() {
        super.onStart()
        appLock.onStarted(canAuthenticate = authenticator.canAuthenticate())
    }

    override fun onResume() {
        super.onResume()
        appLock.onResumed()
    }

    override fun onStop() {
        appLock.onStopped(changingConfigurations = isChangingConfigurations)
        super.onStop()
    }

    /**
     * Every screen LoyScan opens in another app for the user goes through here: `startActivity` (the browser for a logo
     * search) and every activity-result launcher (the camera app, the photo and document pickers). The app lock doesn't
     * count that trip as time away (#20). A share passed on to a task of its own (`NEW_TASK`) isn't such a trip.
     */
    @Deprecated("Called by the activity result APIs and startActivity; overridden only to tell the app lock")
    @Suppress("DEPRECATION")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) =
        asOwnTrip(intent) { super.startActivityForResult(intent, requestCode, options) }

    @Deprecated("Called by the activity result APIs; overridden only to tell the app lock")
    @Suppress("DEPRECATION")
    override fun startIntentSenderForResult(
        intent: IntentSender,
        requestCode: Int,
        fillInIntent: Intent?,
        flagsMask: Int,
        flagsValues: Int,
        extraFlags: Int,
        options: Bundle?,
    ) = asOwnTrip(fillInIntent) {
        super.startIntentSenderForResult(intent, requestCode, fillInIntent, flagsMask, flagsValues, extraFlags, options)
    }

    private fun asOwnTrip(intent: Intent?, start: () -> Unit) {
        val own = intent == null || intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK == 0
        if (own) appLock.onOwnTripStarting()
        try {
            start()
        } catch (e: Exception) {
            if (own) appLock.onOwnTripFailed()
            throw e
        }
    }
}

/** What waits in this channel, oldest first. It goes on waiting: an activity that is only stopped still opens it. */
private fun <T> Channel<T>.waiting(): List<T> =
    generateSequence { tryReceive().getOrNull() }.toList().onEach(::trySend)

private const val WAITING_PICTURES = "waiting_pictures"
private const val WAITING_LOGOS = "waiting_logos"
private const val WAITING_PASSES = "waiting_passes"
private const val WAITING_LINKS = "waiting_links"
private const val WAITING_CARD_IDS = "waiting_card_ids"
private const val WAITING_CARD_COLORS = "waiting_card_colors"

/**
 * LoyScan started by a share (#77, #151): the same app as [MainActivity], in a task the launcher and the widget never
 * reach (#189).
 */
@AndroidEntryPoint
class ShareActivity : MainActivity() {

    /**
     * A share's task is in recents only while it holds an [unfinished] flow, so a finished share leaves nothing there and
     * a half-filled form can be returned to (#85). Android still shows a task left out of recents while it is in front.
     */
    override fun onUnfinishedFlow(unfinished: Boolean) {
        getSystemService(ActivityManager::class.java).appTasks.forEach { task ->
            try {
                if (task.taskInfo?.taskId == taskId) task.setExcludeFromRecents(!unfinished)
            } catch (e: IllegalArgumentException) {
                Timber.w(e, "A task was gone before it could be read or left out of recents")
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun SharedTransitionScope.AppNavigation(
    modifier: Modifier = Modifier,
    sharedPictures: Flow<Uri> = emptyFlow(),
    sharedLogos: Flow<Uri> = emptyFlow(),
    sharedPasses: Flow<Uri> = emptyFlow(),
    sharedLinks: Flow<String> = emptyFlow(),
    openCards: Flow<OpenCard> = emptyFlow(),
    onUnfinishedFlow: (Boolean) -> Unit = {},
) {
    val navController = rememberNavController()
    LaunchedEffect(navController) {
        sharedPictures.collect { navController.openSharedPicture(it.toString()) }
    }
    LaunchedEffect(navController) {
        sharedLogos.collect { navController.openSharedLogo(it.toString()) }
    }
    LaunchedEffect(navController) {
        sharedPasses.collect { navController.openSharedPass(it.toString()) }
    }
    LaunchedEffect(navController) {
        sharedLinks.collect { navController.openSharedLink(it) }
    }
    LaunchedEffect(navController) {
        openCards.collect { navController.openCard(it.cardId, it.color) }
    }
    val entry by navController.currentBackStackEntryAsState()
    entry?.let { current ->
        val unfinished = if (current.isASharedLogosCrop()) {
            hiltViewModel<StoreLogoViewModel>(current).state.collectAsState().value.unfinished // the screen's own instance
        } else {
            current.holdsAnUnfinishedFlow()
        }
        LaunchedEffect(current.id, unfinished) { onUnfinishedFlow(unfinished) }
    }
    // Only the card screen turns with a phone, to show the card (and its barcode) wide.
    ScreenOrientation(rotates = entry?.destination?.hasRoute<Detail>())
    NavHost(
        navController = navController,
        startDestination = CardList,
        modifier = modifier
    ) {
        composable<CardList> {
            CardListScreen(
                animatedVisibilityScope = this,
                directions = navController.cardListDirections(it)
            )
        }
        composable<Detail> {
            val detail = it.savedStateHandle.toRoute<Detail>()
            DetailScreen(
                detail.cardId,
                detail.color,
                detail.added,
                animatedVisibilityScope = this,
                directions = navController.detailDirections(it)
            )
        }
        composable<StorePicker> {
            StorePickerScreen(directions = navController.storePickerDirections(it))
        }
        composable<CustomStore> {
            CustomStoreScreen(directions = navController.customStoreDirections(it))
        }
        composable<StoreLogo> {
            StoreLogoScreen(directions = navController.storeLogoDirections(it))
        }
        composable<Scanner> {
            ScannerScreen(directions = navController.scannerDirections(it.toRoute<Scanner>().storeId, it))
        }
        composable<CardForm> {
            CardFormScreen(directions = navController.cardFormDirections(it))
        }
        composable<SharedPicture> {
            SharedPictureScreen(directions = navController.sharedPictureDirections(it))
        }
        composable<SharedPass> {
            SharedPassScreen(directions = navController.sharedPassDirections(it))
        }
        composable<SharedLink> {
            SharedLinkScreen(directions = navController.sharedLinkDirections(it))
        }
        composable<SharedLogo> {
            SharedLogoScreen(directions = navController.sharedLogoDirections(it))
        }
        composable<Settings> {
            SettingsScreen(directions = navController.settingsDirections(it))
        }
        composable<About> {
            AboutScreen(directions = navController.aboutDirections(it))
        }
    }
}

/** The logo screen "Set as store logo" opened on its picture (#151); the picker's and the store form's have none. */
private fun NavBackStackEntry.isASharedLogosCrop() =
    destination.hasRoute<StoreLogo>() && toRoute<StoreLogo>().picture != null

/** A card the home-screen widget asked to open (#11): its id and its store colour, for the [Detail] route. */
data class OpenCard(val cardId: String, val color: String)

internal const val EXTRA_OPEN_CARD_ID = "app.bdaniel.loyscan.extra.OPEN_CARD_ID"
internal const val EXTRA_OPEN_CARD_COLOR = "app.bdaniel.loyscan.extra.OPEN_CARD_COLOR"

/**
 * The intent a widget tile fires to open the card [cardId] (its store [color]) in LoyScan (#11). `SINGLE_TOP` so a tap
 * while the app is running reaches the one `MainActivity` through [onCreate]'s `addOnNewIntentListener` instead of
 * stacking a second instance; `MainActivity` is the only activity in its task (shares run in a [ShareActivity] task of
 * their own, #189), so it is always at the top.
 */
internal fun openCardIntent(context: Context, cardId: String, color: String): Intent =
    Intent(context, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        .putExtra(EXTRA_OPEN_CARD_ID, cardId)
        .putExtra(EXTRA_OPEN_CARD_COLOR, color)

/** The action of a launcher shortcut's intent (#23): Android refuses a shortcut whose intent has none. */
internal const val ACTION_OPEN_CARD = "app.bdaniel.loyscan.action.OPEN_CARD"

/**
 * The intent a launcher shortcut fires to open the card [cardId] (its store [color]) (#23). A launcher starts a shortcut
 * in a cleared task, which would close a running LoyScan, so it goes to [OpenCardShortcutActivity], which hands the card
 * on to this activity as a widget tap does ([openCardIntent]).
 */
internal fun cardShortcutIntent(context: Context, cardId: String, color: String): Intent =
    Intent(context, OpenCardShortcutActivity::class.java)
        .setAction(ACTION_OPEN_CARD)
        .putExtra(EXTRA_OPEN_CARD_ID, cardId)
        .putExtra(EXTRA_OPEN_CARD_COLOR, color)

/**
 * The intent the home-screen widget fires when it has no cards (#103): it opens LoyScan and no card, and like
 * [openCardIntent] it is `SINGLE_TOP`, so a running LoyScan is brought forward as it is.
 */
internal fun openAppIntent(context: Context): Intent =
    Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)

/**
 * The card this intent asks to open (#11), or `null` when it is not a widget tap. Not one reopened from recents, which
 * was handled when it arrived. The colour may be empty; the [Detail] route tolerates an empty or malformed one.
 */
internal fun Intent.openCard(): OpenCard? {
    if (flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
    val cardId = getStringExtra(EXTRA_OPEN_CARD_ID) ?: return null
    return OpenCard(cardId, getStringExtra(EXTRA_OPEN_CARD_COLOR).orEmpty())
}

/**
 * The picture shared to LoyScan (#77): one image's `content://` URI, granted with the share. Not a `file://` one, which
 * could name the app's own files, and not a share reopened from recents, which was handled when it arrived.
 */
internal fun Intent.sharedPicture(): Uri? {
    if (action != Intent.ACTION_SEND || type?.startsWith("image/") != true) return null
    if (flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
    return IntentCompat.getParcelableExtra(this, Intent.EXTRA_STREAM, Uri::class.java)
        ?.takeIf { it.scheme == ContentResolver.SCHEME_CONTENT }
}

/** A Wallet pass's type (#22), as the manifest's filters name it. */
internal const val PASS_TYPE = "application/vnd.apple.pkpass"

/** A bundle of Wallet passes' type (#22 slice 4), as the manifest's filters name it. */
internal const val PASS_BUNDLE_TYPE = "application/vnd.apple.pkpasses"

/**
 * The Wallet pass, or bundle of passes, opened with or shared to LoyScan (#22): a `VIEW`'s data, with or without a type
 * (the manifest's filter has matched it already, and a sender may give the URI alone), or a `SEND`'s stream of
 * [PASS_TYPE] or [PASS_BUNDLE_TYPE]. As for a picture, only a `content://` URI, and not an intent reopened from recents.
 * Which of the two it is, the reader tells by what the file holds.
 */
internal fun Intent.sharedPass(): Uri? {
    if (flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
    val uri = when {
        action == Intent.ACTION_VIEW -> data
        action == Intent.ACTION_SEND && (type == PASS_TYPE || type == PASS_BUNDLE_TYPE) -> IntentCompat.getParcelableExtra(this, Intent.EXTRA_STREAM, Uri::class.java)
        else -> null
    }
    return uri?.takeIf { it.scheme == ContentResolver.SCHEME_CONTENT }
}

/** Where a shared card's link points (#25), as the manifest's filter names it: `https://bdaniel.app/loyscan/add`. */
private const val CARD_LINK_HOST = "bdaniel.app"
private const val CARD_LINK_PATH = "/loyscan/add"

/**
 * A shared card's link opened with LoyScan (#25): its fragment, which holds the card, or `null` when it is not such a
 * link or was reopened from recents (handled when it arrived). A link without a card, or one over [MAX_FRAGMENT], is an
 * empty fragment, so LoyScan says it isn't a card rather than doing nothing or carrying it into the route (#25 review).
 */
internal fun Intent.sharedCardLink(): String? {
    if (action != Intent.ACTION_VIEW || flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
    val link = data ?: return null
    if (link.scheme != "https" || link.host != CARD_LINK_HOST || link.path != CARD_LINK_PATH) return null
    return link.encodedFragment?.takeIf { it.length <= MAX_FRAGMENT }.orEmpty()
}

/** The "Set as store logo" share target (#151): an alias of [ShareActivity] in the manifest. */
internal const val SHARE_AS_STORE_LOGO = "app.bdaniel.loyscan.ShareAsStoreLogo"

/**
 * The share came through "Set as store logo" (#151), not LoyScan's add-card target (#77): the share sheet starts the
 * alias it lists, so the intent names it.
 */
internal fun Intent.sharesAsStoreLogo(): Boolean = component?.className == SHARE_AS_STORE_LOGO

/**
 * Starts the same share (or opened pass, #22) in a new LoyScan task, with the file's read grant passed on. A share LoyScan was granted
 * nothing for can't be passed on: `startActivity` grants an `ACTION_SEND`'s stream itself and throws a
 * `SecurityException`, so that share is dropped and the open screen stays (seen on a device, #83).
 */
internal fun Intent.forwardToATaskOfItsOwn(context: Context, start: (Intent) -> Unit = context::startActivity) {
    // A "Set as store logo" share stays one (#151); any other goes to the share activity (#189).
    val target = component?.takeIf { it.className == SHARE_AS_STORE_LOGO }
        ?: ComponentName(context, ShareActivity::class.java)
    val forwarded = Intent(this)
        .setComponent(target)
        .setFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT or
                Intent.FLAG_GRANT_READ_URI_PERMISSION
        )
    try {
        start(forwarded)
    } catch (e: SecurityException) {
        Timber.w(e, "A shared picture or pass LoyScan has no grant for was dropped")
    }
}