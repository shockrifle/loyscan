package app.bdaniel.loyscan

import app.bdaniel.loyscan.ui.CardShareTest
import app.bdaniel.loyscan.PrivacyPolicyTest.Companion.POLICY_CLAIMS
import app.bdaniel.loyscan.PrivacyPolicyTest.Companion.policy
import app.bdaniel.loyscan.data.repository.DataStoreUserPreferencesRepositoryTest
import app.bdaniel.loyscan.testing.AppContentAnswer
import app.bdaniel.loyscan.testing.ListingClaim
import app.bdaniel.loyscan.testing.answerProblems
import app.bdaniel.loyscan.testing.headings
import app.bdaniel.loyscan.testing.linesOutsideBullets
import app.bdaniel.loyscan.testing.personalDetails
import app.bdaniel.loyscan.testing.policyText
import app.bdaniel.loyscan.testing.section
import app.bdaniel.loyscan.testing.tests
import app.bdaniel.loyscan.testing.testsNotNamedIn
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import org.junit.Test

/**
 * Play Console's App content answers in `play/app-content.md` (#75): the Data safety form, ads, app access, target
 * audience and category, the content rating questionnaire and the other declarations, as the owner types them in.
 * Every answer rests on privacy policy bullets and their tests; the answers no test can back are written out here,
 * read by hand. wiki/integrations/google-play.md → App content.
 */
class AppContentTest {

    // ---- The real answers ----

    @Test
    fun theAnswers_haveTheirSections() {
        assertThat(headings(answers())).containsExactly(
            "Data safety",
            "Ads",
            "App access",
            "Target audience and category",
            "Content rating",
            "Other declarations",
        ).inOrder()
    }

    @Test
    fun everyAnswer_restsOnPolicyBulletsAndNamedTests_orIsReadByHand() {
        assertWithMessage("APP_CONTENT_ANSWERS against $APP_CONTENT")
            .that(answerProblems(answers(), APP_CONTENT_ANSWERS, READ_BY_HAND, policy("en-US"), POLICY_CLAIMS)).isEmpty()
    }

    @Test
    fun theAnswers_sayNothingOutsideTheirBullets_butTheirTitleAndIntro() {
        assertThat(linesOutsideBullets(answers())).containsExactly(
            "# LoyScan's App content answers in Play Console",
            "What the owner enters under Play Console's App content, the Data safety form included. Every answer here " +
                "rests on the privacy policy; filling in the form is a step of its own.",
        ).inOrder()
    }

    @Test
    fun theAnswers_containNothingPersonal() {
        assertWithMessage("$APP_CONTENT").that(personalDetails(answers())).isEmpty()
    }

    @Test
    fun theTestsBehindTheAnswers_areNamedInTheAppContentSectionOfTheGooglePlayWikiPage() {
        val appContentSection = section(GOOGLE_PLAY_WIKI.readText().replace("\r\n", "\n"), "## App content")

        assertWithMessage("tests missing from $GOOGLE_PLAY_WIKI → App content")
            .that(testsNotNamedIn(appContentSection, APP_CONTENT_ANSWERS.flatMap { it.tests(POLICY_CLAIMS) }.distinct()))
            .isEmpty()
    }

    // ---- The rules, on snippets ----

    @Test
    fun anAnswersTests_areItsPolicyBulletsTests_thenItsOwn_eachOnce() {
        val answer = AppContentAnswer("Ads? No.", listOf("No ads.", "No network."), extraTests = listOf("P.c", "P.a"))

        assertThat(answer.tests(CLAIMS)).containsExactly("P.a", "P.b", "P.c").inOrder()
    }

    @Test
    fun answersThatMatchTheDocumentAndThePolicy_haveNoProblems() {
        assertThat(answerProblems(A_DOCUMENT, ANSWERS, listOf("Category: Tools."), A_POLICY, CLAIMS)).isEmpty()
    }

    @Test
    fun aBulletThatIsNeitherAnAnswerNorReadByHand_isAProblem() {
        assertThat(answerProblems(A_DOCUMENT, ANSWERS, emptyList(), A_POLICY, CLAIMS))
            .containsExactly("no answer for the bullet: Category: Tools.")
    }

    @Test
    fun anAnswerOrAHandReadLineThatIsNoBullet_isAProblem() {
        val document = "# Answers\n\n## Ads\n\nAds? No.\n"

        assertThat(answerProblems(document, ANSWERS, listOf("Category: Tools."), A_POLICY, CLAIMS)).containsExactly(
            "not in the answers: Ads? No.",
            "not in the answers: Category: Tools.",
        )
    }

    @Test
    fun aCitedBulletThatIsNotInThePolicy_orNoClaim_isAProblem() {
        val policy = "# Policy\n\n## Kept\n\n- No ads.\n\nNo network.\n"
        val claims = listOf(ListingClaim("No network.", listOf("P.b")))

        assertThat(answerProblems(A_DOCUMENT, ANSWERS, listOf("Category: Tools."), policy, claims)).containsExactly(
            "not a bullet of the policy: No network.",
            "no policy claim for: No ads.",
        )
    }

    @Test
    fun anAnswerWithNoTest_isAProblem() {
        val answers = listOf(AppContentAnswer("Ads? No.", emptyList()))

        assertThat(answerProblems(A_DOCUMENT, answers, listOf("Category: Tools."), A_POLICY, CLAIMS))
            .containsExactly("no test for: Ads? No.")
    }

    private companion object {
        /** The answers, from the module directory (the test's working directory). */
        val APP_CONTENT = File("../play/app-content.md")
        val GOOGLE_PLAY_WIKI = File("../wiki/integrations/google-play.md")

        fun answers() = policyText(APP_CONTENT.readText())

        // The policy bullets the answers cite, word for word as in the English policy.
        const val NO_INTERNET =
            "LoyScan has no internet access: it doesn't ask Android for it, so it can't send anything over the internet itself."
        const val NO_ACCOUNT_OR_ADS = "There is no account, no ads, no analytics and no crash reporting of LoyScan's own."
        const val SENT_TO_NO_ONE =
            "LoyScan itself doesn't send your cards to anyone: there is no LoyScan server, and no company gets them unless you turn on \"Back up to Google\" or share a card through another app."
        const val SHARE_A_CARD =
            "If you tap \"Share card\", LoyScan hands that one card (its store, number, barcode type and name; never its note or photos) to the app you pick, as a link; the card is in the part of the link a website never receives."
        const val PRIVATE_STORAGE = "All of it is kept in LoyScan's private storage on your phone."
        const val CLOUD_BACKUP_ONLY_IF_TURNED_ON =
            "Nothing from LoyScan goes to Google's cloud backup unless you turn on \"Back up to Google\" in Settings. Then Android copies your cards, photos, logos and settings to your Google account, under Google's privacy policy."
        const val EXPORT_TO_A_FILE =
            "You can export your cards, photos and logos to a file you choose; the file isn't encrypted, and importing one only adds cards."
        const val CAMERA_APP = "A photo of a card is taken with your camera app, which saves it straight into LoyScan's private storage."
        const val APP_LOCK =
            "If you turn on the app lock, LoyScan asks for your fingerprint, face or screen lock when you open it, and again after the time away you choose, and while your phone can ask, it hides LoyScan in recent apps and blocks screenshots; the widget still shows your cards' names."
        const val PICTURE_READ_ON_THE_PHONE = "A picture you pick or share to LoyScan is read for a barcode on your phone."
        const val LOGO_SEARCH =
            "\"Find a logo online\" opens your browser on a Google image search for the store's name. That search is between you and Google, under Google's privacy policy."

        /** Every answer a test can back, word for word, with the policy bullets it rests on and its own tests. */
        val APP_CONTENT_ANSWERS = listOf(
            AppContentAnswer(
                "Does your app collect or share any of the required user data types? No.",
                listOf(
                    NO_INTERNET, SENT_TO_NO_ONE, NO_ACCOUNT_OR_ADS, CLOUD_BACKUP_ONLY_IF_TURNED_ON, EXPORT_TO_A_FILE, CAMERA_APP,
                    PICTURE_READ_ON_THE_PHONE, LOGO_SEARCH, SHARE_A_CARD,
                ),
                // The export goes where the user picks, through Android's file picker: the user sends it, not LoyScan.
                SettingsScreenTest::class.tests(SettingsScreenTest::export_opensThePicker_onAFileNamedForToday_andSaysWhenItIsSaved),
            ),
            AppContentAnswer(
                "LoyScan itself handles cards, notes, photos and logos only on the phone, so they are not collected. If the user turns on \"Back up to Google\", Android copies them to the user's own Google account; the developer never gets them.",
                listOf(PRIVATE_STORAGE, NO_INTERNET, CLOUD_BACKUP_ONLY_IF_TURNED_ON),
            ),
            AppContentAnswer(
                "A card the user shares with \"Share card\" goes, as a link, to the app the user picks, and that app sends it: a transfer the user starts, which Play doesn't count as sharing.",
                listOf(NO_INTERNET, SHARE_A_CARD),
                // The share sheet hands the text to an app the user picks: the user sends it, not LoyScan (#25).
                CardShareTest::class.tests(CardShareTest::aShare_opensTheShareSheet_withTheTextAsPlainText),
            ),
            AppContentAnswer(
                "Does your app contain ads? No.",
                listOf(NO_ACCOUNT_OR_ADS),
                AppPermissionsTest::class.tests(AppPermissionsTest::theApp_doesNotDeclareTheAdvertisingId),
            ),
            AppContentAnswer(
                "Does your app use advertising ID? No.",
                listOf(NO_ACCOUNT_OR_ADS),
                AppPermissionsTest::class.tests(AppPermissionsTest::theApp_doesNotDeclareTheAdvertisingId),
            ),
            AppContentAnswer(
                "All functionality is available without special access: there is no login, membership or code. The app " +
                    "lock is off until the user turns it on, and then asks for the phone's own fingerprint, face or screen lock.",
                listOf(NO_ACCOUNT_OR_ADS, APP_LOCK),
                // A fresh app adds a card and opens it, with no sign-in on the way; the app lock starts off.
                AppNavigationTest::class.tests(AppNavigationTest::addingACardByHand_savesIt_opensIt_andBackReturnsToTheListWithIt) +
                    DataStoreUserPreferencesRepositoryTest::class.tests(
                        DataStoreUserPreferencesRepositoryTest::withNothingStored_theAppLockIsOff_andRelocksAfter30Seconds,
                    ),
            ),
            // A shared card is a link the user sends through another app: no users meet or exchange content in LoyScan (#25).
            AppContentAnswer("Can users interact with each other or exchange content? No.", listOf(NO_INTERNET, SENT_TO_NO_ONE, SHARE_A_CARD)),
            AppContentAnswer(
                "Does the app share the user's current physical location with other users? No.",
                listOf(NO_INTERNET),
                AppPermissionsTest::class.tests(AppPermissionsTest::theApp_doesNotAskForLocation),
            ),
            AppContentAnswer(
                "Can users buy digital goods in the app? No.",
                listOf(NO_INTERNET),
                AppPermissionsTest::class.tests(AppPermissionsTest::theApp_hasNoInAppBilling),
            ),
        )

        /** The answers no test can back: the owner's choices and what the app's content is, checked by reading. */
        val READ_BY_HAND = listOf(
            "Target age groups: 13 to 15, 16 to 17, and 18 and over.",
            "Could the app unintentionally appeal to children? No.",
            "App category: Tools.",
            "Category of the questionnaire: a utility or productivity app, not a game.",
            "Violence, sexuality, nudity, bad language, controlled substances or gambling: none.",
            "Government app: No.",
            "Financial features: None.",
            "Health features: None.",
            "News app: No.",
            "Privacy policy URL: still to be chosen, with where the policy is published.",
        )

        val CLAIMS = listOf(ListingClaim("No ads.", listOf("P.a")), ListingClaim("No network.", listOf("P.a", "P.b")))
        val ANSWERS = listOf(AppContentAnswer("Ads? No.", listOf("No ads.", "No network.")))
        val A_POLICY = "# Policy\n\n## Kept\n\n- No ads.\n- No network.\n"
        val A_DOCUMENT = "# Answers\n\nIntro.\n\n## Ads\n\n- Ads? No.\n\n## Category\n\n- Category: Tools.\n"
    }
}
