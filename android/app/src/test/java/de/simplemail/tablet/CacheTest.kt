package de.simplemail.tablet

import de.simplemail.tablet.data.AccountStore
import de.simplemail.tablet.data.MailCache
import de.simplemail.tablet.model.MailHeader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CacheTest {
    @Test
    fun kopfzeilenUndMailsOffline() {
        val dir = kotlin.io.path.createTempDirectory("sm-cache").toFile()
        val cache = MailCache(dir)
        val h = MailHeader("a1", "INBOX", 7, "Hallo", "Alice", "alice@example.com", 1000, false, true, "<m@x>")
        cache.saveHeaders("a1", "INBOX", 42, listOf(h))
        assertEquals(listOf(h), cache.headers("a1", "INBOX"))
        cache.saveBody(h, "Subject: Hallo\r\n\r\nText".toByteArray())
        assertEquals("Subject: Hallo\r\n\r\nText", String(cache.body(h)!!))
        // Neue UIDVALIDITY → alte Daten ungültig
        cache.saveHeaders("a1", "INBOX", 43, emptyList())
        assertNull(cache.body(h))
        cache.clearAccount("a1")
        assertNull(cache.headers("a1", "INBOX"))
    }

    @Test
    fun kontoFelderWieImSyncDokument() {
        val dir = kotlin.io.path.createTempDirectory("sm-acc").toFile()
        val store = AccountStore(dir, MemorySecrets())
        store.save(TestServer.account.copy(signature = "Gruß", sigUpdatedAt = 5), "geheim")
        val json = org.json.JSONArray(java.io.File(dir, "accounts.json").readText()).getJSONObject(0)
        assertEquals("Ortie Test", json.getString("displayName"))
        assertEquals("Gruß", json.getString("signature"))
        assertEquals("Gruß", store.load().first().signature)
    }
}
