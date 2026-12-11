package de.simplemail.tablet

import de.simplemail.tablet.mail.MailClient
import de.simplemail.tablet.model.AccountColors
import de.simplemail.tablet.model.FolderRole
import de.simplemail.tablet.model.MailFolder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MailClientTest {
    /** Ausgangslage wie frisch gestartet: Alice ungelesen, Bob gelesen (andere Tests lesen mit) */
    @Before
    fun ausgangslage() {
        val p = java.util.Properties()
        val store = jakarta.mail.Session.getInstance(p).getStore("imap")
        store.connect("127.0.0.1", 1143, "ortie@test.local", TestServer.PASSWORD)
        val f = store.getFolder("INBOX")
        f.open(jakarta.mail.Folder.READ_WRITE)
        for (m in f.messages) m.setFlag(jakarta.mail.Flags.Flag.SEEN, m.subject == "Rechnung")
        f.close(false); store.close()
    }

    @Test
    fun ordnerUndRollen() {
        val c = MailClient(TestServer.account, TestServer.PASSWORD)
        try {
            val folders = c.folders()
            val names = folders.map { it.path }
            assertEquals("INBOX", folders.first().path)
            assertEquals(FolderRole.INBOX, folders.first().role)
            assertEquals("Posteingang", folders.first().name)
            assertTrue(folders.any { it.path == "Sent" && it.role == FolderRole.SENT })
            assertTrue(folders.any { it.path == "Trash" && it.role == FolderRole.TRASH })
            assertFalse("Sync-Ordner bleibt verborgen", names.contains(MailClient.SYNC_FOLDER))
            assertEquals(1, folders.first().unread)
        } finally { c.close() }
    }

    @Test
    fun mailsLadenUndLesen() {
        val c = MailClient(TestServer.account, TestServer.PASSWORD)
        try {
            val list = c.headers("INBOX")
            assertEquals(2, list.size)
            assertEquals("Bob Berger", list[0].fromName)        // neueste zuerst
            assertEquals("Rechnung", list[0].subject)
            assertTrue(list[0].seen)
            assertEquals("Alice Anders", list[1].fromName)
            assertFalse(list[1].seen)
            val content = c.content(list[1])!!
            assertTrue(content.text.contains("Hallo Ortie"))
            assertEquals("ortie@test.local", content.to)
            assertTrue("Gelesen-Markierung gesetzt", c.headers("INBOX").first { it.uid == list[1].uid }.seen)
        } finally { c.close() }
    }

    @Test
    fun anmeldungPruefen() {
        MailClient(TestServer.account, TestServer.PASSWORD).apply { check(); close() }
        val falsch = MailClient(TestServer.account, "falsch")
        val e = runCatching { falsch.check() }.exceptionOrNull()
        assertTrue(e != null)
        assertTrue(de.simplemail.tablet.ui.AppViewModel.message(e!!).startsWith("Anmeldung abgelehnt"))
    }

    @Test
    fun utf8Reparatur() {
        assertEquals("Rechnung März", MailClient.fixUtf8("Rechnung MÃ¤rz"))
        assertEquals("Grüße", MailClient.fixUtf8("Grüße"))          // echtes Latin-1 bleibt
        assertEquals("Ärger €", MailClient.fixUtf8("Ärger €"))
    }

    @Test
    fun kontofarbeWieMacUndWindows() {
        // Werte aus der Windows-Rechnung (accountColor in app.js)
        assertEquals(AccountColors.choices[4].first, AccountColors.of(TestServer.account))
        assertEquals(AccountColors.choices[1].first, AccountColors.of(TestServer.account.copy(email = "Max.Müller@web.de")))
        assertEquals("#ff3b30", AccountColors.of(TestServer.account.copy(color = "#FF3B30")))
    }

    @Test
    fun rollenordnerVomServerZuerst() {
        // WEB.DE-Fall: „Entwürfe“ (\Drafts) und „Drafts“ – der markierte gewinnt
        val a = "x"
        val list = listOf(
            MailFolder(a, "Drafts", "Entwürfe", 0, FolderRole.DRAFTS, specialUse = false),
            MailFolder(a, "Entwürfe", "Entwürfe", 0, FolderRole.DRAFTS, specialUse = true),
            MailFolder(a, "INBOX", "Posteingang", 0, FolderRole.INBOX, specialUse = false),
        )
        val sorted = MailClient.sortFolders(list)
        assertEquals(listOf("INBOX", "Entwürfe", "Drafts"), sorted.map { it.path })
        assertEquals(FolderRole.NONE, sorted[2].role)
        assertEquals("Drafts", sorted[2].name)
    }
}
