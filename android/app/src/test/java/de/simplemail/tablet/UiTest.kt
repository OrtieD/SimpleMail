package de.simplemail.tablet

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import de.simplemail.tablet.data.AccountStore
import de.simplemail.tablet.ui.Services
import org.junit.Rule
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.TimeZone

/** Oberflächentest gegen den Testserver; Bildschirmgrößen ähnlich Lenovo Pad Pro Gen 2 (Quer/Hoch) */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class UiTest {
    val rule = createAndroidComposeRule<MainActivity>()

    /** Vor dem Start der App: keine Konten (Robolectric teilt den App-Ordner zwischen Testklassen) */
    @get:Rule
    val chain: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            Services.secrets = MemorySecrets()
            Services.startPush = false
            Services.cacheDir = kotlin.io.path.createTempDirectory("sm-c").toFile()
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
            Services.dataDir = kotlin.io.path.createTempDirectory("sm-ui").toFile()
        }
    }).around(rule)

    private fun shot(name: String) {
        val dir = File(System.getProperty("simplemail.shots") ?: "build/shots").apply { mkdirs() }
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun waitFor(tag: String? = null, text: String? = null) {
        try { waitFor0(tag, text) } catch (e: Throwable) {
            val roots = rule.onAllNodes(androidx.compose.ui.test.isRoot())
            val n = roots.fetchSemanticsNodes().size
            for (i in 0 until n) println(roots[i].printToString(Int.MAX_VALUE))
            throw e
        }
    }

    private fun waitFor0(tag: String? = null, text: String? = null) {
        rule.waitUntil(20_000) {
            val m = if (tag != null) hasTestTag(tag) else hasText(text!!)
            rule.onAllNodes(m, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    fun kontoAnlegenUndLesenQuerformat() {
        // Erster Start: Dialog „Konto hinzufügen“
        waitFor(tag = "account-dialog")
        rule.onNodeWithTag("f-name").performTextInput("Ortie Test")
        rule.onNodeWithTag("f-email").performTextInput("ortie@test.local")
        rule.onNodeWithTag("f-password").performTextInput("falsch")
        rule.onNodeWithTag("toggle-servers").performClick()
        rule.onNodeWithTag("f-imap-host").performScrollTo().performTextReplacement("127.0.0.1")
        rule.onNodeWithTag("f-imap-port").performScrollTo().performTextReplacement("1143")
        rule.onNodeWithTag("f-imap-sec-none").performScrollTo().performClick()
        rule.onNodeWithTag("f-smtp-host").performScrollTo().performTextReplacement("127.0.0.1")
        rule.onNodeWithTag("f-smtp-port").performScrollTo().performTextReplacement("2525")
        rule.onNodeWithTag("f-smtp-sec-none").performScrollTo().performClick()
        // Falsches Passwort → verständliche Meldung, Dialog bleibt offen
        rule.onNodeWithTag("account-save").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        waitFor(tag = "account-error")
        rule.onNodeWithTag("account-error").assertExists()
        rule.onNodeWithText("Anmeldung abgelehnt", substring = true).assertExists()

        rule.onNodeWithTag("f-password").performScrollTo().performTextReplacement("geheim")
        rule.onNodeWithTag("account-save").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        waitFor(tag = "layout-3")
        waitFor(text = "Gesendet")
        waitFor(text = "Treffen morgen")
        rule.onNodeWithText("Papierkorb").assertExists()
        rule.onNodeWithTag("layout-3").assertExists()
        rule.onNodeWithText("SimpleMail-Sync").assertDoesNotExist()
        shot("quer-liste")

        rule.onNodeWithText("Treffen morgen").performClick()
        waitFor(tag = "mailtext")
        rule.onNodeWithText("Hallo Ortie", substring = true).assertExists()
        shot("quer-mail")

        // Antworten: Empfänger, Betreff und Zitat vorbelegt, Senden schließt das Fenster
        rule.onNodeWithTag("act-reply").performClick()
        waitFor(tag = "composer")
        rule.onNodeWithTag("compose-to").assert(androidx.compose.ui.test.hasText("alice@example.com"))
        rule.onNodeWithTag("compose-subject").assert(androidx.compose.ui.test.hasText("Re: Treffen morgen"))
        rule.onNodeWithTag("compose-body").assert(androidx.compose.ui.test.hasText("> Hallo Ortie,", substring = true))
        rule.onNodeWithTag("compose-body").performTextInput("Passt mir gut. ")
        shot("quer-antworten")
        rule.onNodeWithTag("compose-send").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitUntil(20_000) { rule.onAllNodes(hasTestTag("composer")).fetchSemanticsNodes().isEmpty() }
        waitFor(text = "Gesendet")
        // Kopie liegt im Gesendet-Ordner
        val sent = Imap.withFolder("Sent") { f -> f.messages.map { it.subject } }
        org.junit.Assert.assertTrue(sent.contains("Re: Treffen morgen"))

        // Konto liegt gespeichert vor, Passwort nur verschlüsselt
        val dir = Services.dataDir!!
        val saved = File(dir, "accounts.json").readText()
        org.junit.Assert.assertFalse(saved.contains("geheim"))
        val store = AccountStore(dir, MemorySecrets())
        org.junit.Assert.assertEquals("geheim", store.password(store.load().first().id))
    }
}
