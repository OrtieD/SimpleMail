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

/** 0.5: Warnhinweise, Abmelden, riskante Anhänge, Spam/Kein Spam in der Oberfläche */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-xhdpi")
class UiSicherheitTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    private lateinit var dir: File

    @get:Rule
    val chain: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            Services.secrets = MemorySecrets()
            Services.startPush = false
            Services.cacheDir = kotlin.io.path.createTempDirectory("sm-c").toFile()
            dir = kotlin.io.path.createTempDirectory("sm-sich").toFile()
            Services.dataDir = dir
            AccountStore(dir, MemorySecrets()).save(TestServer.account, TestServer.PASSWORD)
            clean()
            Imap.append("INBOX", PHISH)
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


    private val subject = "Konto-Sperre Hinweis"
    private val PHISH = listOf(
        "From: PayPal Sicherheit <service@paypa1-konto.com>", "To: ortie@test.local", "Subject: $subject",
        "Date: Thu, 10 Dec 2026 09:00:00 +0100", "Message-ID: <phish-1@x>", "List-Unsubscribe: <https://paypa1-konto.com/ab>",
        "MIME-Version: 1.0", "Content-Type: multipart/mixed; boundary=\"B\"", "",
        "--B", "Content-Type: text/html; charset=utf-8", "",
        "<p>Bitte bestaetigen: <a href=\"https://evil.example/login\">www.paypal.de</a></p><img src=\"https://t.example/p.gif\" width=\"1\" height=\"1\">", "",
        "--B", "Content-Type: application/zip; name=\"daten.zip\"", "Content-Disposition: attachment; filename=\"daten.zip\"",
        "Content-Transfer-Encoding: base64", "", "UEsFBgAAAAAAAAAAAAAAAAAAAAAAAA==", "",
        "--B", "Content-Type: application/pdf; name=\"rechnung.apk\"", "Content-Disposition: attachment; filename=\"rechnung.apk\"",
        "Content-Transfer-Encoding: base64", "", "AAAA", "", "--B--", "",
    ).joinToString("\r\n")

    private fun clean() {
        for (p in listOf("INBOX", "Spam")) Imap.withFolder(p, create = true) { f ->
            f.messages.filter { it.subject == subject }.forEach { it.setFlag(jakarta.mail.Flags.Flag.DELETED, true) }; f.expunge()
        }
    }

    @Test
    fun sicherheit() {
        // List-Unsubscribe → steht in der eingeklappten Gruppe
        waitFor(tag = "group-notification")
        click("group-notification")
        waitFor(text = subject)
        val uid = Imap.withFolder("INBOX") { f -> (f as org.eclipse.angus.mail.imap.IMAPFolder).let { im -> im.messages.first { it.subject == subject }.let { im.getUID(it) } } }
        assertTrue(compose.onAllNodes(hasTestTag("mail-$uid")).fetchSemanticsNodes().isNotEmpty())
        val unreadBefore = compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("ungelesen"), true).fetchSemanticsNodes().size
        assertTrue(unreadBefore >= 1)
        click("mail-$uid")
        // Gelesen: sofort in der Liste und auf dem Server
        assertEquals(unreadBefore - 1, compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("ungelesen"), true).fetchSemanticsNodes().size)
        compose.waitUntil(20_000) { Imap.withFolder("INBOX") { f -> f.messages.first { it.subject == subject }.isSet(jakarta.mail.Flags.Flag.SEEN) } }
        waitFor(tag = "security-warn")
        waitFor(text = "gehört aber nicht zu PayPal")
        waitFor(tag = "act-unsubscribe")
        waitFor(tag = "remote-bar")
        shot("quer-warnung")
        // Makro/Archiv: Rückfrage; App-Paket: gar nicht
        click("att-daten.zip")
        waitFor(text = "Anhang wirklich öffnen?")
        compose.onNodeWithTag("risky-open").assertExists()
        compose.onNode(hasText("Abbrechen")).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        click("att-rechnung.apk")
        assertTrue(!has(text = "Anhang wirklich öffnen?"))
        // Absender sperren → Spam-Ordner, dort „Kein Spam“
        click("act-spam")
        click("act-spam-block")
        compose.waitUntil(20_000) { Imap.withFolder("Spam") { f -> f.messages.any { it.subject == subject } } }
        assertTrue(JSONObject(File(dir, "sync-data.json").readText()).getJSONObject("blocked").has("service@paypa1-konto.com"))
        click("folder-ortie@test.local|Spam")
        waitFor(text = subject)
        val uid2 = Imap.withFolder("Spam") { f -> (f as org.eclipse.angus.mail.imap.IMAPFolder).let { im -> im.messages.first { it.subject == subject }.let { im.getUID(it) } } }
        click("mail-$uid2")
        waitFor(tag = "act-notspam")
        click("act-notspam")
        compose.waitUntil(20_000) { Imap.withFolder("INBOX") { f -> f.messages.any { it.subject == subject } } }
        val data = JSONObject(File(dir, "sync-data.json").readText())
        assertTrue(data.getJSONObject("blocked").getJSONObject("service@paypa1-konto.com").getBoolean("deleted"))
        assertTrue(!data.getJSONObject("trusted").getJSONObject("service@paypa1-konto.com").getBoolean("deleted"))
    }
}
