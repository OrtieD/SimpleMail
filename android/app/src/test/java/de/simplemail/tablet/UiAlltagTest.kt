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
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.swipeLeft
import de.simplemail.tablet.data.AccountStore
import de.simplemail.tablet.mail.MailClient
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

/** 0.4 in der Oberfläche: Smart Inbox, Mehrfachauswahl, Verschieben, Später, Suche, Wischen, Vorschläge, Kontakte, Regeln */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-xhdpi")
class UiAlltagTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    private lateinit var dir: File
    private val subjects = listOf("Herbst-Angebote", "Neuer Kontoauszug", "Wegwerfen")
    private var uids = mapOf<String, Long>()

    private fun mail(from: String, name: String, subj: String, extra: String = "") =
        "From: $name <$from>\r\nTo: ortie@test.local\r\nSubject: $subj\r\n${extra}Date: Fri, 14 Nov 2026 12:00:00 +0100\r\n" +
            "Message-ID: <${java.util.UUID.randomUUID()}@x>\r\nContent-Type: text/plain; charset=utf-8\r\n\r\nText\r\n"

    private fun cleanInbox() = Imap.withFolder("INBOX") { f ->
        f.messages.filter { it.subject in subjects }.forEach { it.setFlag(jakarta.mail.Flags.Flag.DELETED, true) }; f.expunge()
    }

    @get:Rule
    val chain: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            Services.secrets = MemorySecrets()
            Services.startPush = false
            Services.cacheDir = kotlin.io.path.createTempDirectory("sm-c").toFile()
            dir = kotlin.io.path.createTempDirectory("sm-alltag").toFile()
            Services.dataDir = dir
            AccountStore(dir, MemorySecrets()).save(TestServer.account, TestServer.PASSWORD)
            cleanInbox()
            Imap.append("INBOX", mail("info@shop.example", "Shop", subjects[0], "List-Unsubscribe: <https://shop.example/ab>\r\n"))
            Imap.append("INBOX", mail("no-reply@bank.example", "Bank", subjects[1]))
            Imap.append("INBOX", mail("weg@example.com", "Weg", subjects[2]))
            val c = MailClient(TestServer.account, TestServer.PASSWORD)
            uids = c.headers("INBOX").associate { it.subject to it.uid }
            c.close()
            // Daten wie nach einem Abgleich: Kontakt und Regel
            File(dir, "sync-data.json").writeText(JSONObject()
                .put("contacts", JSONObject().put("k1", JSONObject().put("id", "k1").put("name", "Carla Conrad").put("company", "Conrad GmbH")
                    .put("emails", org.json.JSONArray().put("carla@example.com")).put("phones", org.json.JSONArray().put("0171 123456")).put("updatedAt", 1)))
                .put("rules", JSONObject().put("r1", JSONObject().put("id", "r1").put("name", "Rechnungen").put("accountEmail", "ortie@test.local")
                    .put("conditions", org.json.JSONArray().put(JSONObject().put("field", "subject").put("op", "contains").put("value", "Rechnung")))
                    .put("actions", JSONObject().put("flag", true)).put("updatedAt", 1)))
                .toString())
        }
        override fun after() { cleanInbox() }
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

    private fun shot(name: String) {
        val d = File(System.getProperty("simplemail.shots") ?: "build/shots").apply { mkdirs() }
        val bmp = compose.onRoot().captureToImage().asAndroidBitmap()
        File(d, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun alltag() {
        // Smart Inbox: Newsletter und Benachrichtigungen eingeklappt oben, Persönliches darunter
        waitFor(tag = "group-newsletter")
        waitFor(tag = "group-notification")
        waitFor(text = "Treffen morgen")
        assertTrue(!has(text = subjects[0]))
        click("group-newsletter")
        waitFor(text = subjects[0])
        click("group-notification")
        waitFor(text = subjects[1])
        shot("quer-smart-inbox")

        // Mehrfachauswahl: Newsletter + Kontoauszug → ins Archiv verschieben
        click("select-" + uids.getValue(subjects[0]))
        click("select-" + uids.getValue(subjects[1]))
        waitFor(tag = "selection-bar")
        assertEquals(2, compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("ausgewählt"), useUnmergedTree = true).fetchSemanticsNodes().size)
        compose.mainClock.advanceTimeBy(500); compose.waitForIdle()
        shot("quer-auswahl")
        click("sel-move")
        waitFor(tag = "move-dialog")
        click("move-Archiv")
        waitFor(text = subjects[0], gone = true)
        waitFor(text = subjects[1], gone = true)
        try { compose.waitUntil(20_000) { Imap.withFolder("Archiv") { f -> f.messages.map { it.subject }.containsAll(subjects.take(2)) } } } catch (e: Throwable) {
            println("ARCHIV: " + Imap.withFolder("Archiv") { f -> f.messages.map { it.subject } } + " INBOX: " + Imap.withFolder("INBOX") { f -> f.messages.map { it.subject } })
            val roots = compose.onAllNodes(androidx.compose.ui.test.isRoot())
            for (i in 0 until roots.fetchSemanticsNodes().size) println(roots[i].printToString(Int.MAX_VALUE))
            throw e
        }

        // Wischen nach links = Löschen (Papierkorb)
        compose.onNodeWithTag("mail-" + uids.getValue(subjects[2])).performTouchInput { swipeLeft() }
        waitFor(text = subjects[2], gone = true)
        compose.waitUntil(20_000) { Imap.withFolder("Trash") { f -> f.messages.any { it.subject == subjects[2] } } }

        // Später: Mail verschwindet, erscheint unter „Später“, zurückholen
        compose.onNodeWithTag("mail-1").performSemanticsAction(SemanticsActions.OnClick)
        waitFor(tag = "act-snooze")
        click("act-snooze")
        waitFor(tag = "snooze-dialog")
        click("snooze-0")
        waitFor(text = "Treffen morgen", gone = true)
        val snz = JSONObject(File(dir, "sync-data.json").readText()).getJSONObject("snoozes")
        val e = snz.getJSONObject(snz.keys().next())
        assertEquals("ortie@test.local", e.getString("accountEmail")); assertEquals("Treffen morgen", e.getString("subject"))
        click("side-snoozed")
        waitFor(text = "Treffen morgen")
        shot("quer-spaeter")
        compose.onNodeWithTag("mail-1").performSemanticsAction(SemanticsActions.OnClick)
        waitFor(tag = "act-unsnooze")
        click("act-unsnooze")
        waitFor(text = "Treffen morgen", gone = true)
        click("side-all")
        waitFor(text = "Treffen morgen")
        val snz2 = JSONObject(File(dir, "sync-data.json").readText()).getJSONObject("snoozes")
        assertTrue(snz2.getJSONObject(snz2.keys().next()).getBoolean("deleted"))

        // Suche: sofort lokal, auf Wunsch auf dem Server (auch im Text)
        compose.onNodeWithTag("search").performTextInput("Testmail")
        waitFor(text = "Keine E-Mails")
        click("search-server")
        waitFor(text = "Treffer auf dem Server")
        waitFor(text = "Treffen morgen")
        shot("quer-suche")
        compose.onNodeWithText("Suche beenden").performSemanticsAction(SemanticsActions.OnClick)
        waitFor(text = "Treffer auf dem Server", gone = true)

        // Adressvorschläge aus den Kontakten
        click("compose-new")
        waitFor(tag = "composer")
        compose.onNodeWithTag("compose-to").performSemanticsAction(SemanticsActions.RequestFocus)
        compose.onNodeWithTag("compose-to").performTextInput("car")
        waitFor(tag = "sugg-carla@example.com")
        shot("quer-vorschlag")
        click("sugg-carla@example.com")
        compose.waitUntil(5_000) {
            compose.onNodeWithTag("compose-to").fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text == "Carla Conrad <carla@example.com>, "
        }
        click("compose-close")
        waitFor(tag = "discard-yes")
        click("discard-yes")
        waitFor(tag = "composer", gone = true)

        // Kontakte: Liste, Details, Mail schreiben
        click("side-contacts")
        waitFor(tag = "contact-k1")
        click("contact-k1")
        waitFor(tag = "contact-detail")
        waitFor(text = "0171 123456")
        shot("quer-kontakte")
        click("contact-mail-carla@example.com")
        waitFor(tag = "composer")
        assertEquals("Carla Conrad <carla@example.com>",
            compose.onNodeWithTag("compose-to").fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text)
        click("compose-close")
        waitFor(tag = "composer", gone = true)

        // Regeln aus dem Abgleich anzeigen und anwenden (markiert „Rechnung“)
        click("side-rules")
        waitFor(tag = "rule-r1")
        click("rules-run")
        waitFor(tag = "rules-report")
        shot("quer-regeln")
        compose.waitUntil(20_000) { Imap.withFolder("INBOX") { f -> f.messages.first { it.subject == "Rechnung" }.isSet(jakarta.mail.Flags.Flag.FLAGGED) } }
        Imap.withFolder("INBOX") { f -> f.messages.first { it.subject == "Rechnung" }.setFlag(jakarta.mail.Flags.Flag.FLAGGED, false) }

        // Knopf „Auswählen“: Antippen markiert statt zu öffnen, „Alle auswählen“, „Fertig“
        click("prefs-close")
        click("side-all")
        waitFor(tag = "list-select")
        click("list-select")
        waitFor(tag = "sel-all")
        click("mail-1")
        assertEquals(1, compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("ausgewählt"), useUnmergedTree = true).fetchSemanticsNodes().size)
        waitFor(tag = "sel-delete")
        click("sel-all")
        assertTrue(compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("ausgewählt"), useUnmergedTree = true).fetchSemanticsNodes().size >= 2)
        shot("quer-auswaehlen")
        click("sel-done")
        waitFor(tag = "list-select")
        assertEquals(0, compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("ausgewählt"), useUnmergedTree = true).fetchSemanticsNodes().size)
    }
}
