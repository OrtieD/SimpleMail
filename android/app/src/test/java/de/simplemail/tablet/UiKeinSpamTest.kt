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

/** 1.1.3: „Kein Spam“ direkt in der Warnung (nur Absenderprüfung fehlgeschlagen), „Wieder warnen“ */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-xhdpi")
class UiKeinSpamTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    private lateinit var dir: File

    @get:Rule
    val chain: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            Services.secrets = MemorySecrets()
            Services.startPush = false
            Services.cacheDir = kotlin.io.path.createTempDirectory("sm-c").toFile()
            dir = kotlin.io.path.createTempDirectory("sm-ks").toFile()
            Services.dataDir = dir
            AccountStore(dir, MemorySecrets()).save(TestServer.account, TestServer.PASSWORD)
            clean()
            Imap.append("INBOX", MAIL)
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


    private val subject = "Energiedepesche 4-2026"
    private val MAIL = listOf(
        "From: Bund der Energieverbraucher <info@energieverbraucher.de>", "To: ortie@test.local", "Subject: $subject",
        "Date: Wed, 16 Dec 2026 10:00:00 +0100", "Message-ID: <ks-1@x>",
        "Authentication-Results: mx.test.local; spf=pass smtp.mailfrom=x; dkim=fail; dmarc=fail (p=none dis=none) header.from=energieverbraucher.de",
        "MIME-Version: 1.0", "Content-Type: text/plain; charset=utf-8", "", "Sehr geehrter Herr Dworak, das neue Heft ist da.", "",
    ).joinToString("\r\n")

    private fun clean() {
        for (p in listOf("INBOX", "Spam")) Imap.withFolder(p, create = true) { f ->
            f.messages.filter { it.subject == subject }.forEach { it.setFlag(jakarta.mail.Flags.Flag.DELETED, true) }; f.expunge()
        }
    }

    @Test
    fun keinSpamInDerWarnung() {
        compose.waitUntil(20_000) { has(tag = "group-personal") || has(tag = "group-notification") || has(text = subject) }
        for (g in listOf("group-notification", "group-newsletter")) if (!has(text = subject) && has(tag = g)) click(g)
        waitFor(text = subject)
        val uid = Imap.withFolder("INBOX") { f -> (f as org.eclipse.angus.mail.imap.IMAPFolder).let { im -> im.messages.first { it.subject == subject }.let { im.getUID(it) } } }
        click("mail-$uid")
        waitFor(tag = "security-warn")
        waitFor(text = "DMARC fehlgeschlagen")
        waitFor(tag = "act-not-spam-here")
        click("act-not-spam-here")
        waitFor(tag = "security-warn", gone = true)
        waitFor(tag = "auth-note")
        val data = JSONObject(File(dir, "sync-data.json").readText())
        assertTrue(!data.getJSONObject("trusted").getJSONObject("info@energieverbraucher.de").getBoolean("deleted"))
        assertTrue(Imap.withFolder("INBOX") { f -> f.messages.any { it.subject == subject } })
        shot("quer-kein-spam")
        click("act-warn-again")
        waitFor(tag = "security-warn")
        val data2 = JSONObject(File(dir, "sync-data.json").readText())
        assertTrue(data2.getJSONObject("trusted").getJSONObject("info@energieverbraucher.de").getBoolean("deleted"))
    }
}
