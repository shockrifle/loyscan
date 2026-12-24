package app.bdaniel.loyscan.data.share

import app.bdaniel.loyscan.domain.BarcodeFormat
import app.bdaniel.loyscan.domain.LoyaltyCard
import app.bdaniel.loyscan.domain.cardnumber.CardNumberRule
import app.bdaniel.loyscan.testing.aLoyaltyCard
import app.bdaniel.loyscan.testing.aStore
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Test
import java.time.Instant
import java.util.Base64

/** The link a shared card travels in (#25): `wiki/decisions/2026-12-24-shared-card-link.md`. */
class CardLinkTest {

    private val rule = CardNumberRule(id = "example", format = BarcodeFormat.CODE_128, minLength = 4, maxLength = 4, prefix = "99")
    private val catalogueStore = aStore(id = "hu-example", name = "Example", color = "#112233", cardNumberRule = rule,
        defaultBarcodeFormat = BarcodeFormat.EAN_13)
    private val customStore = aStore(id = "0b7e5b1c-3f0e-4c11-9f43-2a6d2f1c9e01", name = "My Gym", color = "#AA0011",
        isCustom = true, cardNumberRule = null, defaultBarcodeFormat = BarcodeFormat.QR_CODE)

    @Test
    fun aCatalogueCard_typed_readsBackAsTheSameCard() {
        assertRoundTrip(aLoyaltyCard(store = catalogueStore, label = "Mine", number = "1234", barcodeFormat = BarcodeFormat.CODE_128))
    }

    @Test
    fun aCatalogueCard_scanned_readsBackAsTheSameCard() {
        val gs1 = "01095011010209171719050810ABCD1234\u001D2110"
        assertRoundTrip(aLoyaltyCard(store = catalogueStore, number = gs1, scannedFormat = BarcodeFormat.GS1_128))
    }

    @Test
    fun aCustomStoreCard_typed_readsBackAsTheSameCard() {
        assertRoundTrip(aLoyaltyCard(store = customStore, label = "Évi's card", number = "AB-77", barcodeFormat = BarcodeFormat.CODE_39))
    }

    @Test
    fun aCustomStoreCard_scanned_readsBackAsTheSameCard() {
        assertRoundTrip(aLoyaltyCard(store = customStore, number = "https://example.com/m/42", scannedFormat = BarcodeFormat.QR_CODE))
    }

    @Test
    fun theLink_isTheAddPage_withTheCardOnlyInItsFragment() {
        val link = CardLink.of(aLoyaltyCard(store = catalogueStore, label = "Mine", number = "1234"))!!

        assertThat(link).startsWith("https://bdaniel.app/loyscan/add#")
        assertThat(link.substringBefore('#')).isEqualTo("https://bdaniel.app/loyscan/add")
    }

    @Test
    fun theLink_carriesNoNotePhotosUsageLogoNorIds_butTheStoresId() {
        val card = aLoyaltyCard(
            store = customStore.copy(logo = "logo-1"), label = "Mine", number = "1234",
            barcodeFormat = BarcodeFormat.CODE_128, note = "PIN 1234", frontPhotoPath = "front-1",
            backPhotoPath = "back-1", showPhotoOnList = true, showPhotoOnWidget = true, useCount = 7,
            lastUsedAt = Instant.parse("2026-12-01T10:00:00Z"),
        )

        val json = Json.parseToJsonElement(String(Base64.getUrlDecoder().decode(CardLink.of(card)!!.substringAfter('#')))).jsonObject

        assertThat(json.keys).containsExactly("v", "store", "label", "number", "barcodeFormat")
        assertThat(json.getValue("store").jsonObject.keys).containsExactly("id", "custom", "name", "color", "format")
    }

    @Test
    fun aScannedCardLink_isItsFragment() { // #25 slice 2
        assertThat(CardLink.fragmentIn("https://bdaniel.app/loyscan/add#eyJ2IjoxfQ")).isEqualTo("eyJ2IjoxfQ")
        assertThat(CardLink.fragmentIn("https://bdaniel.app/loyscan/add#Ab-_09")).isEqualTo("Ab-_09")
    }

    @Test
    fun aScannedCardLinkWithNothingAfterItsHash_isAnEmptyCard_soLoyScanSaysItIsNotOne() { // #25 slice 2
        assertThat(CardLink.fragmentIn("https://bdaniel.app/loyscan/add#")).isEqualTo("")
    }

    @Test
    fun scannedTextThatIsNotExactlyACardLink_isNone() { // #25 slice 2: it goes on to the store picker
        listOf(
            "https://bdaniel.app/loyscan/add", // the page, no card
            "https://bdaniel.app/loyscan/add#eyJ2IjoxfQ\n", // a trailing newline
            "https://bdaniel.app/loyscan/add#eyJ2 IjoxfQ", // a space
            " https://bdaniel.app/loyscan/add#eyJ2IjoxfQ",
            "HTTPS://BDANIEL.APP/loyscan/add#eyJ2IjoxfQ", // not as LoyScan writes it
            "http://bdaniel.app/loyscan/add#eyJ2IjoxfQ",
            "https://bdaniel.app/loyscan/add/#eyJ2IjoxfQ",
            "https://bdaniel.app/loyscan/add?x=1#eyJ2IjoxfQ",
            "https://example.com/loyscan/add#eyJ2IjoxfQ",
            "https://example.com/m/42",
            "1234567890",
        ).forEach { assertWithMessage(it).that(CardLink.fragmentIn(it)).isNull() }
    }

    @Test
    fun aHandWrittenLink_readsAsItsCard() {
        // {"v":1,"store":{"id":"hu-example","custom":false,"name":"Example","color":"#112233","format":"EAN_13",
        // "rule":{"id":"example","format":"CODE_128","minLength":4,"maxLength":4,"prefix":"99"}},"label":"Mine",
        // "number":"1234","barcodeFormat":"CODE_128"}, base64url without padding, encoded outside the app.
        val fragment = "eyJ2IjoxLCJzdG9yZSI6eyJpZCI6Imh1LWV4YW1wbGUiLCJjdXN0b20iOmZhbHNlLCJuYW1lIjoiRXhhbXBsZSIsImNvbG9yIjoi" +
            "IzExMjIzMyIsImZvcm1hdCI6IkVBTl8xMyIsInJ1bGUiOnsiaWQiOiJleGFtcGxlIiwiZm9ybWF0IjoiQ09ERV8xMjgiLCJtaW5MZW5ndGgi" +
            "OjQsIm1heExlbmd0aCI6NCwicHJlZml4IjoiOTkifX0sImxhYmVsIjoiTWluZSIsIm51bWJlciI6IjEyMzQiLCJiYXJjb2RlRm9ybWF0Ijoi" +
            "Q09ERV8xMjgifQ"

        val read = CardLink.read(fragment)

        assertThat(read).isEqualTo(
            LinkRead.Card(
                SharedCard(
                    v = 1,
                    store = SharedStore("hu-example", custom = false, name = "Example", color = "#112233",
                        format = BarcodeFormat.EAN_13, rule = rule),
                    label = "Mine", number = "1234", scannedFormat = null, barcodeFormat = BarcodeFormat.CODE_128,
                ),
            ),
        )
    }

    @Test
    fun theLargestCardThatCanBeShared_readsBack() {
        // Every field at its cap, the number all group separators but one digit (one alone is blank): each separator is six
        // characters in JSON (\u001d).
        val card = aLoyaltyCard(
            store = customStore.copy(name = "N".repeat(MAX_STORE_NAME), cardNumberRule = rule.copy(prefix = "9".repeat(100))),
            label = "😀".repeat(MAX_LABEL / 2), number = "1" + "\u001D".repeat(MAX_NUMBER - 1), scannedFormat = BarcodeFormat.QR_CODE,
        )

        assertRoundTrip(card)
    }

    @Test
    fun aCardOverACap_hasNoLink() {
        assertThat(CardLink.of(aLoyaltyCard(store = catalogueStore, number = "1".repeat(MAX_NUMBER + 1)))).isNull()
        assertThat(CardLink.of(aLoyaltyCard(store = catalogueStore, label = "l".repeat(MAX_LABEL + 1)))).isNull()
        assertThat(CardLink.of(aLoyaltyCard(store = catalogueStore.copy(name = "n".repeat(MAX_STORE_NAME + 1))))).isNull()
    }

    @Test
    fun aNewerVersion_needsANewerLoyScan() {
        assertThat(CardLink.read("eyJ2IjoyLCJhbnl0aGluZyI6Im5ldyJ9")).isEqualTo(LinkRead.Newer) // {"v":2,"anything":"new"}
    }

    @Test
    fun aVersionThatIsNotAPositiveWholeNumber_orNone_isNotACard() {
        assertThat(CardLink.read("eyJ2IjowfQ")).isEqualTo(LinkRead.NotACard) // {"v":0}
        assertThat(CardLink.read("eyJ2Ijoib25lIn0")).isEqualTo(LinkRead.NotACard) // {"v":"one"}
        assertThat(CardLink.read("eyJ2IjoxLjV9")).isEqualTo(LinkRead.NotACard) // {"v":1.5}
        assertThat(CardLink.read("eyJzdG9yZSI6e319")).isEqualTo(LinkRead.NotACard) // {"store":{}}
    }

    @Test
    fun whatIsNotAVersion1Card_isNotACard() {
        val notCards = mapOf(
            "empty" to "",
            "not base64url" to "eyJ2Ijox+/0=",
            "not JSON" to "bm90IGpzb24",
            "truncated" to "eyJ2IjoxLCJzdG9yZSI6eyJpZCI6Imh1LWV4YW1w",
            "an unknown key" to "eyJ2IjoxLCJzdG9yZSI6eyJpZCI6Imh1LWV4YW1wbGUiLCJjdXN0b20iOmZhbHNlLCJuYW1lIjoiRXhhbXBsZSIsImNvbG9yIjoiIzExMjIzMyIsImZvcm1hdCI6IkVBTl8xMyJ9LCJudW1iZXIiOiIxIiwiYmFyY29kZUZvcm1hdCI6IkNPREVfMTI4IiwiZXh0cmEiOjF9",
            "an unknown format" to "eyJ2IjoxLCJzdG9yZSI6eyJpZCI6Imh1LWV4YW1wbGUiLCJjdXN0b20iOmZhbHNlLCJuYW1lIjoiRXhhbXBsZSIsImNvbG9yIjoiIzExMjIzMyIsImZvcm1hdCI6IkVBTl8xMyJ9LCJudW1iZXIiOiIxIiwiYmFyY29kZUZvcm1hdCI6Ik5FV19GT1JNQVQifQ",
            "an invalid rule" to "eyJ2IjoxLCJzdG9yZSI6eyJpZCI6Imh1LWV4YW1wbGUiLCJjdXN0b20iOmZhbHNlLCJuYW1lIjoiRXhhbXBsZSIsImNvbG9yIjoiIzExMjIzMyIsImZvcm1hdCI6IkVBTl8xMyIsInJ1bGUiOnsiaWQiOiJiYWQiLCJmb3JtYXQiOiJDT0RFXzEyOCIsIm1pbkxlbmd0aCI6NSwibWF4TGVuZ3RoIjo0fX0sIm51bWJlciI6IjEiLCJiYXJjb2RlRm9ybWF0IjoiQ09ERV8xMjgifQ",
        )

        assertThat(notCards.filterValues { CardLink.read(it) != LinkRead.NotACard }.keys).isEmpty()
    }

    @Test
    fun aCardWhoseFieldsBreakTheRules_isNotACard() {
        val good = SharedCard(
            v = 1, store = SharedStore(customStore.id, custom = true, name = "My Gym", color = "#AA0011",
                format = BarcodeFormat.QR_CODE, rule = null),
            label = null, number = "42", scannedFormat = null, barcodeFormat = BarcodeFormat.CODE_128,
        )
        assertThat(CardLink.read(encoded(good))).isEqualTo(LinkRead.Card(good))

        val bad = mapOf(
            "a custom store id that isn't a UUID" to good.copy(store = good.store.copy(id = "hu-coop")),
            "a custom store id in capitals" to good.copy(store = good.store.copy(id = good.store.id.uppercase())),
            "a catalogue id that isn't a slug" to good.copy(store = good.store.copy(id = "Hu Coop!", custom = false)),
            "a catalogue id over 64 characters" to good.copy(store = good.store.copy(id = "a".repeat(65), custom = false)),
            "a blank store name" to good.copy(store = good.store.copy(name = " ")),
            "a store name over its cap" to good.copy(store = good.store.copy(name = "n".repeat(MAX_STORE_NAME + 1))),
            "a colour that isn't #RRGGBB" to good.copy(store = good.store.copy(color = "red")),
            "a blank number" to good.copy(number = " "),
            "a number over its cap" to good.copy(number = "1".repeat(MAX_NUMBER + 1)),
            "a label over its cap" to good.copy(label = "l".repeat(MAX_LABEL + 1)),
            "a scan drawn in another format" to good.copy(scannedFormat = BarcodeFormat.QR_CODE, barcodeFormat = BarcodeFormat.CODE_128),
            "version 0" to good.copy(v = 0),
            // A rule padding the number to a billion characters would build a gigabyte for its barcode (review of #25).
            "a rule padding past the longest number" to good.copy(
                store = good.store.copy(rule = CardNumberRule(id = "pad", format = BarcodeFormat.CODE_128, padLength = 1_000_000_000)),
            ),
        )

        assertThat(bad.filterValues { CardLink.read(encoded(it)) != LinkRead.NotACard }.keys).isEmpty()
    }

    @Test
    fun aCardPaddedPastTheSizeCap_isNotACard() {
        // {"v":1,…} with spaces after it: valid JSON of a valid card, only too long.
        val padded = """{"v":1,"store":{"id":"hu-example","custom":false,"name":"Example","color":"#112233","format":"EAN_13"},""" +
            """"number":"1","barcodeFormat":"CODE_128"}"""
        fun fragment(spaces: Int) = Base64.getUrlEncoder().withoutPadding().encodeToString((padded + " ".repeat(spaces)).toByteArray())
        val justUnder = (0..MAX_FRAGMENT).first { fragment(it + 1).length > MAX_FRAGMENT }

        assertThat(CardLink.read(fragment(justUnder))).isInstanceOf(LinkRead.Card::class.java)
        assertThat(CardLink.read(fragment(justUnder + 1))).isEqualTo(LinkRead.NotACard)
    }

    private fun encoded(card: SharedCard): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(Json.encodeToString(SharedCard.serializer(), card).toByteArray())

    private fun assertRoundTrip(card: LoyaltyCard) {
        val link = CardLink.of(card)
        assertThat(link).isNotNull()

        val read = CardLink.read(link!!.substringAfter('#'))

        assertThat(read).isInstanceOf(LinkRead.Card::class.java)
        val shared = (read as LinkRead.Card).card
        assertThat(shared.store.id).isEqualTo(card.store.id)
        assertThat(shared.store.custom).isEqualTo(card.store.isCustom)
        assertThat(shared.store.name).isEqualTo(card.store.name)
        assertThat(shared.store.color).isEqualTo(card.store.color)
        assertThat(shared.store.format).isEqualTo(card.store.defaultBarcodeFormat)
        assertThat(shared.store.rule).isEqualTo(card.store.cardNumberRule)
        assertThat(shared.label).isEqualTo(card.label)
        assertThat(shared.number).isEqualTo(card.number)
        assertThat(shared.scannedFormat).isEqualTo(card.scannedFormat)
        assertThat(shared.barcodeFormat).isEqualTo(card.barcodeFormat)
    }
}
