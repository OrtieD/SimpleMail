package de.simplemail.tablet

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.printToString
import de.simplemail.tablet.data.AccountStore
import de.simplemail.tablet.ui.Services
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Einladungen/Online-Meetings, Gelesen im Papierkorb, Posteingang je Konto */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-xhdpi")
class UiTermineTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    private lateinit var dir: File

    @get:Rule
    val chain: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            Services.secrets = MemorySecrets()
            Services.startPush = false
            Services.cacheDir = kotlin.io.path.createTempDirectory("sm-c").toFile()
            dir = kotlin.io.path.createTempDirectory("sm-term").toFile()
            Services.dataDir = dir
            AccountStore(dir, MemorySecrets()).save(TestServer.account, TestServer.PASSWORD)
            AccountStore(dir, MemorySecrets()).save(TestServer.account.copy(id = "z2", email = "zweit@test.local", name = "Zweit"), TestServer.PASSWORD)
            clean()
            Imap.append("INBOX", INVITE)
            Imap.append("INBOX", ZOOM)
            Imap.append("Trash", TRASHED)
        }
        override fun after() { clean() }
    }).around(compose)

    private fun has(tag: String? = null, text: String? = null) = compose.onAllNodes(
        if (tag != null) hasTestTag(tag) else hasText(text!!, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(tag: String? = null, text: String? = null, gone: Boolean = false) {
        try { compose.waitUntil(20_000) { has(tag, text) != gone } } catch (e: Throwable) {
            val roots = compose.onAllNodes(androidx.compose.ui.test.isRoot())
            for (i in 0 until roots.fetchSemanticsNodes().size) println(roots[i].printToString(Int.MAX_VALUE))
            throw e
        }
    }

    private fun click(tag: String) {
        val n = compose.onNodeWithTag(tag, useUnmergedTree = false)
        runCatching { n.performScrollTo() }
        n.performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun type(tag: String, text: String) {
        val n = compose.onNodeWithTag(tag)
        runCatching { n.performScrollTo() }
        n.performTextReplacement(text)
        compose.waitForIdle()
    }

    private fun shot(name: String) {
        val d = File(System.getProperty("simplemail.shots") ?: "build/shots").apply { mkdirs() }
        val bmp = compose.onRoot().captureToImage().asAndroidBitmap()
        File(d, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }


    private val INVITE = listOf(
        "From: Anna Chef <chef@firma.example>", "To: ortie@test.local", "Subject: Einladung: Projektbesprechung",
        "Date: Thu, 10 Dec 2026 09:00:00 +0100", "Message-ID: <inv-1@firma.example>",
        "MIME-Version: 1.0", "Content-Type: multipart/alternative; boundary=\"B\"", "",
        "--B", "Content-Type: text/plain; charset=utf-8", "", "Bitte nimm teil.", "",
        "--B", "Content-Type: text/calendar; charset=utf-8; method=REQUEST", "",
        "BEGIN:VCALENDAR", "METHOD:REQUEST", "BEGIN:VEVENT", "UID:inv-uid-1", "SEQUENCE:0",
        "DTSTART;TZID=W. Europe Standard Time:20261214T100000", "DTEND;TZID=W. Europe Standard Time:20261214T113000",
        "SUMMARY:Projektbesprechung", "LOCATION:Microsoft Teams-Besprechung",
        "ORGANIZER;CN=Anna Chef:mailto:chef@firma.example",
        "ATTENDEE;PARTSTAT=NEEDS-ACTION;RSVP=TRUE;CN=Ortie:mailto:ortie@test.local",
        "X-MICROSOFT-SKYPETEAMSMEETINGURL:https://teams.microsoft.com/l/meetup-join/19%3ameeting_x%40thread.v2/0",
        "END:VEVENT", "END:VCALENDAR", "", "--B--", "",
    ).joinToString("\r\n")

    private val ZOOM = listOf(
        "From: Bert <bert@firma.example>", "To: ortie@test.local", "Subject: Kurzer Call",
        "Date: Thu, 10 Dec 2026 08:00:00 +0100", "Message-ID: <zoom-1@firma.example>", "Content-Type: text/plain; charset=utf-8", "",
        "Hier der Link: https://us02web.zoom.us/j/123456789?pwd=abc", "",
    ).joinToString("\r\n")

    private val TRASHED = listOf(
        "From: Dora <dora@firma.example>", "To: ortie@test.local", "Subject: Alte Nachricht im Papierkorb",
        "Date: Wed, 09 Dec 2026 08:00:00 +0100", "Message-ID: <trash-1@firma.example>", "Content-Type: text/plain; charset=utf-8", "",
        "Weg damit.", "",
    ).joinToString("\r\n")

    private val subjects = listOf("Einladung: Projektbesprechung", "Kurzer Call", "Alte Nachricht im Papierkorb")

    private fun clean() {
        for (p in listOf("INBOX", "Trash")) Imap.withFolder(p, create = true) { f ->
            f.messages.filter { it.subject in subjects }.forEach { it.setFlag(jakarta.mail.Flags.Flag.DELETED, true) }; f.expunge()
        }
    }

    private fun uidOf(folder: String, subject: String) = Imap.withFolder(folder) { f ->
        (f as org.eclipse.angus.mail.imap.IMAPFolder).let { im -> im.messages.first { it.subject == subject }.let { im.getUID(it) } }
    }

    private fun seenOnServer(folder: String, subject: String) = Imap.withFolder(folder) { f -> f.messages.first { it.subject == subject }.isSet(jakarta.mail.Flags.Flag.SEEN) }

    private fun unreadDots() = compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("ungelesen"), true).fetchSemanticsNodes().size

    @Test
    fun termineUndGelesen() {
        // Posteingang je Konto (zusätzlich zu „Alle Posteingänge“)
        waitFor(tag = "side-inbox-zweit@test.local")
        waitFor(tag = "side-inbox-ortie@test.local")
        click("side-inbox-ortie@test.local")
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("list-title") and hasText("Ortie Test")).fetchSemanticsNodes().isNotEmpty() }

        // Einladung mit Teams-Link: Karte, Beitreten, Zusagen
        val inv = uidOf("INBOX", "Einladung: Projektbesprechung")
        waitFor(tag = "mail-$inv")
        click("mail-$inv")
        waitFor(tag = "invite-card")
        waitFor(text = "Microsoft Teams")
        waitFor(tag = "meet-join")
        waitFor(text = "Montag, 14. Dezember 2026, 10:00–11:30 Uhr")
        waitFor(text = "Organisator: Anna Chef")
        shot("quer-einladung")
        click("inv-accept")
        waitFor(tag = "inv-state")
        waitFor(text = "Du hast zugesagt.")

        // Mail ohne Einladung, aber mit Zoom-Link → Hinweisbalken
        val zoom = uidOf("INBOX", "Kurzer Call")
        click("mail-$zoom")
        waitFor(tag = "meet-banner")
        waitFor(text = "🎥 Zoom")

        // Papierkorb: Öffnen markiert gelesen (Liste + Server), bleibt nach dem Neuladen gelesen
        click("folder-ortie@test.local|Trash")
        val tr = uidOf("Trash", "Alte Nachricht im Papierkorb")
        waitFor(tag = "mail-$tr")
        val before = unreadDots()
        assertTrue(before >= 1)
        click("mail-$tr")
        assertEquals(before - 1, unreadDots())
        compose.waitUntil(20_000) { seenOnServer("Trash", "Alte Nachricht im Papierkorb") }
        val vm = androidx.lifecycle.ViewModelProvider(compose.activity)[de.simplemail.tablet.ui.AppViewModel::class.java]
        compose.runOnUiThread { vm.loadList(quiet = true) }
        compose.waitForIdle()
        Thread.sleep(1500); compose.waitForIdle()
        assertEquals(before - 1, unreadDots())

        // Ungelesen und wieder gelesen über die Auswahl
        click("list-select")
        click("select-$tr")
        click("sel-read")
        compose.waitUntil(20_000) { !seenOnServer("Trash", "Alte Nachricht im Papierkorb") }
        assertEquals(before, unreadDots())
        click("list-select")
        click("select-$tr")
        click("sel-read")
        compose.waitUntil(20_000) { seenOnServer("Trash", "Alte Nachricht im Papierkorb") }
        assertEquals(before - 1, unreadDots())
    }

    @Test
    fun antwortMailHatKalenderteil() {
        val ev = de.simplemail.tablet.logic.Ics.invite(INVITE.substringAfter("method=REQUEST\r\n\r\n").substringBefore("\r\n--B--"))!!.event
        val d = de.simplemail.tablet.model.Draft(accountId = "test-1", to = "chef@firma.example", subject = "Zugesagt: x", body = "ok",
            icalEvent = de.simplemail.tablet.logic.Ics.buildReply(ev, "ortie@test.local", "Ortie", "ACCEPTED"))
        val m = de.simplemail.tablet.mail.MailClient.buildMessage(jakarta.mail.Session.getInstance(java.util.Properties()), TestServer.account, d)
        val out = java.io.ByteArrayOutputStream().also { m.writeTo(it) }.toString(Charsets.UTF_8)
        assertTrue(out, out.contains("text/calendar; charset=UTF-8; method=REPLY"))
        assertTrue(out, out.contains("ATTENDEE;PARTSTAT=ACCEPTED;CN=\"Ortie\":mailto:ortie@test.local"))
        assertTrue(out, out.contains("METHOD:REPLY"))
    }

    @Test
    fun meetingPlanenUndEinladen() {
        waitFor(tag = "side-meeting")
        click("side-meeting")
        waitFor(tag = "meeting-dialog")
        type("mt-title", "Teamrunde Online")
        type("mt-to", "Bert <bert@firma.example>, ortie@test.local")
        shot("quer-meeting")
        click("mt-ok")
        waitFor(tag = "meeting-dialog", gone = true)
        compose.waitUntil(20_000) { Imap.withFolder("Sent", create = true) { f -> f.messages.any { it.subject?.startsWith("Einladung: Teamrunde Online") == true } } }
        val raw = Imap.withFolder("Sent") { f -> f.messages.first { it.subject.startsWith("Einladung: Teamrunde Online") }.let { m ->
            java.io.ByteArrayOutputStream().also { m.writeTo(it) }.toString(Charsets.UTF_8) } }.replace("\r\n ", "")
        assertTrue(raw, raw.contains("method=REQUEST"))
        assertTrue(raw, raw.contains("https://meet.jit.si/SimpleMail-"))
        assertTrue(raw, raw.contains("ATTENDEE;CUTYPE=INDIVIDUAL;ROLE=REQ-PARTICIPANT;PARTSTAT=NEEDS-ACTION;RSVP=TRUE;CN=\"Bert\":mailto:bert@firma.example"))
        assertTrue(raw, !raw.contains("mailto:ortie@test.local\r\nEND") && raw.contains("ORGANIZER;CN=\"Ortie Test\":mailto:ortie@test.local"))
        Imap.withFolder("Sent") { f -> f.messages.filter { it.subject.startsWith("Einladung: Teamrunde Online") }.forEach { it.setFlag(jakarta.mail.Flags.Flag.DELETED, true) }; f.expunge() }
    }
}
