package de.simplemail.tablet

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assert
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

/** Entwürfe, Erneut senden, Postausgang, Kontakte bearbeiten */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-xhdpi")
class UiEntwurfTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    private lateinit var dir: File

    @get:Rule
    val chain: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            Services.secrets = MemorySecrets()
            Services.startPush = false
            Services.cacheDir = kotlin.io.path.createTempDirectory("sm-c").toFile()
            dir = kotlin.io.path.createTempDirectory("sm-entw").toFile()
            Services.dataDir = dir
            AccountStore(dir, MemorySecrets()).save(TestServer.account, TestServer.PASSWORD)
            clean()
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


    private val subjects = listOf("Entwurf für später", "Offline geschrieben")

    private fun clean() {
        for (p in listOf("Drafts", "Sent")) Imap.withFolder(p, create = true) { f ->
            f.messages.filter { it.subject in subjects }.forEach { it.setFlag(jakarta.mail.Flags.Flag.DELETED, true) }; f.expunge()
        }
    }

    private fun count(folder: String, subject: String) = Imap.withFolder(folder, create = true) { f -> f.messages.count { it.subject == subject } }

    private fun vm() = androidx.lifecycle.ViewModelProvider(compose.activity)[de.simplemail.tablet.ui.AppViewModel::class.java]

    private fun waitServer(timeout: Long = 20_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeout
        while (System.currentTimeMillis() < end) {
            compose.waitForIdle(); org.robolectric.shadows.ShadowLooper.idleMainLooper()
            if (cond()) return
            Thread.sleep(200)
        }
        throw AssertionError("Server-Zustand nicht erreicht")
    }

    @Test
    fun entwurfUndErneutSenden() {
        waitFor(tag = "compose-new")
        click("compose-new")
        type("compose-to", "bob@example.com")
        type("compose-subject", "Entwurf für später")
        type("compose-body", "Erster Teil")
        click("compose-close")
        waitFor(tag = "discard-save")
        click("discard-save")
        waitServer { count("Drafts", "Entwurf für später") == 1 }
        waitFor(tag = "compose-new")
        assertTrue(!has(tag = "composer"))

        // Entwürfe-Ordner erscheint, Antippen öffnet den Entwurf zum Weiterschreiben
        compose.runOnUiThread { vm().refreshAll() }
        waitFor(tag = "folder-ortie@test.local|Drafts")
        click("folder-ortie@test.local|Drafts")
        val uid = Imap.withFolder("Drafts") { f -> (f as org.eclipse.angus.mail.imap.IMAPFolder).let { im -> im.messages.first { it.subject == "Entwurf für später" }.let { im.getUID(it) } } }
        waitFor(tag = "mail-$uid")
        click("mail-$uid")
        waitFor(tag = "composer")
        compose.onNodeWithTag("compose-subject").assert(hasText("Entwurf für später"))
        compose.onNodeWithTag("compose-to").assert(hasText("bob@example.com", substring = true))
        compose.onNodeWithTag("compose-body").assert(hasText("Erster Teil", substring = true))
        // Zwischenspeichern ersetzt den alten Stand (nur ein Entwurf)
        type("compose-body", "Erster Teil, zweiter Teil")
        click("compose-save")
        waitServer { count("Drafts", "Entwurf für später") == 1 && Imap.withFolder("Drafts") { f -> f.messages.any { (it.content as? String)?.contains("zweiter Teil") == true } } }
        // Senden löscht den Entwurf und legt die Mail in „Gesendet“ ab
        click("compose-send")
        waitServer { count("Drafts", "Entwurf für später") == 0 && count("Sent", "Entwurf für später") == 1 }

        // Erneut senden aus „Gesendet“
        compose.runOnUiThread { vm().refreshAll() }
        waitFor(tag = "folder-ortie@test.local|Sent")
        click("folder-ortie@test.local|Sent")
        val sent = Imap.withFolder("Sent") { f -> (f as org.eclipse.angus.mail.imap.IMAPFolder).let { im -> im.messages.first { it.subject == "Entwurf für später" }.let { im.getUID(it) } } }
        waitFor(tag = "mail-$sent")
        click("mail-$sent")
        waitFor(tag = "act-resend")
        click("act-resend")
        waitFor(tag = "composer")
        compose.onNodeWithTag("compose-subject").assert(hasText("Entwurf für später"))
        compose.onNodeWithTag("compose-to").assert(hasText("bob@example.com", substring = true))
        compose.onNodeWithTag("compose-body").assert(hasText("zweiter Teil", substring = true))
        // unverändert → schließt ohne Nachfrage
        click("compose-close")
        waitFor(tag = "composer", gone = true)
    }

    @Test
    fun postausgangOhneVerbindung() {
        // SMTP nicht erreichbar (Port ohne Server) → Postausgang
        AccountStore(dir, MemorySecrets()).save(TestServer.account.copy(smtpPort = 2599), TestServer.PASSWORD)
        compose.runOnUiThread { vm().onForeground() }
        waitFor(tag = "compose-new")
        click("compose-new")
        type("compose-to", "carla@example.com")
        type("compose-subject", "Offline geschrieben")
        type("compose-body", "Kommt später an.")
        click("compose-send")
        waitFor(tag = "side-outbox")
        waitFor(text = "im Postausgang")
        assertTrue(!has(tag = "composer"))
        click("side-outbox")
        waitFor(tag = "outbox")
        waitFor(text = "Offline geschrieben")
        shot("quer-postausgang")
        // Verbindung wieder da → „Jetzt senden“ stellt zu und legt in „Gesendet“ ab
        AccountStore(dir, MemorySecrets()).save(TestServer.account, TestServer.PASSWORD)
        compose.runOnUiThread { vm().onForeground() }
        compose.waitForIdle()
        if (has(tag = "outbox-send")) click("outbox-send")
        waitServer { count("Sent", "Offline geschrieben") == 1 }
        waitFor(tag = "side-outbox", gone = true)
    }

    @Test
    fun kontakteBearbeiten() {
        waitFor(tag = "side-contacts")
        click("side-contacts")
        click("contact-new")
        waitFor(tag = "contact-editor")
        type("ce-name", "Erika Muster")
        type("ce-emails", "erika@example.com\nerika.privat@example.com")
        type("ce-phones", "+49 30 123456")
        type("ce-city", "Berlin")
        click("ce-save")
        waitFor(tag = "contact-detail")
        waitFor(text = "erika.privat@example.com")
        val c = vm().section("contacts").let { o -> o.keys().asSequence().map { o.getJSONObject(it) }.first { it.optString("name") == "Erika Muster" } }
        assertEquals(2, c.getJSONArray("emails").length())
        assertEquals("Berlin", c.getString("city"))
        assertTrue(c.optLong("updatedAt") > 0)
        click("contact-edit")
        type("ce-company", "Muster GmbH")
        click("ce-save")
        waitFor(text = "Muster GmbH")
        assertEquals("Muster GmbH", vm().section("contacts").getJSONObject(c.getString("id")).getString("company"))
        click("contact-delete")
        click("contact-delete-yes")
        waitFor(tag = "contact-detail", gone = true)
        assertTrue(vm().section("contacts").getJSONObject(c.getString("id")).getBoolean("deleted"))
    }
}
