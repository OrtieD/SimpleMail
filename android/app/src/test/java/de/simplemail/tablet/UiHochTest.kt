package de.simplemail.tablet

import androidx.compose.ui.test.performSemanticsAction
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import de.simplemail.tablet.data.AccountStore
import de.simplemail.tablet.ui.Services
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.TimeZone

/** Hochformat: zwei Spalten, Ordner über das Menü */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w800dp-h1280dp-port-xhdpi")
class UiHochTest {
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val chain: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            Services.secrets = MemorySecrets()
            Services.startPush = false
            Services.cacheDir = kotlin.io.path.createTempDirectory("sm-c").toFile()
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
            val dir = kotlin.io.path.createTempDirectory("sm-hoch").toFile()
            Services.dataDir = dir
            AccountStore(dir, MemorySecrets()).save(TestServer.account, TestServer.PASSWORD)
            clean()
            Imap.append("INBOX", INVITE)
        }
        override fun after() { clean() }
    }).around(compose)

    private fun waitFor(tag: String? = null, text: String? = null) {
        compose.waitUntil(20_000) {
            val m = if (tag != null) hasTestTag(tag) else hasText(text!!)
            compose.onAllNodes(m, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun shot(name: String) {
        val dir = File(System.getProperty("simplemail.shots") ?: "build/shots").apply { mkdirs() }
        val bmp = compose.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun zweiSpaltenUndOrdnerMenue() {
        waitFor(tag = "layout-2")
        waitFor(text = "Rechnung")
        compose.onNodeWithTag("layout-3").assertDoesNotExist()
        compose.onNodeWithText("Rechnung").performClick()
        waitFor(tag = "mailtext")
        shot("hoch-mail")
        compose.onNodeWithContentDescription("Ordner").performClick()
        waitFor(tag = "folders")
        compose.waitForIdle()
        compose.onNodeWithText("Gesendet").assertExists()
    }

    private val INVITE = listOf(
        "From: Anna Chef <chef@firma.example>", "To: ortie@test.local", "Subject: Hochformat-Termin",
        "Date: Thu, 10 Dec 2026 09:00:00 +0100", "Message-ID: <hoch-1@firma.example>",
        "MIME-Version: 1.0", "Content-Type: multipart/alternative; boundary=\"B\"", "",
        "--B", "Content-Type: text/plain; charset=utf-8", "", "Bitte nimm teil. Viel Text hier.", "",
        "--B", "Content-Type: text/calendar; charset=utf-8; method=REQUEST", "",
        "BEGIN:VCALENDAR", "METHOD:REQUEST", "BEGIN:VEVENT", "UID:hoch-uid", "DTSTART:20261214T090000Z", "DTEND:20261214T100000Z",
        "SUMMARY:Abstimmung im Hochformat", "ORGANIZER;CN=Anna Chef:mailto:chef@firma.example",
        "ATTENDEE;PARTSTAT=NEEDS-ACTION;CN=Ortie:mailto:ortie@test.local", "DESCRIPTION:https://meet.google.com/abc-defg-hij",
        "END:VEVENT", "END:VCALENDAR", "", "--B--", "",
    ).joinToString("\r\n")

    private fun clean() = Imap.withFolder("INBOX") { f ->
        f.messages.filter { it.subject == "Hochformat-Termin" }.forEach { it.setFlag(jakarta.mail.Flags.Flag.DELETED, true) }; f.expunge()
    }

    private fun tap(tag: String) {
        compose.onNodeWithTag(tag).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    @Test
    fun hochformatEinladungSchreibenKontakt() {
        waitFor(tag = "layout-2")
        waitFor(text = "Hochformat-Termin")
        compose.onNodeWithText("Hochformat-Termin").performClick()
        waitFor(tag = "invite-card")
        waitFor(tag = "inv-accept")
        waitFor(tag = "meet-join")
        shot("hoch-einladung")
        waitFor(tag = "mailtext")
        tap("act-reply")
        waitFor(tag = "composer")
        waitFor(tag = "compose-save")
        shot("hoch-schreiben")
        tap("compose-close")
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("composer")).fetchSemanticsNodes().isEmpty() }
        tap("act-add-contact")
        waitFor(tag = "contact-editor")
        shot("hoch-kontakt")
    }

    /** Lenovo Pad Pro Gen 2 hochkant ist über 900 dp breit: trotzdem zwei Spalten, drei nur per Einstellung */
    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h1536dp-port-xhdpi")
    fun breitesHochformatZweispaltig() {
        waitFor(tag = "layout-2")
        compose.onNodeWithTag("layout-3").assertDoesNotExist()
        compose.onNodeWithContentDescription("Ordner").performClick()
        waitFor(tag = "side-settings")
        tap("side-settings")
        waitFor(tag = "ptab-privacy")
        tap("ptab-privacy")
        waitFor(tag = "p-portrait3")
        compose.onNodeWithTag("p-portrait3").performClick()
        compose.waitForIdle()
        tap("prefs-close")
        waitFor(tag = "layout-3")
    }
}
