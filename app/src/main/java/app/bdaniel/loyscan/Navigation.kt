package app.bdaniel.loyscan

import androidx.compose.runtime.Immutable
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.toRoute
import app.bdaniel.loyscan.data.pass.BundledPass
import app.bdaniel.loyscan.data.pass.PassDetails
import app.bdaniel.loyscan.data.share.CardLink
import app.bdaniel.loyscan.domain.BarcodeFormat
import app.bdaniel.loyscan.domain.ScannedBarcode
import kotlinx.serialization.Serializable

@Serializable
object CardList

@Immutable
data class CardListDirections(
    /** Opens the card, and says whether it did: not from a list that is no longer current (#69). */
    val toCard: (id: String, color: String) -> Boolean,
    val toAddCard: () -> Unit,
    /** Edits the card [id] of the store [storeId] (#7: one card selected). */
    val toEditCard: (id: String, storeId: String) -> Unit,
    /** The Settings screen (#19): backup and restore, and About. */
    val toSettings: () -> Unit,
)

/**
 * Only while [list], its own entry, is current: a second tap before the next screen covers it opens nothing (#69). An
 * edit opens the card's form over the list; saving it opens the card, as an edit from the card does.
 */
fun NavController.cardListDirections(list: NavBackStackEntry) = CardListDirections(
    toCard = { id, color ->
        whileCurrent(list) { navigate(Detail(id, color)) }
    },
    toAddCard = { whileCurrent(list) { navigate(StorePicker()) } },
    toEditCard = { id, storeId -> whileCurrent(list) { navigate(CardForm(storeId, cardId = id)) } },
    toSettings = { whileCurrent(list) { navigate(Settings) } },
)

/** Backup and restore of the cards, and About (#19). */
@Serializable
object Settings

@Immutable
data class SettingsDirections(val toBack: () -> Unit, val toAbout: () -> Unit)

/** Only while [settings], its own entry, is current: a second tap opens one About screen, and Back leaves once (#69). */
fun NavController.settingsDirections(settings: NavBackStackEntry) = SettingsDirections(
    toBack = { whileCurrent(settings) { navigateUp() } },
    toAbout = { whileCurrent(settings) { navigate(About) } },
)

/** The app's name and version, and that it isn't affiliated with the retailers whose cards it stores (#150). */
@Serializable
object About

@Immutable
data class AboutDirections(val toBack: () -> Unit)

/** Only while [about], its own entry, is current: a second tap on Back leaves Settings in place (#69). */
fun NavController.aboutDirections(about: NavBackStackEntry) = AboutDirections(
    toBack = { whileCurrent(about) { navigateUp() } },
)


/**
 * One card. [countUse] is false when it opens right after being added or edited, which isn't a use at a till. [added]
 * is true right after adding it: the card offers to add another (#6).
 */
@Serializable
data class Detail(val cardId: String, val color: String, val countUse: Boolean = true, val added: Boolean = false)

@Immutable
data class DetailDirections(
    val toBack: () -> Unit,
    val toEdit: (cardId: String, storeId: String) -> Unit,
    /** "Add another" on a card just added (#6). */
    val toAddCard: () -> Unit,
)

/**
 * Only while [card], its own entry, is current: after a delete (#65), and for a second tap on Edit (#69) or "Add
 * another". Another card is added from the picker over this one, so back from the picker returns to it.
 */
fun NavController.detailDirections(card: NavBackStackEntry) = DetailDirections(
    toBack = { whileCurrent(card) { navigateUp() } },
    toEdit = { cardId, storeId -> whileCurrent(card) { navigate(CardForm(storeId, cardId = cardId)) } },
    toAddCard = { whileCurrent(card) { navigate(StorePicker()) } },
)


/**
 * First step of adding a card (#6): which store it is for. Started from a shared picture (#77), it holds what the
 * picture gave: its barcode, [scannedContent] and [scannedFormat], or [manualEntry] when it gave none and the number is
 * typed by hand. Either way the store's card form follows it, without the scanner.
 */
@Serializable
data class StorePicker(
    val scannedContent: String? = null,
    val scannedFormat: BarcodeFormat? = null,
    val manualEntry: Boolean = false,
    /** A staged picture shared to LoyScan as a store logo (#151): the picker asks which store it is for. */
    val logoPicture: String? = null,
    /** A Wallet pass's issuer, for "Other card"'s new store (#22 slice 2). */
    val passName: String? = null,
    /** A Wallet pass's colour as `#RRGGBB`, for "Other card"'s new store, as its nearest custom-store colour (#22). */
    val passColor: String? = null,
    /** A Wallet pass's label for the card, whatever store is picked (#22 slice 2). */
    val passLabel: String? = null,
    /** A Wallet pass's logo, a stored logo file, for "Other card"'s new store only (#22 slice 3). */
    val passLogo: String? = null,
)

@Immutable
data class StorePickerDirections(
    val toStore: (storeId: String) -> Unit,
    val toCustomStore: () -> Unit,
    /** Edits the custom store [storeId] (#53). */
    val toEditStore: (storeId: String) -> Unit,
    val toBack: () -> Unit,
    /** Opens the logo screen of the catalogue store [storeId] (#151). */
    val toStoreLogo: (storeId: String) -> Unit,
)

/**
 * A store opens its scanner, or for a shared picture its card form (#77). "Other card" opens the scanner for a new store
 * (#188: scan first), or carries the shared picture's barcode, or the number to be typed by hand, straight on to the
 * new-store form. Only while [picker], its own entry, is current: a second tap opens nothing (#66, #69).
 */
fun NavController.storePickerDirections(picker: NavBackStackEntry) = StorePickerDirections(
    toStore = { storeId ->
        whileCurrent(picker) {
            val route = picker.toRoute<StorePicker>()
            if (route.logoPicture != null) {
                // A picture shared as a store logo (#151): the store's logo screen crops it, and Back returns to the list.
                navigate(StoreLogo(storeId, picture = route.logoPicture)) { popUpTo<StorePicker> { inclusive = true } }
            } else {
                navigate(addCardStep(storeId, route.scannedContent, route.scannedFormat, route.manualEntry, route.passLabel))
            }
        }
    },
    toCustomStore = {
        whileCurrent(picker) {
            val route = picker.toRoute<StorePicker>()
            if (route.scannedContent == null && !route.manualEntry) {
                navigate(Scanner(storeId = null))
            } else {
                navigate(
                    CustomStore(
                        scannedContent = route.scannedContent, scannedFormat = route.scannedFormat, manualEntry = route.manualEntry,
                        passName = route.passName, passColor = route.passColor, passLabel = route.passLabel, passLogo = route.passLogo,
                    )
                )
            }
        }
    },
    toEditStore = { storeId -> whileCurrent(picker) { navigate(CustomStore(storeId)) } },
    toBack = { whileCurrent(picker) { navigateUp() } },
    toStoreLogo = { storeId -> whileCurrent(picker) { navigate(StoreLogo(storeId)) } },
)

/**
 * A store's logo (#151): the user's own picture, shown on every card of the store. Reached from the store picker (a
 * catalogue store) or a custom store's edit form.
 */
@Serializable
data class StoreLogo(
    val storeId: String,
    /** A staged picture the screen opens its crop on once (#151: shared to LoyScan as a store logo). */
    val picture: String? = null,
)

@Immutable
data class StoreLogoDirections(val toBack: () -> Unit)

/** Back to the picker or the form, only while [logo], the screen's own entry, is current (#66). */
fun NavController.storeLogoDirections(logo: NavBackStackEntry) = StoreLogoDirections(
    toBack = { whileCurrent(logo) { navigateUp() } },
)


/**
 * "Other card": a store that isn't listed, created after the scan (#188) and before its card is added. With [storeId],
 * edits that custom store (#53). [scannedContent] and [scannedFormat] are the scan the card form gets, from the new
 * store's scanner or a shared picture (#77); [manualEntry] says its number is typed by hand instead.
 */
@Serializable
data class CustomStore(
    val storeId: String? = null,
    val scannedContent: String? = null,
    val scannedFormat: BarcodeFormat? = null,
    val manualEntry: Boolean = false,
    /** A Wallet pass's issuer, the new store's opening name (#22 slice 2). */
    val passName: String? = null,
    /** A Wallet pass's colour as `#RRGGBB`; the new store opens with the custom-store colour nearest it (#22). */
    val passColor: String? = null,
    /** A Wallet pass's label, for the card form after this one (#22 slice 2). */
    val passLabel: String? = null,
    /**
     * A Wallet pass's logo, a stored logo file the new store opens with (#22 slice 3). The form doesn't own it: leaving
     * deletes nothing, so "Other card" again has it, and Create gives the store a copy. The sweep deletes it a day later.
     */
    val passLogo: String? = null,
)

@Immutable
data class CustomStoreDirections(
    /** Opens the created store's card form; it doesn't suggest again the stores [passedOver] on the form (#188). */
    val onCreated: (storeId: String, passedOver: List<String>) -> Unit,
    /**
     * Opens the card form of [storeId], a store the new-store form suggests (#188), with the scan, in place of the form;
     * [passedOver] are the stores the form suggested for the scan and the user didn't pick, as for [onCreated].
     */
    val useStore: (storeId: String, passedOver: List<String>) -> Unit,
    val toBack: () -> Unit,
    /** Opens the logo screen of the edited store [storeId] over the form (#151). */
    val toStoreLogo: (storeId: String) -> Unit,
)

/**
 * The created store's card form, or a suggested store's (#188), with the scan or for a number typed by hand (the scan
 * came first), replaces the form, so back returns to the picker, where a new store is listed. Only while [form], the
 * form's own entry, is current: a save or delete that ends after Back leaves the user there (#65).
 */
fun NavController.customStoreDirections(form: NavBackStackEntry): CustomStoreDirections {
    val toCardForm: (String, List<String>) -> Unit = { storeId, passedOver ->
        whileCurrent(form) {
            val route = form.toRoute<CustomStore>()
            val cardForm = CardForm(storeId, scannedContent = route.scannedContent, scannedFormat = route.scannedFormat, passedOver = passedOver, passLabel = route.passLabel)
            navigate(cardForm) {
                popUpTo<CustomStore> { inclusive = true }
            }
        }
    }
    return CustomStoreDirections(
        onCreated = toCardForm,
        useStore = toCardForm,
        toBack = { whileCurrent(form) { navigateUp() } },
        toStoreLogo = { storeId -> whileCurrent(form) { navigate(StoreLogo(storeId)) } },
    )
}


/** Scans the card being added for the store [storeId], or for a store not created yet when it is `null` (#188). */
@Serializable
data class Scanner(val storeId: String? = null)

@Immutable
data class ScannerDirections(
    val onScanned: (ScannedBarcode) -> Unit,
    val toManualEntry: () -> Unit,
    val toBack: () -> Unit
)

/**
 * A scan, or "enter manually", replaces the scanner with the card form, or for a new store ([storeId] `null`) with the
 * new-store form (#188), so back from the form returns to the picker.
 * Only while [scanner], its own entry, is current: a frame decoded after Back leaves the user on the picker (#68).
 */
fun NavController.scannerDirections(storeId: String?, scanner: NavBackStackEntry) = ScannerDirections(
    onScanned = { barcode ->
        whileCurrent(scanner) {
            val next = barcode.sharedCardLink()
                ?: if (storeId == null) CustomStore(scannedContent = barcode.content, scannedFormat = barcode.format)
                else CardForm(storeId, scannedContent = barcode.content, scannedFormat = barcode.format)
            navigate(next) {
                popUpTo<Scanner> { inclusive = true }
            }
        }
    },
    toManualEntry = {
        whileCurrent(scanner) {
            navigate(if (storeId == null) CustomStore(manualEntry = true) else CardForm(storeId)) {
                popUpTo<Scanner> { inclusive = true }
            }
        }
    },
    toBack = { whileCurrent(scanner) { navigateUp() } }
)


/**
 * Last step of adding a card for the store [storeId]: label and number. [scannedContent] and [scannedFormat] are set
 * when the number comes from a scan. With [cardId], the form edits that card of [storeId] instead (#8).
 */
@Serializable
data class CardForm(
    val storeId: String,
    val scannedContent: String? = null,
    val scannedFormat: BarcodeFormat? = null,
    val cardId: String? = null,
    /** Stores the new-store form suggested for the scan and the user passed over (#188); this form doesn't suggest them. */
    val passedOver: List<String> = emptyList(),
    /**
     * A new card's opening label: a Wallet pass's (#22 slice 2). Not named `label`: a route's arguments share the
     * saved state with the form's own keys, and the form's typed label is `label`.
     */
    val passLabel: String? = null,
    /** A new card's opening number, typed, and its type: a shared card's (#25). A shared scan is [scannedContent]. */
    val sharedNumber: String? = null,
    val sharedFormat: BarcodeFormat? = null,
    /**
     * A shared card's store this phone lacks ([app.bdaniel.loyscan.data.share.SharedStore.toRoute]), made under
     * [storeId] when the card is saved, not before (#349); `null` for a store that is here.
     */
    val sharedStore: String? = null,
)

@Immutable
data class CardFormDirections(
    val toCard: (id: String, color: String) -> Unit,
    val toBack: () -> Unit
)

/**
 * The saved card opens in place of the whole add-card flow, so back from it returns to the list; a new card offers to
 * add another (#6). An edited card opens in place of the card and its form, in its store's current colour (#8). Only
 * while [form], the form's own entry, is current: after Back during the save, the user stays where Back took them,
 * even on a form opened since (#64).
 */
fun NavController.cardFormDirections(form: NavBackStackEntry) = CardFormDirections(
    toCard = { id, color ->
        whileCurrent(form) {
            val added = form.toRoute<CardForm>().cardId == null
            navigate(Detail(id, color, countUse = false, added = added)) {
                popUpTo<CardList>()
            }
        }
    },
    toBack = { whileCurrent(form) { navigateUp() } }
)


/**
 * After the store: its scanner, or the card form with a shared picture's barcode ([scannedContent], [scannedFormat])
 * or, with [manualEntry], for a number typed by hand (#77); a Wallet pass's [passLabel] goes with it (#22).
 */
private fun addCardStep(
    storeId: String,
    scannedContent: String?,
    scannedFormat: BarcodeFormat?,
    manualEntry: Boolean,
    passLabel: String?,
): Any =
    when {
        scannedContent != null -> CardForm(storeId, scannedContent = scannedContent, scannedFormat = scannedFormat, passLabel = passLabel)
        manualEntry -> CardForm(storeId, passLabel = passLabel)
        else -> Scanner(storeId)
    }


/**
 * Opens the card [cardId] (its store colour [color]) from the home-screen widget (#11), in place of whatever was open
 * above the list, so Back from it returns to the list (#213). A tap for the card already on top leaves it as it is.
 * Not `launchSingleTop`: over another card's screen it kept that entry, with its view model still showing the other
 * card, and only updated the entry's arguments (#213). As from the list, the card counts a use once it has stayed open for
 * 2 s (#292).
 */
fun NavController.openCard(cardId: String, color: String) {
    val top = currentBackStackEntry
    if (top != null && top.destination.hasRoute<Detail>() && top.toRoute<Detail>().cardId == cardId) return
    navigate(Detail(cardId, color)) {
        popUpTo<CardList>()
    }
}


/**
 * A card link scanned as a QR code (#25 slice 2), as the shared card it opens; `null` for any other scan, a link in another
 * format included. The scanner's and a shared picture's directions open it in place of themselves, so the card's form
 * then sits where the scan's form or picker would have.
 */
private fun ScannedBarcode.sharedCardLink(): SharedLink? =
    if (format == BarcodeFormat.QR_CODE) CardLink.fragmentIn(content)?.let(::SharedLink) else null

/** A picture shared to LoyScan (#77), at the `content://` [uri] granted with the share, read before the store is picked. */
@Serializable
data class SharedPicture(val uri: String)

@Immutable
data class SharedFileDirections(
    val onScanned: (ScannedBarcode) -> Unit,
    val toManualEntry: () -> Unit,
    val toBack: () -> Unit,
)

/** Starts adding a card from a shared picture (#77) over the list, in place of whatever was open above it. */
fun NavController.openSharedPicture(uri: String) {
    navigate(SharedPicture(uri)) {
        popUpTo<CardList>()
    }
}

/**
 * The store picker replaces the shared picture, holding its barcode, or without one for a number typed by hand, so back
 * from the picker returns to the list. Only while [shared], its own entry, is current: a picture read after Back
 * leaves the user on the list.
 */
fun NavController.sharedPictureDirections(shared: NavBackStackEntry) = sharedFileDirections<SharedPicture>(shared)

/** A shared picture's directions (#77): the store picker replaces its screen, a [T] route, at [shared]. */
private inline fun <reified T : Any> NavController.sharedFileDirections(shared: NavBackStackEntry) = SharedFileDirections(
    onScanned = { barcode ->
        whileCurrent(shared) {
            navigate(barcode.sharedCardLink() ?: StorePicker(scannedContent = barcode.content, scannedFormat = barcode.format)) {
                popUpTo<T> { inclusive = true }
            }
        }
    },
    toManualEntry = {
        whileCurrent(shared) {
            navigate(StorePicker(manualEntry = true)) {
                popUpTo<T> { inclusive = true }
            }
        }
    },
    toBack = { whileCurrent(shared) { navigateUp() } },
)


/** A Wallet pass opened with or shared to LoyScan (#22), at the `content://` [uri] granted with it, read before the store is picked. */
@Serializable
data class SharedPass(val uri: String)

/** Starts adding a card from a Wallet pass (#22) over the list, in place of whatever was open above it. */
fun NavController.openSharedPass(uri: String) {
    navigate(SharedPass(uri)) {
        popUpTo<CardList>()
    }
}

@Immutable
data class SharedPassDirections(
    val onScanned: (ScannedBarcode, PassDetails) -> Unit,
    val toManualEntry: (PassDetails) -> Unit,
    val toBundledPass: (BundledPass) -> Unit,
    val toBack: () -> Unit,
)

/**
 * As a shared picture's ([sharedPictureDirections]): the store picker replaces the pass, at [shared], holding its barcode
 * or for a number typed by hand, and the pass's details for the forms after it (#22 slice 2). A pass picked from a
 * bundle's list (#22 slice 4) goes on the same way, but above the list, so Back from the picker returns to it.
 */
fun NavController.sharedPassDirections(shared: NavBackStackEntry): SharedPassDirections {
    fun StorePicker.with(details: PassDetails) =
        copy(passName = details.name, passColor = details.color, passLabel = details.label, passLogo = details.logo)
    return SharedPassDirections(
        onScanned = { barcode, details ->
            whileCurrent(shared) {
                navigate(StorePicker(scannedContent = barcode.content, scannedFormat = barcode.format).with(details)) {
                    popUpTo<SharedPass> { inclusive = true }
                }
            }
        },
        toManualEntry = { details ->
            whileCurrent(shared) {
                navigate(StorePicker(manualEntry = true).with(details)) {
                    popUpTo<SharedPass> { inclusive = true }
                }
            }
        },
        toBundledPass = { pass ->
            whileCurrent(shared) {
                navigate(
                    pass.barcode?.let { StorePicker(scannedContent = it.content, scannedFormat = it.format) }
                        ?.with(pass.details)
                        ?: StorePicker(manualEntry = true).with(pass.details),
                )
            }
        },
        toBack = { whileCurrent(shared) { navigateUp() } },
    )
}


/** A shared card's link opened in LoyScan (#25): the link's [fragment], the card. */
@Serializable
data class SharedLink(val fragment: String)

@Immutable
data class SharedLinkDirections(
    val toCardForm: (CardForm) -> Unit,
    val toBack: () -> Unit,
)

/** Starts adding a shared card (#25) over the list, in place of whatever was open above it, as a Wallet pass does. */
fun NavController.openSharedLink(fragment: String) {
    navigate(SharedLink(fragment)) {
        popUpTo<CardList>()
    }
}

/** The card form replaces the link, so Back from it returns to the list (#25). */
fun NavController.sharedLinkDirections(shared: NavBackStackEntry) = SharedLinkDirections(
    toCardForm = { form ->
        whileCurrent(shared) {
            navigate(form) {
                popUpTo<SharedLink> { inclusive = true }
            }
        }
    },
    toBack = { whileCurrent(shared) { navigateUp() } },
)

/** A picture shared to LoyScan as a store logo (#151), at the `content://` [uri] granted with the share. */
@Serializable
data class SharedLogo(val uri: String)

@Immutable
data class SharedLogoDirections(
    val onStaged: (staged: String) -> Unit,
    val toBack: () -> Unit,
)

/** Starts setting a store logo from a shared picture (#151) over the list, in place of whatever was open above it. */
fun NavController.openSharedLogo(uri: String) {
    navigate(SharedLogo(uri)) {
        popUpTo<CardList>()
    }
}

/**
 * Once the picture is copied in, the store picker asks which store it is for, in place of [shared], so Back returns
 * to the list. Only while [shared], its own entry, is current: a copy that ends after Back leaves the user there.
 */
fun NavController.sharedLogoDirections(shared: NavBackStackEntry) = SharedLogoDirections(
    onStaged = { staged ->
        whileCurrent(shared) {
            navigate(StorePicker(logoPicture = staged)) {
                popUpTo<SharedLogo> { inclusive = true }
            }
        }
    },
    toBack = { whileCurrent(shared) { navigateUp() } },
)


/**
 * Whether this screen is part of something the user hasn't finished, so a share's task stays in recents (#85): every
 * screen but the card list and a card. Settings counts, as an import may be running there, and so does About above it.
 * A logo screen opened on a shared picture can be finished too: `AppNavigation` asks its [StoreLogoState.unfinished].
 */
fun NavBackStackEntry.holdsAnUnfinishedFlow(): Boolean =
    !destination.hasRoute<CardList>() && !destination.hasRoute<Detail>()


/**
 * Navigates only while [entry] is the current screen. Every direction goes through it. A screen still runs its effects
 * and takes taps while it animates out after Back, or until the next screen covers it, so a write that ends, a scan
 * decoded late or a second tap would otherwise navigate from wherever the first navigation went (#64, #65, #66, #68,
 * #69).
 */
private inline fun NavController.whileCurrent(entry: NavBackStackEntry, navigation: () -> Unit): Boolean {
    val current = currentBackStackEntry == entry
    if (current) navigation()
    return current
}
