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
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.printToString
import de.simplemail.tablet.data.AccountStore
import de.simplemail.tablet.ui.Services
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Abgleich in der Oberfläche: Sync einschalten, übernommenes Konto mit Passwort freischalten, geänderte Server ablehnen */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-xhdpi")
class UiSyncTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    private val pass = "sync-geheim"
    private lateinit var dir: File

    @get:Rule
    val chain: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            Services.secrets = MemorySecrets()
            Services.startPush = false
            Services.cacheDir = kotlin.io.path.createTempDirectory("sm-c").toFile()
            dir = kotlin.io.path.createTempDirectory("sm-syncui").toFile()
            Services.dataDir = dir
            AccountStore(dir, MemorySecrets()).save(TestServer.account.copy(updatedAt = 1000), TestServer.PASSWORD)
            WinSync.clearSyncFolder()
            val now = System.currentTimeMillis()
            val doc = JSONObject().put("format", 1).put("accounts", JSONObject()
                .put("ortie@test.local", JSONObject().put("displayName", "Ortie").put("email", "ortie@test.local").put("username", "ortie@test.local")
                    .put("imapHost", "127.0.0.1").put("imapPort", 1143).put("smtpHost", "127.0.0.1").put("smtpPort", 2526).put("updatedAt", now))
                .put("zweit@test.local", JSONObject().put("displayName", "Zweitkonto").put("email", "zweit@test.local").put("username", "ortie@test.local")
                    .put("imapHost", "127.0.0.1").put("imapPort", 1143).put("smtpHost", "127.0.0.1").put("smtpPort", 2525).put("updatedAt", now)))
                .put("prefs", JSONObject().put("theme", JSONObject().put("value", "dark").put("updatedAt", now)))
            Imap.append("SimpleMail-Sync", WinSync.syncMail(WinSync.node("enc", pass, doc.toString())))
        }
    }).around(compose)

    private fun waitFor(tag: String? = null, text: String? = null, gone: Boolean = false) {
        try {
            compose.waitUntil(20_000) {
                val m = if (tag != null) hasTestTag(tag) else hasText(text!!, substring = true)
                compose.onAllNodes(m, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() != gone
            }
        } catch (e: Throwable) {
            val roots = compose.onAllNodes(androidx.compose.ui.test.isRoot())
            for (i in 0 until roots.fetchSemanticsNodes().size) println(roots[i].printToString(Int.MAX_VALUE))
            throw e
        }
    }

    /** Auf den Server warten und dabei den Haupt-Thread weiterlaufen lassen (Abgleich startet zeitversetzt) */
    private fun waitServer(cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!cond()) {
            if (System.currentTimeMillis() > end) throw AssertionError("Server: Bedingung nicht erfüllt")
            compose.waitForIdle()
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            Thread.sleep(200)
        }
    }

    private fun click(tag: String) {
        val n = compose.onNodeWithTag(tag)
        runCatching { n.performScrollTo() }
        n.performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun shot(name: String) {
        val d = File(System.getProperty("simplemail.shots") ?: "build/shots").apply { mkdirs() }
        val bmp = compose.onRoot().captureToImage().asAndroidBitmap()
        File(d, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun abgleichEinrichten() {
        waitFor(text = "Abgleich: aus")
        compose.onNodeWithText("Abgleich: aus").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        waitFor(tag = "sync-dialog")
        compose.onNodeWithTag("sync-pass").performTextReplacement(pass)
        shot("quer-sync-dialog")
        click("sync-save")
        // Übernommenes Konto und Rückfrage zu geänderten Servern erscheinen
        // Ordnerleiste ist eine Liste – zum übernommenen Konto scrollen
        compose.waitUntil(20_000) { runCatching { compose.onNodeWithTag("folders").performScrollToNode(hasTestTag("needpw-zweit@test.local")) }.isSuccess }
        waitFor(tag = "pending-ortie@test.local")
        compose.onNodeWithText("Schließen").performSemanticsAction(SemanticsActions.OnClick)
        waitFor(tag = "sync-dialog", gone = true)
        shot("quer-sync-rueckfrage")

        // Passwort für das übernommene Konto: erst falsch, dann richtig
        click("needpw-zweit@test.local")
        waitFor(tag = "password-dialog")
        compose.onNodeWithTag("pw-field").performTextReplacement("falsch")
        click("pw-save")
        waitFor(tag = "pw-error")
        compose.onNodeWithTag("pw-field").performTextReplacement(TestServer.PASSWORD)
        click("pw-save")
        waitFor(tag = "password-dialog", gone = true)
        waitFor(tag = "needpw-zweit@test.local", gone = true)

        // Geänderten SMTP-Port ablehnen → bleibt lokal, Tablet schreibt seinen Stand zurück
        click("pending-no")
        waitFor(tag = "pending-ortie@test.local", gone = true)
        waitServer {
            val d = WinSync.remoteDocs().singleOrNull() ?: return@waitServer false
            JSONObject(WinSync.node("dec", pass, d)).getJSONObject("accounts").getJSONObject("ortie@test.local").optInt("smtpPort") == 2525
        }
        val store = AccountStore(dir, MemorySecrets())
        assertEquals(2525, store.load().first { it.email == "ortie@test.local" }.smtpPort)
        assertFalse(store.load().first { it.email == "zweit@test.local" }.fromSync)
        val back = JSONObject(WinSync.node("dec", pass, WinSync.remoteDocs().single()))
        assertEquals("dark", back.getJSONObject("prefs").getJSONObject("theme").getString("value"))
        shot("quer-sync-fertig")

        // Rhythmus wie Windows: Änderung auf dem Tablet geht nach wenigen Sekunden raus …
        val vm = androidx.lifecycle.ViewModelProvider(compose.activity)[de.simplemail.tablet.ui.AppViewModel::class.java]
        compose.runOnUiThread { vm.putKept("snippets", "t1", JSONObject().put("id", "t1").put("title", "Vom Tablet").put("text", "x").put("deleted", false)) }
        waitServer {
            val d = WinSync.remoteDocs().lastOrNull() ?: return@waitServer false
            JSONObject(WinSync.node("dec", pass, d)).optJSONObject("snippets")?.has("t1") == true
        }
        // … und eine Änderung vom Mac kommt an, sobald die App wieder in den Vordergrund kommt
        val doc = JSONObject(WinSync.node("dec", pass, WinSync.remoteDocs().last()))
        doc.getJSONObject("snippets").put("m1", JSONObject().put("id", "m1").put("title", "Vom Mac").put("text", "y").put("updatedAt", System.currentTimeMillis()))
        WinSync.clearSyncFolder()
        Imap.append("SimpleMail-Sync", WinSync.syncMail(WinSync.node("enc", pass, doc.toString())))
        compose.runOnUiThread { vm.onForeground() }
        waitServer { vm.section("snippets").has("m1") }
    }
}
