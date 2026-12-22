package de.simplemail.tablet

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import de.simplemail.tablet.data.AccountStore
import de.simplemail.tablet.share.ShareActivity
import de.simplemail.tablet.share.SharedInbox
import de.simplemail.tablet.ui.Services
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 1.1.4: Browser „Teilen“ → SimpleMail öffnet eine neue Mail mit Seitentitel und Link */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-xhdpi")
class UiWebShareTest {
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val chain: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            Services.secrets = MemorySecrets()
            Services.startPush = false
            Services.cacheDir = kotlin.io.path.createTempDirectory("sm-c").toFile()
            val dir = kotlin.io.path.createTempDirectory("sm-ws").toFile()
            Services.dataDir = dir
            AccountStore(dir, MemorySecrets()).save(TestServer.account, TestServer.PASSWORD)
            SharedInbox.pending.value = null
        }
    }).around(compose)

    private fun has(tag: String) = compose.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun text(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()

    @Test
    fun teilenOeffnetNeueMail() {
        // ShareActivity wie aus Chrome aufgerufen: merkt den Inhalt, holt das Hauptfenster nach vorn, beendet sich
        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, "Wetter: Schnee im März").putExtra(Intent.EXTRA_TEXT, "https://www.tagesschau.de/a.html")
        val ctl = Robolectric.buildActivity(ShareActivity::class.java, send).create()
        val act = ctl.get()
        assertTrue(act.isFinishing)
        val next = Shadows.shadowOf(act).nextStartedActivity
        assertEquals(MainActivity::class.java.name, next.component?.className)
        assertTrue(next.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        // das laufende Hauptfenster übernimmt den Inhalt sofort (SharedInbox wird geleert)

        compose.waitUntil(20_000) { has("composer") }
        compose.waitForIdle()
        assertEquals("Wetter: Schnee im März", text("compose-subject"))
        assertTrue(text("compose-body"), text("compose-body").startsWith("Wetter: Schnee im März\nhttps://www.tagesschau.de/a.html\n"))
        assertNull(SharedInbox.pending.value)
        val d = File(System.getProperty("simplemail.shots") ?: "build/shots").apply { mkdirs() }
        val bmp = compose.onRoot().captureToImage().asAndroidBitmap()
        File(d, "quer-seite-mailen.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }

        // zweites Teilen bei offenem Editor überschreibt nichts
        SharedInbox.pending.value = de.simplemail.tablet.logic.WebShare.fromSend("Andere Seite", "https://b.example/")
        compose.waitForIdle()
        assertEquals("Wetter: Schnee im März", text("compose-subject"))
    }

    @Test
    fun mailtoUndLesezeichen() {
        val m = ShareActivity.parse(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:anna@firma.example?subject=Hallo")))!!
        assertEquals(listOf("anna@firma.example"), m.to)
        assertEquals("Hallo", m.subject)
        val w = ShareActivity.parse(Intent(Intent.ACTION_VIEW, Uri.parse("simplemail://mail?url=https%3A%2F%2Fa.example%2F&title=A")))!!
        assertEquals("A\nhttps://a.example/\n", w.body)
        assertNull(ShareActivity.parse(Intent(Intent.ACTION_VIEW, Uri.parse("simplemail://mail?url=javascript%3Ax"))))
        // Manifest: ShareActivity nimmt Teilen (text/plain) an
        val pm = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().packageManager
        val hits = pm.queryIntentActivities(Intent(Intent.ACTION_SEND).setType("text/plain"), 0)
        assertTrue(hits.any { it.activityInfo.name == ShareActivity::class.java.name })
    }
}
