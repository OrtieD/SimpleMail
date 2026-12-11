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

/** 0.4.2: Einstellungsseite wie Windows – Konto mit Server ändern, Textbausteine, Regeln, Sperrliste */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-xhdpi")
class UiSettingsTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    private lateinit var dir: File

    @get:Rule
    val chain: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            Services.secrets = MemorySecrets()
            Services.startPush = false
            Services.cacheDir = kotlin.io.path.createTempDirectory("sm-c").toFile()
            dir = kotlin.io.path.createTempDirectory("sm-set").toFile()
            Services.dataDir = dir
            AccountStore(dir, MemorySecrets()).save(TestServer.account, TestServer.PASSWORD)
            AccountStore(dir, MemorySecrets()).save(TestServer.account.copy(id = "z", email = "zweit@test.local", name = "Zweit", fromSync = true), null)
        }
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

    private fun kept(section: String): JSONObject =
        JSONObject(File(dir, "sync-data.json").readText()).optJSONObject(section) ?: JSONObject()

    private fun account() = AccountStore(dir, MemorySecrets()).load().first { it.id == "test-1" }

    @Test
    fun einstellungen() {
        waitFor(tag = "folder-ortie@test.local|INBOX")

        // Zahnrad am Konto → Einstellungen, Reiter Konten, mit Serverfeldern
        click("settings-ortie@test.local")
        waitFor(tag = "settings-dialog")
        waitFor(tag = "f-s-imap-host")
        shot("quer-einstellungen-konto")

        // Falscher Port → Prüfung schlägt fehl, nichts gespeichert
        type("f-s-imap-port", "1199")
        click("s-save")
        compose.waitUntil(20_000) { compose.onAllNodes(hasTestTag("prefs-msg"), true).fetchSemanticsNodes().isNotEmpty() && !has(text = "Gespeichert") }
        assertEquals(1143, account().imapPort)

        // Richtiger Port + Anzeigename → geprüft und gespeichert
        type("f-s-imap-port", "1143")
        type("s-name", "Ortie Tablet")
        type("s-user", "ortie@test.local")
        click("s-save")
        waitFor(text = "Gespeichert")
        assertEquals("Ortie Tablet", account().name)

        // Textbaustein anlegen
        click("ptab-snippets")
        click("psn-add")
        waitFor(tag = "sn-title")
        type("sn-title", "Gruss")
        type("sn-text", "Mit freundlichen Grüßen")
        click("sn-save")
        compose.waitUntil(5_000) { kept("snippets").keys().asSequence().any { kept("snippets").getJSONObject(it).optString("title") == "Gruss" } }

        // Regel anlegen: Betreff enthält „Rechnung“ → als gelesen
        click("ptab-rules")
        click("ru-add")
        waitFor(tag = "ru-name")
        type("ru-name", "Rechnungen lesen")
        click("ru-account")
        click("ru-account-opt-ortie@test.local")
        click("ru-field-0")
        click("ru-field-0-opt-subject")
        type("ru-value-0", "Rechnung")
        click("ru-read")
        click("ru-save")
        shot("quer-einstellungen-regel")
        val rule = kept("rules").let { r -> r.keys().asSequence().map { r.getJSONObject(it) }.first { it.optString("name") == "Rechnungen lesen" } }
        assertEquals("subject", rule.getJSONArray("conditions").getJSONObject(0).getString("field"))
        assertEquals("Rechnung", rule.getJSONArray("conditions").getJSONObject(0).getString("value"))
        assertTrue(rule.getJSONObject("actions").getBoolean("markRead"))
        assertEquals("ortie@test.local", rule.getString("accountEmail"))

        // Absender sperren und vertrauen
        click("ptab-privacy")
        type("bl-new", "@spam.example")
        click("bl-add")
        waitFor(tag = "bl-@spam.example")
        type("tr-new", "freund@example.com")
        click("tr-add")
        waitFor(tag = "tr-freund@example.com")
        assertTrue(kept("blocked").has("@spam.example"))
        click("tr-del-freund@example.com")
        waitFor(tag = "tr-freund@example.com", gone = true)
        assertTrue(kept("trusted").getJSONObject("freund@example.com").getBoolean("deleted"))
        shot("quer-einstellungen-datenschutz")

        // Reihenfolge der Konten: Zweitkonto nach oben
        click("ptab-accounts")
        click("pacc-zweit@test.local")
        click("pacc-up")
        compose.waitForIdle()
        assertEquals(listOf("zweit@test.local", "ortie@test.local"), AccountStore(dir, MemorySecrets()).load().map { it.email })

        click("ptab-offline")
        waitFor(tag = "sync-save")
        waitFor(tag = "cache-clear")

        // Baustein beim Schreiben einfügen
        click("prefs-close")
        waitFor(tag = "settings-dialog", gone = true)
        click("compose-new")
        waitFor(tag = "composer")
        click("compose-snippet")
        val id = kept("snippets").keys().asSequence().first()
        click("snip-$id")
        val body = compose.onNodeWithTag("compose-body").fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()
        assertTrue(body, body.startsWith("Mit freundlichen Grüßen"))
    }
}
