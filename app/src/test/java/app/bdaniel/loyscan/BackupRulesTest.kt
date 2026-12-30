package app.bdaniel.loyscan

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.xmlpull.v1.XmlPullParser
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

private const val ANDROID = "http://schemas.android.com/apk/res/android"

/**
 * The rules files Android reads beside the app's backup agent (#24, #71). A transfer to a new phone carries everything.
 * What goes to the user's Google account is the agent's choice (`LoyScanBackupAgentTest`): nothing until they turn it on.
 * The rules still count there: a restore checks them, and they are what would go if the manifest didn't name the agent.
 *
 * The app targets API 36, so Android 12+ reads `data_extraction_rules.xml` and Android 10–11 (minSdk 29) reads
 * `backup_rules.xml`. The two formats express "nothing to the cloud, everything to a new phone" differently:
 * 12+ has independent `<cloud-backup>` / `<device-transfer>` sections; 10–11 has one rule set, so device-only content
 * is an `<include requireFlags="deviceToDeviceTransfer">`, which also makes the whole file include-only.
 */
@RunWith(AndroidJUnit4::class)
class BackupRulesTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    /**
     * Every domain an `<include>`/`<exclude>` can name (https://developer.android.com/identity/data/autobackup#xml-include-exclude).
     * Including all of them (D2D-gated, on 10–11) carries all of it to a new phone. The app writes only in
     * `file`/`database` today, but pinning the full set keeps a future file written outside them from being left behind.
     */
    private val allDomains = setOf(
        "root", "file", "database", "sharedpref", "external",
        "device_root", "device_file", "device_database", "device_sharedpref",
    )

    @Test
    fun theManifest_allowsBackup_andPointsAndroidAtBothRulesFiles() { // #75: without them Android backs up everything
        // The rules files below mean nothing unless the manifest names them; with allowBackup false, a new phone would get
        // nothing either. Read from the app's manifest: a library's can't change these without tools:replace.
        val application = manifestApplication()

        assertThat(application["allowBackup"]).isEqualTo("true")
        assertThat(application["dataExtractionRules"]).isEqualTo("@xml/data_extraction_rules")
        assertThat(application["fullBackupContent"]).isEqualTo("@xml/backup_rules")
    }

    // --- Android 12+ : data_extraction_rules.xml ---

    @Test
    fun theManifest_namesTheBackupAgent_whichDecidesWhatGoesToTheCloud() {
        // Without the agent the rules below would send the cards to Google unasked; without fullBackupOnly Android would
        // ask the agent for key/value backups, which it doesn't make.
        val application = manifestApplication()

        assertThat(application["backupAgent"]).isEqualTo(".data.backup.LoyScanBackupAgent")
        assertThat(application["fullBackupOnly"]).isEqualTo("true")
    }

    @Test
    fun theManifest_keepsTheAppFromStartingForABackup() {
        // Started for a restore, the app would take the widget's update, which opens the database as it is replaced: a
        // risk to the restored cards and photos (#319).
        assertThat(manifestProperty("android.app.backup.PROPERTY_USE_RESTRICTED_BACKUP_MODE")).isEqualTo("true")
    }

    @Test
    fun theManifest_doesntRestoreANewerVersionsBackup() { // its database could have a schema this version can't open
        assertThat(manifestApplication()["restoreAnyVersion"]).isAnyOf(null, "false")
    }

    @Test
    fun cloudBackup_allowsOnlyTheDatabaseAndTheFiles() { // a restore from the cloud is refused anything else
        assertThat(rules(R.xml.data_extraction_rules, inside = "cloud-backup", tag = "include"))
            .containsExactly(Rule("database", ".", requireFlags = null), Rule("file", ".", requireFlags = null))
    }

    @Test
    fun cloudBackup_runsOnAPhoneWithoutEndToEndEncryption() { // #24: a phone with no screen lock is backed up too
        assertThat(attribute(R.xml.data_extraction_rules, of = "cloud-backup", name = "disableIfNoEncryptionCapabilities"))
            .isAnyOf(null, "false")
    }

    @Test
    fun deviceTransfer_carriesDatabasePrefsAndPhotos() { // a new phone gets everything
        // No <device-transfer> section (or one that excludes nothing) means D2D transfers all app data: the Room
        // database, the DataStore preferences and the card photos (all under the file/database domains).
        val excluded = rules(R.xml.data_extraction_rules, inside = "device-transfer", tag = "exclude").map { it.domain }
        assertThat(excluded).containsNoneOf("file", "database")
    }

    // --- Android 10–11 : backup_rules.xml (one rule set for cloud and D2D) ---

    @Test
    fun legacyRules_areIncludeOnlyAndEveryIncludeIsDeviceToDeviceOnly() {
        // Any <include> makes the file include-only (the default "back up everything" is dropped). Gating every include
        // with deviceToDeviceTransfer leaves the cloud with nothing but what the agent sends itself. A restore on these
        // versions doesn't look at the flag (LoyScanBackupAgentTest restores on both).
        val includes = rules(R.xml.backup_rules, inside = "full-backup-content", tag = "include")
        assertThat(includes).isNotEmpty()
        assertThat(includes.all { it.requireFlags?.contains("deviceToDeviceTransfer") == true }).isTrue()
    }

    @Test
    fun legacyRules_transferEveryDomainToANewPhone() {
        // Photos + DataStore prefs live in `file`, the Room db in `database`; carrying every domain matches 12+, where
        // the absent <device-transfer> section carries everything.
        val d2dDomains = rules(R.xml.backup_rules, inside = "full-backup-content", tag = "include")
            .filter { it.requireFlags?.contains("deviceToDeviceTransfer") == true && it.path == "." }
            .map { it.domain }
            .toSet()
        assertThat(d2dDomains).containsAtLeastElementsIn(allDomains)
    }

    /** The `android:` attributes of the app manifest's `<application>`, by local name. */
    private fun manifestApplication(): Map<String, String> {
        val application = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(File("src/main/AndroidManifest.xml"))
            .getElementsByTagName("application").item(0)
        val attributes = application.attributes
        return (0 until attributes.length).map { attributes.item(it) }
            .filter { it.namespaceURI == ANDROID }
            .associate { it.localName to it.nodeValue }
    }

    /** The value of the app manifest's `<property>` [name]; `null` without one. */
    private fun manifestProperty(name: String): String? {
        val properties = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(File("src/main/AndroidManifest.xml")).getElementsByTagName("property")
        return (0 until properties.length).map { properties.item(it).attributes }
            .firstOrNull { it.getNamedItemNS(ANDROID, "name").nodeValue == name }
            ?.getNamedItemNS(ANDROID, "value")?.nodeValue
    }

    /** The attribute [name] of the first [of] element in the rules file [xml]; `null` without it. Fails without the element. */
    private fun attribute(xml: Int, of: String, name: String): String? {
        val parser = context.resources.getXml(xml)
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.START_TAG && parser.name == of) return parser.getAttributeValue(null, name)
        }
        throw AssertionError("no <$of>")
    }

    private data class Rule(val domain: String?, val path: String?, val requireFlags: String?)

    /** Every [tag] element (`include` / `exclude`) directly inside the [inside] element of the rules file [xml]. */
    private fun rules(xml: Int, inside: String, tag: String): List<Rule> {
        val parser = context.resources.getXml(xml)
        val found = mutableListOf<Rule>()
        val open = ArrayDeque<String>()
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> {
                    if (parser.name == tag && open.lastOrNull() == inside) {
                        found += Rule(
                            domain = parser.getAttributeValue(null, "domain"),
                            path = parser.getAttributeValue(null, "path"),
                            requireFlags = parser.getAttributeValue(null, "requireFlags"),
                        )
                    }
                    open.addLast(parser.name)
                }
                XmlPullParser.END_TAG -> open.removeLast()
            }
        }
        return found
    }
}
