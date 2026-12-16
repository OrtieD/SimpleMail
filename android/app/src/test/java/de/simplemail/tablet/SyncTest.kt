package de.simplemail.tablet

import de.simplemail.tablet.data.AccountStore
import de.simplemail.tablet.model.Security
import de.simplemail.tablet.sync.SyncCrypto
import de.simplemail.tablet.sync.SyncDoc
import de.simplemail.tablet.sync.SyncEngine
import de.simplemail.tablet.sync.SyncException
import de.simplemail.tablet.sync.SyncState
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Abgleich mit Mac/Windows: Gegenprobe mit dem Windows-Code (Node) und kompletter Ablauf gegen den Testserver */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SyncTest {
    private val pass = "sync-geheim"
    private lateinit var dir: File
    private lateinit var store: AccountStore
    private lateinit var state: SyncState

    private fun winDoc(now: Long) = JSONObject("""
        {"format":1,
         "accounts":{
           "ortie@test.local":{"displayName":"Ortie Windows","email":"ortie@test.local","username":"ortie@test.local",
              "imapHost":"127.0.0.1","imapPort":1143,"smtpHost":"127.0.0.1","smtpPort":2525,"allowInvalidCerts":false,
              "signature":"Gruß vom PC","signatureHtml":"","updatedAt":$now,"sigUpdatedAt":$now,"color":"#e0464e","colorUpdatedAt":$now},
           "bob@example.com":{"displayName":"Bob","email":"bob@example.com","username":"bob","imapHost":"imap.example.com","imapPort":993,
              "smtpHost":"smtp.example.com","smtpPort":587,"allowInvalidCerts":true,"signature":"","signatureHtml":"","updatedAt":$now,"sigUpdatedAt":0},
           "alt@test.local":{"email":"alt@test.local","deleted":true,"updatedAt":$now}
         },
         "snippets":{"s1":{"id":"s1","title":"Gruß","text":"Viele Grüße","updatedAt":$now}},
         "rules":{"r1":{"id":"r1","field":"from","value":"news@","target":"Newsletter","updatedAt":$now}},
         "contacts":{"c1":{"id":"c1","name":"Carla","emails":["carla@example.com"],"updatedAt":$now}},
         "snoozes":{},"trusted":{"carla@example.com":{"updatedAt":$now}},"blocked":{},
         "prefs":{"theme":{"value":"dark","updatedAt":$now},"density":{"value":"compact","updatedAt":$now}}}
    """.trimIndent())

    @Before
    fun setUp() {
        dir = kotlin.io.path.createTempDirectory("sm-sync").toFile()
        store = AccountStore(dir, MemorySecrets())
        state = SyncState(dir, MemorySecrets())
        store.save(TestServer.account.copy(updatedAt = 1000), TestServer.PASSWORD)
        state.configure(true, TestServer.account.email)
        state.setPassphrase(pass)
        WinSync.clearSyncFolder()
    }

    @Test
    fun verschluesselungWieWindows() {
        val doc = """{"format":1,"text":"Grüße äöü ß €"}"""
        // Tablet verschlüsselt → Windows entschlüsselt
        val env = SyncCrypto.encrypt(doc, pass)
        assertEquals("pbkdf2-sha256", env.getString("kdf")); assertEquals(210000, env.getInt("iterations"))
        assertEquals(JSONObject(doc).toString(), JSONObject(WinSync.node("dec", pass, env.toString())).toString())
        // Windows verschlüsselt → Tablet entschlüsselt
        val winEnv = JSONObject(WinSync.node("enc", pass, doc))
        assertEquals("Grüße äöü ß €", JSONObject(SyncCrypto.decrypt(winEnv, pass)).getString("text"))
        // Falsches Passwort / manipulierter Text
        try { SyncCrypto.decrypt(winEnv, "falsch"); fail() } catch (e: SyncException) { assertTrue(e.message!!.contains("falsch")) }
        try { SyncCrypto.decrypt(winEnv, ""); fail() } catch (_: SyncException) {}
        val bad = JSONObject(winEnv.toString()).put("iterations", 10)
        try { SyncCrypto.decrypt(bad, pass); fail() } catch (_: SyncException) {}
    }

    @Test
    fun zusammenfuehrenNeuererGewinnt() {
        val a = JSONObject("""{"x":{"v":1,"updatedAt":5},"y":{"v":1,"updatedAt":9}}""")
        val b = JSONObject("""{"x":{"v":2,"updatedAt":7},"y":{"v":2,"updatedAt":3},"z":{"v":3,"updatedAt":1}}""")
        val m = SyncDoc.mergeMaps(a, b)
        assertEquals(2, m.getJSONObject("x").getInt("v")); assertEquals(1, m.getJSONObject("y").getInt("v")); assertTrue(m.has("z"))
        // Signatur und Farbe mit eigenem Zeitstempel
        val la = JSONObject("""{"k":{"displayName":"Neu","updatedAt":9,"signature":"alt","sigUpdatedAt":1,"color":"#111","colorUpdatedAt":8}}""")
        val ra = JSONObject("""{"k":{"displayName":"Alt","updatedAt":2,"signature":"neu","sigUpdatedAt":5,"color":"#222","colorUpdatedAt":3}}""")
        val ma = SyncDoc.mergeAccounts(la, ra).getJSONObject("k")
        assertEquals("Neu", ma.getString("displayName")); assertEquals("neu", ma.getString("signature")); assertEquals("#111", ma.getString("color"))
        assertEquals(SyncDoc.canonical(JSONObject("""{"b":1,"a":[1,{"d":2,"c":3}]}""")), SyncDoc.canonical(JSONObject("""{"a":[1,{"c":3,"d":2}],"b":1}""")))
    }

    @Test
    fun abgleichMitWindowsDokument() {
        val now = System.currentTimeMillis()
        store.save(TestServer.account.copy(id = "alt", email = "alt@test.local", username = "alt@test.local", updatedAt = 1000), "x")
        Imap.append("SimpleMail-Sync", WinSync.syncMail(WinSync.node("enc", pass, winDoc(now).toString())))
        val r = SyncEngine(store, state).syncNow()
        assertTrue(r.message, r.ok)
        val accs = store.load()
        // eigenes Konto: Name, Signatur, Farbe übernommen, Passwort bleibt
        val me = accs.first { it.email == "ortie@test.local" }
        assertEquals("Ortie Windows", me.name); assertEquals("Gruß vom PC", me.signature); assertEquals("#e0464e", me.color)
        assertEquals(TestServer.PASSWORD, store.password(me.id))
        // neues Konto vom PC: ohne Passwort, Sicherheit aus Ports
        val bob = accs.first { it.email == "bob@example.com" }
        assertTrue(bob.fromSync); assertFalse(store.hasPassword(bob.id))
        assertEquals(Security.SSL, bob.imapSecurity); assertEquals(Security.STARTTLS, bob.smtpSecurity); assertEquals("bob", bob.username)
        // 1.1.2: „Zertifikat nicht prüfen“ wird bei neuen Konten nie aus dem Sync übernommen
        assertFalse(bob.allowInvalidCerts)
        // auf dem PC gelöschtes Konto ist weg
        assertNull(accs.firstOrNull { it.email == "alt@test.local" })
        // Bereiche und Einstellungen unverändert mitgeführt, prefs nie angewendet
        assertEquals("Viele Grüße", state.kept().getJSONObject("snippets").getJSONObject("s1").getString("text"))
        assertEquals(0, r.pending)
        // Nichts geändert → kein neues Dokument; genau ein Dokument im Ordner, weiterhin verschlüsselt
        val docs = WinSync.remoteDocs(); assertEquals(1, docs.size)
        val back = JSONObject(WinSync.node("dec", pass, docs[0]))
        assertEquals(SyncDoc.canonical(winDoc(now).getJSONObject("prefs")), SyncDoc.canonical(back.getJSONObject("prefs")))
        assertEquals(SyncDoc.canonical(winDoc(now).getJSONObject("rules")), SyncDoc.canonical(back.getJSONObject("rules")))

        // Änderung auf dem Tablet (Signatur) → neues Dokument, das Windows lesen kann; prefs weiter unverändert
        val later = now + 5000
        store.save(store.load().first { it.email == "ortie@test.local" }.copy(signature = "Gruß vom Tablet", sigUpdatedAt = later), null)
        assertTrue(SyncEngine(store, state).syncNow().ok)
        val docs2 = WinSync.remoteDocs(); assertEquals(1, docs2.size)
        val back2 = JSONObject(WinSync.node("dec", pass, docs2[0]))
        val acc2 = back2.getJSONObject("accounts").getJSONObject("ortie@test.local")
        assertEquals("Gruß vom Tablet", acc2.getString("signature")); assertEquals("Ortie Windows", acc2.getString("displayName"))
        assertTrue(back2.getJSONObject("accounts").getJSONObject("alt@test.local").getBoolean("deleted"))
        assertEquals("dark", back2.getJSONObject("prefs").getJSONObject("theme").getString("value"))
        assertEquals(SyncDoc.canonical(winDoc(now).getJSONObject("contacts")), SyncDoc.canonical(back2.getJSONObject("contacts")))
    }

    @Test
    fun geaenderteServerNurNachRueckfrage() {
        val now = System.currentTimeMillis()
        val doc = winDoc(now)
        doc.getJSONObject("accounts").getJSONObject("ortie@test.local").put("imapHost", "imap.boese.example").put("smtpPort", 465)
        Imap.append("SimpleMail-Sync", WinSync.syncMail(WinSync.node("enc", pass, doc.toString())))
        val r = SyncEngine(store, state).syncNow()
        assertTrue(r.message, r.ok); assertEquals(1, r.pending)
        val me = store.load().first { it.email == "ortie@test.local" }
        assertEquals("127.0.0.1", me.imapHost); assertEquals(2525, me.smtpPort)   // nichts automatisch übernommen
        val p = state.pending().single()
        assertEquals("127.0.0.1", p.current["imapHost"]); assertEquals("imap.boese.example", p.proposed.getString("imapHost"))
        // Übernehmen-Funktion setzt Server samt Verschlüsselung
        val accepted = SyncDoc.acceptPending(me, p)
        assertEquals("imap.boese.example", accepted.imapHost); assertEquals(Security.STARTTLS, accepted.imapSecurity); assertEquals(465, accepted.smtpPort)
        // Ablehnen = lokaler Stand wird neuer und überschreibt das Dokument
        store.save(me.copy(updatedAt = System.currentTimeMillis() + 1000), null)
        val r2 = SyncEngine(store, state).syncNow()
        assertTrue(r2.ok); assertEquals(0, r2.pending)
        val back = JSONObject(WinSync.node("dec", pass, WinSync.remoteDocs().single())).getJSONObject("accounts").getJSONObject("ortie@test.local")
        assertEquals("127.0.0.1", back.getString("imapHost")); assertEquals(2525, back.getInt("smtpPort"))
    }

    @Test
    fun untergeschobeneDokumenteWerdenIgnoriert() {
        val now = System.currentTimeMillis()
        val evil = winDoc(now).apply { getJSONObject("accounts").put("mallory@evil.example", JSONObject().put("email", "mallory@evil.example").put("imapHost", "evil.example").put("updatedAt", now)) }
        // unverschlüsselt, obwohl Sync-Passwort gesetzt
        Imap.append("SimpleMail-Sync", WinSync.syncMail(evil.toString()))
        assertTrue(SyncEngine(store, state).syncNow().ok)
        assertNull(store.load().firstOrNull { it.email.startsWith("mallory") })
        // per SMTP zugestellt (Received:) bzw. fremder Absender
        WinSync.clearSyncFolder()
        Imap.append("SimpleMail-Sync", WinSync.syncMail(WinSync.node("enc", pass, evil.toString()), received = true))
        Imap.append("SimpleMail-Sync", WinSync.syncMail(WinSync.node("enc", pass, evil.toString()), from = "mallory@evil.example"))
        assertTrue(SyncEngine(store, state).syncNow().ok)
        assertNull(store.load().firstOrNull { it.email.startsWith("mallory") })
        // Tablet hat ein eigenes, verschlüsseltes Dokument abgelegt und die übrigen entfernt
        val docs = WinSync.remoteDocs(); assertEquals(1, docs.size)
        assertTrue(SyncCrypto.isEncrypted(JSONObject(docs[0])))
        // Falsches Sync-Passwort: Fehlermeldung, nichts überschrieben
        state.setPassphrase("anders")
        val r = SyncEngine(store, state).syncNow()
        assertFalse(r.ok); assertTrue(r.message, r.message.contains("Sync-Passwort"))
        assertNotNull(WinSync.node("dec", pass, WinSync.remoteDocs().single()))
    }
}
