package app.bdaniel.loyscan

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import app.bdaniel.loyscan.data.share.MAX_FRAGMENT
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.junit.runner.RunWith

/** What LoyScan accepts as a shared picture (#77) or a Wallet pass (#22): the manifest's filters, and the intent it then reads. */
@RunWith(AndroidJUnit4::class)
class ShareIntentTest {

    private val packageManager = ApplicationProvider.getApplicationContext<android.content.Context>().packageManager

    @Test
    fun sharingOnePicture_resolvesToLoyScan() {
        for (type in listOf("image/png", "image/jpeg", "image/*")) {
            assertThat(resolves(Intent(Intent.ACTION_SEND).setType(type))).isTrue()
        }
    }

    @Test
    fun sharingOnePicture_alsoResolvesToSetAsStoreLogo() { // #151: a second share target
        for (type in listOf("image/png", "image/jpeg", "image/*")) {
            assertThat(resolves(Intent(Intent.ACTION_SEND).setType(type), SHARE_AS_STORE_LOGO)).isTrue()
        }
        assertThat(resolves(Intent(Intent.ACTION_SEND).setType("text/plain"), SHARE_AS_STORE_LOGO)).isFalse()
    }

    @Test
    fun aShareThroughSetAsStoreLogo_sharesAsAStoreLogo_andThePlainShareDoesNot() { // #151
        val asLogo = share().setComponent(ComponentName(context, SHARE_AS_STORE_LOGO))

        assertThat(asLogo.sharesAsStoreLogo()).isTrue()
        assertThat(asLogo.sharedPicture()).isEqualTo(Uri.parse(PICTURE))
        assertThat(share().sharesAsStoreLogo()).isFalse()
        assertThat(share().setComponent(ComponentName(context, ShareActivity::class.java)).sharesAsStoreLogo()).isFalse()
    }

    @Test
    fun aStoreLogoShareForwardedToALoyScanOfItsOwn_isStillAStoreLogoShare() { // #151, as #83
        val started = mutableListOf<Intent>()

        share().setComponent(ComponentName(context, SHARE_AS_STORE_LOGO)).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .forwardToATaskOfItsOwn(context, start = started::add)

        assertThat(started.single().sharesAsStoreLogo()).isTrue()
        assertThat(started.single().sharedPicture()).isEqualTo(Uri.parse(PICTURE))
    }

    @Test
    fun sharingAnythingElse_doesNotResolveToLoyScan() {
        assertThat(resolves(Intent(Intent.ACTION_SEND).setType("text/plain"))).isFalse()
        assertThat(resolves(Intent(Intent.ACTION_SEND_MULTIPLE).setType("image/png"))).isFalse()
        assertThat(resolves(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(PICTURE), "image/png"))).isFalse()
    }

    @Test
    fun bothActivities_useTheStandardLaunchMode() { // #83: no singleTop, so a share never replaces an open screen
        for (activity in listOf(MainActivity::class.java, ShareActivity::class.java)) {
            assertThat(packageManager.getActivityInfo(ComponentName(context, activity), 0).launchMode)
                .isEqualTo(ActivityInfo.LAUNCH_MULTIPLE)
        }
    }

    @Test
    fun aPictureShare_startsTheShareActivity_neverTheLaunchersMainActivity() { // #189
        val shared = Intent(Intent.ACTION_SEND).setType("image/png")

        assertThat(resolves(shared, ShareActivity::class.java.name)).isTrue()
        assertThat(resolves(shared, MainActivity::class.java.name)).isFalse()
    }

    @Test
    fun theLauncher_startsMainActivity_neverTheShareActivity() { // #189
        // A launcher's filter has no DEFAULT category, so it is queried without MATCH_DEFAULT_ONLY.
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

        assertThat(resolves(launcher, MainActivity::class.java.name, flags = 0)).isTrue()
        assertThat(resolves(launcher, ShareActivity::class.java.name, flags = 0)).isFalse()
    }

    @Test
    fun theShareActivity_hasNoTaskAffinity_soNeitherTheLauncherNorTheWidgetReachesAShareTask() { // #189
        // Seen on a device: with LoyScan's affinity, the launcher stacked a second LoyScan on a share left open, and
        // Back walked through the old share flow; a widget tap opened its card there.
        val share = packageManager.getActivityInfo(ComponentName(context, ShareActivity::class.java), 0)
        val main = packageManager.getActivityInfo(ComponentName(context, MainActivity::class.java), 0)

        assertThat(share.taskAffinity.orEmpty()).isEmpty()
        assertThat(main.taskAffinity).isEqualTo(context.packageName)
    }

    @Test
    fun everyShare_startsATaskOfItsOwn_whateverFlagsItsSenderSets() { // #189
        // Seen on a device: a share sent with NEW_TASK alone stacked on a share left open, and Back walked its flow.
        val share = packageManager.getActivityInfo(ComponentName(context, ShareActivity::class.java), 0)

        assertThat(share.documentLaunchMode).isEqualTo(ActivityInfo.DOCUMENT_LAUNCH_ALWAYS)
    }

    @Test
    fun aClosedShare_leavesNoEntryInRecents_whicheverTargetItCameThrough() { // #354
        // Seen on a device: closed on the app lock's screen, a share left an empty task in recents.
        for (target in listOf(ShareActivity::class.java.name, SHARE_AS_STORE_LOGO)) {
            val share = packageManager.getActivityInfo(ComponentName(context, target), 0)

            assertWithMessage(target).that(share.flags and ActivityInfo.FLAG_AUTO_REMOVE_FROM_RECENTS)
                .isEqualTo(ActivityInfo.FLAG_AUTO_REMOVE_FROM_RECENTS)
        }
    }

    @Test
    fun setAsStoreLogo_isAnAliasOfTheShareActivity() { // #151, #189: a logo share runs in a share task too
        val alias = packageManager.getActivityInfo(ComponentName(context, SHARE_AS_STORE_LOGO), 0)

        assertThat(alias.targetActivity).isEqualTo(ShareActivity::class.java.name)
    }

    @Test
    fun aShareForwardedToALoyScanOfItsOwn_isTheSameShare_inANewTask_withTheReadGrantPassedOn() { // #83
        val started = mutableListOf<Intent>()

        share().addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).forwardToATaskOfItsOwn(context, start = started::add)

        val forwarded = started.single()
        assertThat(forwarded.component?.className).isEqualTo(ShareActivity::class.java.name)
        assertThat(forwarded.sharedPicture()).isEqualTo(Uri.parse(PICTURE))
        assertThat(forwarded.flags).isEqualTo(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT or
                Intent.FLAG_GRANT_READ_URI_PERMISSION
        )
    }

    @Test
    fun aForwardedShareLoyScanHasNoGrantFor_isDropped_insteadOfCrashing() { // seen on a device: SecurityException
        share().forwardToATaskOfItsOwn(context, start = { throw SecurityException("no permission to $PICTURE") })
    }

    @Test
    fun aSharedPicture_isItsContentUri() {
        assertThat(share().sharedPicture()).isEqualTo(Uri.parse(PICTURE))
    }

    @Test
    fun aShareOfAnythingElse_isNoPicture() {
        assertThat(share(type = "text/plain").sharedPicture()).isNull()
        assertThat(share().setAction(Intent.ACTION_SEND_MULTIPLE).sharedPicture()).isNull()
        assertThat(Intent(Intent.ACTION_MAIN).sharedPicture()).isNull()
        assertThat(Intent(Intent.ACTION_SEND).setType("image/png").sharedPicture()).isNull() // no picture attached
    }

    @Test
    fun aFileUri_isNoPicture() { // only a content:// URI granted with the share; a file path could be the app's own
        assertThat(share(uri = "file:///data/data/app.bdaniel.loyscan/databases/loyscan.db").sharedPicture()).isNull()
    }

    @Test
    fun aShareReopenedFromRecents_isNoPicture() { // it was handled when it arrived
        val reopened = share().addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)

        assertThat(reopened.sharedPicture()).isNull()
    }

    @Test
    fun openingOrSharingAPass_resolvesToTheShareActivity_only() { // #22
        for (intent in listOf(viewPass(), sendPass())) {
            assertThat(resolves(intent)).isTrue()
            assertThat(resolves(intent, MainActivity::class.java.name)).isFalse()
            assertThat(resolves(intent, SHARE_AS_STORE_LOGO)).isFalse()
        }
    }

    @Test
    fun anOctetStreamFile_doesNotResolveToLoyScan() { // #22: by type only
        assertThat(resolves(viewPass(type = "application/octet-stream"))).isFalse()
        assertThat(resolves(sendPass(type = "application/octet-stream"))).isFalse()
    }

    @Test
    fun openingOrSharingAPassBundle_resolvesToTheShareActivity_only() { // #22 slice 4
        for (intent in listOf(viewPass(type = BUNDLE_TYPE), sendPass(type = BUNDLE_TYPE))) {
            assertThat(resolves(intent)).isTrue()
            assertThat(resolves(intent, MainActivity::class.java.name)).isFalse()
            assertThat(resolves(intent, SHARE_AS_STORE_LOGO)).isFalse()
        }
    }

    @Test
    fun anOpenedOrSharedBundle_isItsUri_butNotAtAFileUri_norFromRecents() { // #22 slice 4, as a single pass
        val file = Uri.parse("file:///data/data/app.bdaniel.loyscan/databases/loyscan.db")

        assertThat(viewPass(type = BUNDLE_TYPE).sharedPass()).isEqualTo(Uri.parse(PASS))
        assertThat(sendPass(type = BUNDLE_TYPE).sharedPass()).isEqualTo(Uri.parse(PASS))
        assertThat(Intent(Intent.ACTION_VIEW).setDataAndType(file, BUNDLE_TYPE).sharedPass()).isNull()
        assertThat(Intent(Intent.ACTION_SEND).setType(BUNDLE_TYPE).putExtra(Intent.EXTRA_STREAM, file).sharedPass()).isNull()
        assertThat(viewPass(type = BUNDLE_TYPE).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY).sharedPass()).isNull()
        assertThat(sendPass(type = BUNDLE_TYPE).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY).sharedPass()).isNull()
        assertThat(sendPass(type = BUNDLE_TYPE).sharedPicture()).isNull()
    }

    @Test
    fun aSharedBundleForwardedToALoyScanOfItsOwn_isTheSameBundle_withTheReadGrantPassedOn() { // #22 slice 4, as #83
        val started = mutableListOf<Intent>()

        sendPass(type = BUNDLE_TYPE).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).forwardToATaskOfItsOwn(context, start = started::add)

        val forwarded = started.single()
        assertThat(forwarded.component?.className).isEqualTo(ShareActivity::class.java.name)
        assertThat(forwarded.sharedPass()).isEqualTo(Uri.parse(PASS))
        assertThat(forwarded.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION).isNotEqualTo(0)
    }

    @Test
    fun anOpenedPass_isItsData_withOrWithoutAType() { // #22: a VIEW may carry the URI alone
        assertThat(viewPass().sharedPass()).isEqualTo(Uri.parse(PASS))
        assertThat(Intent(Intent.ACTION_VIEW).setData(Uri.parse(PASS)).sharedPass()).isEqualTo(Uri.parse(PASS))
    }

    @Test
    fun aSharedPass_isItsStream() { // #22
        assertThat(sendPass().sharedPass()).isEqualTo(Uri.parse(PASS))
    }

    @Test
    fun aPassIsNoPicture_andAPictureIsNoPass() { // #22
        assertThat(viewPass().sharedPicture()).isNull()
        assertThat(sendPass().sharedPicture()).isNull()
        assertThat(share().sharedPass()).isNull()
        assertThat(Intent(Intent.ACTION_MAIN).sharedPass()).isNull()
        assertThat(Intent(Intent.ACTION_SEND).setType(PASS_TYPE).sharedPass()).isNull() // nothing attached
    }

    @Test
    fun aPassAtAFileUri_isNoPass() { // #22, as a picture: a file path could be the app's own
        val file = Uri.parse("file:///data/data/app.bdaniel.loyscan/databases/loyscan.db")

        assertThat(Intent(Intent.ACTION_VIEW).setDataAndType(file, PASS_TYPE).sharedPass()).isNull()
        assertThat(Intent(Intent.ACTION_SEND).setType(PASS_TYPE).putExtra(Intent.EXTRA_STREAM, file).sharedPass()).isNull()
    }

    @Test
    fun aPassReopenedFromRecents_isNoPass() { // #22: it was handled when it arrived
        assertThat(viewPass().addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY).sharedPass()).isNull()
        assertThat(sendPass().addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY).sharedPass()).isNull()
    }

    @Test
    fun anOpenedPassForwardedToALoyScanOfItsOwn_isTheSamePass_withTheReadGrantPassedOn() { // #22, as #83
        val started = mutableListOf<Intent>()

        viewPass().addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).forwardToATaskOfItsOwn(context, start = started::add)

        val forwarded = started.single()
        assertThat(forwarded.component?.className).isEqualTo(ShareActivity::class.java.name)
        assertThat(forwarded.sharedPass()).isEqualTo(Uri.parse(PASS))
        assertThat(forwarded.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION).isNotEqualTo(0)
    }

    @Test
    fun aCardLink_resolvesToTheShareActivity_only() { // #25
        val link = Intent(Intent.ACTION_VIEW, Uri.parse(CARD_LINK)).addCategory(Intent.CATEGORY_BROWSABLE)

        assertThat(resolves(link)).isTrue()
        assertThat(resolves(link, MainActivity::class.java.name)).isFalse()
        assertThat(resolves(link, SHARE_AS_STORE_LOGO)).isFalse()
    }

    @Test
    fun aLinkToAnotherPathHostOrScheme_doesNotResolveToLoyScan() { // #25
        for (other in listOf(
            "https://bdaniel.app/loyscan/address#abc",
            "https://bdaniel.app/loyscan/add/more#abc",
            "https://bdaniel.app/add#abc",
            "https://example.com/loyscan/add#abc",
            "http://bdaniel.app/loyscan/add#abc",
        )) {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(other)).addCategory(Intent.CATEGORY_BROWSABLE)
            assertWithMessage(other).that(resolves(intent)).isFalse()
        }
    }

    @Test
    fun aCardLink_isItsFragment() { // #25
        assertThat(Intent(Intent.ACTION_VIEW, Uri.parse(CARD_LINK)).sharedCardLink()).isEqualTo("eyJ2IjoxfQ")
    }

    @Test
    fun aCardLinkWithoutItsCard_orOverTheCap_isAnEmptyCard_soLoyScanSaysItIsNotOne() { // #25 review: not dropped, nor carried
        assertThat(Intent(Intent.ACTION_VIEW, Uri.parse("https://bdaniel.app/loyscan/add")).sharedCardLink()).isEmpty()
        assertThat(Intent(Intent.ACTION_VIEW, Uri.parse("https://bdaniel.app/loyscan/add#")).sharedCardLink()).isEmpty()
        val oversize = "https://bdaniel.app/loyscan/add#" + "A".repeat(MAX_FRAGMENT + 1)
        assertThat(Intent(Intent.ACTION_VIEW, Uri.parse(oversize)).sharedCardLink()).isEmpty()
        val atTheCap = "https://bdaniel.app/loyscan/add#" + "A".repeat(MAX_FRAGMENT)
        assertThat(Intent(Intent.ACTION_VIEW, Uri.parse(atTheCap)).sharedCardLink()).hasLength(MAX_FRAGMENT)
    }

    @Test
    fun aLinkElsewhere_orReopenedFromRecents_isNoCardLink() { // #25
        assertThat(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/loyscan/add#eyJ2IjoxfQ")).sharedCardLink()).isNull()
        assertThat(Intent(Intent.ACTION_VIEW, Uri.parse("https://bdaniel.app/loyscan/addx#eyJ2IjoxfQ")).sharedCardLink()).isNull()
        assertThat(Intent(Intent.ACTION_SEND, Uri.parse(CARD_LINK)).sharedCardLink()).isNull()
        assertThat(Intent(Intent.ACTION_VIEW, Uri.parse(CARD_LINK)).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY).sharedCardLink())
            .isNull()
    }

    @Test
    fun aCardLinkForwardedToALoyScanOfItsOwn_isTheSameLink() { // #25, as #83
        val started = mutableListOf<Intent>()

        Intent(Intent.ACTION_VIEW, Uri.parse(CARD_LINK)).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .forwardToATaskOfItsOwn(context, start = started::add)

        val forwarded = started.single()
        assertThat(forwarded.component?.className).isEqualTo(ShareActivity::class.java.name)
        assertThat(forwarded.sharedCardLink()).isEqualTo("eyJ2IjoxfQ")
    }

    private fun viewPass(type: String = PASS_TYPE) = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(PASS), type)

    private fun sendPass(type: String = PASS_TYPE) = Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, Uri.parse(PASS))

    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    private fun share(type: String = "image/png", uri: String = PICTURE) =
        Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, Uri.parse(uri))

    private fun resolves(
        intent: Intent,
        activity: String = ShareActivity::class.java.name,
        flags: Int = PackageManager.MATCH_DEFAULT_ONLY,
    ) =
        packageManager.queryIntentActivities(intent.setPackage(context.packageName), flags)
            .any { it.activityInfo.name == activity }
}

private const val PICTURE = "content://media/picker/0/42"
private const val PASS = "content://downloads/my_downloads/7"
private const val CARD_LINK = "https://bdaniel.app/loyscan/add#eyJ2IjoxfQ"
private const val PASS_TYPE = "application/vnd.apple.pkpass"
private const val BUNDLE_TYPE = "application/vnd.apple.pkpasses"
