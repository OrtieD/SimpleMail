package de.simplemail.tablet

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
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

/** HTML-Mail mit Anhang, externe Bilder, Weiterleiten mit Anhang, Signatur in den Kontoeinstellungen */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-xhdpi")
class UiZweiTest {
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val chain: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            Services.secrets = MemorySecrets()
            Services.startPush = false
            Services.cacheDir = kotlin.io.path.createTempDirectory("sm-c").toFile()
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
            val dir = kotlin.io.path.createTempDirectory("sm-zwei").toFile()
            Services.dataDir = dir
            AccountStore(dir, MemorySecrets()).save(TestServer.account, TestServer.PASSWORD)
            Imap.append("Tests", Imap.htmlMail("Rechnung März"), create = true)
        }
    }).around(compose)

    private fun waitFor(tag: String? = null, text: String? = null) {
        try { waitFor0(tag, text) } catch (e: Throwable) {
            val roots = compose.onAllNodes(androidx.compose.ui.test.isRoot())
            for (i in 0 until roots.fetchSemanticsNodes().size) println(roots[i].printToString(Int.MAX_VALUE))
            throw e
        }
    }

    private fun waitFor0(tag: String? = null, text: String? = null) {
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
    fun htmlAnhangWeiterleitenSignatur() {
        // Ordnerliste kann länger sein (z. B. „Entwürfe“ aus anderen Tests) → hinscrollen
        waitFor(tag = "folder-ortie@test.local|INBOX")
        compose.onNodeWithTag("folders").performScrollToNode(hasText("Tests"))
        waitFor(text = "Tests")
        compose.onNodeWithText("Tests").performClick()
        waitFor(text = "Rechnung März")
        compose.onAllNodes(hasText("Rechnung März")).onFirst().performClick()
        waitFor(tag = "mailhtml")
        compose.onNodeWithTag("att-rechnung.pdf").assertExists()
        compose.onNodeWithTag("remote-bar").assertExists()
        shot("quer-html")
        compose.onNodeWithText("Bilder laden").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("remote-bar").assertDoesNotExist()

        // Weiterleiten übernimmt den Anhang
        compose.onNodeWithTag("act-forward").performClick()
        waitFor(tag = "composer")
        compose.onNodeWithTag("compose-subject").assert(hasText("WG: Rechnung März"))
        compose.onNodeWithTag("compose-att-rechnung.pdf").assertExists()
        compose.onNodeWithTag("compose-close").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("composer").assertDoesNotExist()   // nichts geändert → ohne Rückfrage zu

        // Signatur einstellen → neue Mail enthält sie
        compose.onNodeWithTag("folders").performScrollToNode(androidx.compose.ui.test.hasTestTag("settings-ortie@test.local"))
        compose.onNodeWithTag("settings-ortie@test.local").performSemanticsAction(SemanticsActions.OnClick)
        waitFor(tag = "settings-dialog")
        compose.onNodeWithTag("s-signature").performTextReplacement("Viele Grüße\nOrtie")
        compose.onNodeWithTag("s-save").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithTag("prefs-close").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithTag("compose-new").performClick()
        waitFor(tag = "composer")
        compose.onNodeWithTag("compose-body").assert(hasText("\n\n-- \nViele Grüße\nOrtie"))
        shot("quer-neu")
    }
}
