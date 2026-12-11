package de.simplemail.tablet

import de.simplemail.tablet.mail.Drafts
import de.simplemail.tablet.mail.MailClient
import de.simplemail.tablet.model.ComposeMode
import de.simplemail.tablet.model.Draft
import de.simplemail.tablet.model.DraftAttachment
import de.simplemail.tablet.model.FolderRole
import de.simplemail.tablet.ui.sanitizeHtml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Etappe 2: Mail-Aufbau, Antworten, Senden mit Gesendet-Kopie, Push per IDLE */
class MailZweiTest {
    private val acc = TestServer.account.copy(signature = "Viele Grüße\nOrtie")

    @Test
    fun htmlMailMitAnhangUndBild() {
        Imap.append("Tests", Imap.htmlMail("HTML-Test"), create = true)
        val c = MailClient(acc, TestServer.PASSWORD)
        try {
            val h = c.headers("Tests").first { it.subject == "HTML-Test" }
            assertEquals("<html-1@example.com>", h.messageId)
            val raw = c.raw(h)!!
            val content = MailClient.contentOf(h, raw)
            assertTrue(content.html.contains("<b>Ortie</b>"))
            assertTrue(content.text.contains("anbei die Rechnung"))
            assertTrue(content.hasRemoteContent)
            val pdf = content.attachments.first { !it.inline }
            assertEquals("rechnung.pdf", pdf.name)
            assertEquals("application/pdf", pdf.mime)
            assertEquals("%PDF-1.4", String(MailClient.attachmentBytes(raw, pdf.part)!!).lines().first())
            val logo = content.attachments.first { it.inline }
            assertEquals("logo@x", logo.contentId)
            assertEquals(0x89.toByte(), MailClient.attachmentBytes(raw, logo.part)!![0])
            // Skripte fliegen raus
            assertFalse(sanitizeHtml(content.html).contains("<script", ignoreCase = true))
            assertFalse(sanitizeHtml("<a href=\"javascript:x()\" onclick=\"y()\">a</a>").contains("javascript:"))
        } finally { c.close() }
    }

    @Test
    fun antwortenUndWeiterleitenWieWindows() {
        val c = MailClient(acc, TestServer.PASSWORD)
        try {
            Imap.append("Tests", Imap.htmlMail("Antwort-Test"), create = true)
            val h = c.headers("Tests").first { it.subject == "Antwort-Test" }
            val raw = c.raw(h)!!
            val content = MailClient.contentOf(h, raw)
            val r = Drafts.reply(ComposeMode.REPLY, acc, h, content) { MailClient.attachmentBytes(raw, it) }
            assertEquals("carla@example.com", r.to)
            assertEquals("", r.cc)
            assertEquals("Re: Antwort-Test", r.subject)
            assertTrue(r.body.startsWith("\n\n-- \nViele Grüße\nOrtie\n\nAm 12. November 2026 um 08:30 schrieb Carla Conrad:\n> Hallo Ortie"))
            assertEquals("<html-1@example.com>", r.inReplyTo)
            val all = Drafts.reply(ComposeMode.REPLY_ALL, acc, h, content) { null }
            assertEquals("dora@example.com", all.cc)        // eigene Adresse fällt weg
            val fwd = Drafts.reply(ComposeMode.FORWARD, acc, h, content) { MailClient.attachmentBytes(raw, it) }
            assertEquals("WG: Antwort-Test", fwd.subject)
            assertEquals(listOf("rechnung.pdf"), fwd.attachments.map { it.name })
            assertTrue(fwd.body.contains("---------- Weitergeleitete Nachricht ----------\nVon: Carla Conrad <carla@example.com>"))
            assertEquals("Re: x", Drafts.reply(ComposeMode.REPLY, acc, h.copy(subject = "Re: x"), content) { null }.subject)
        } finally { c.close() }
    }

    @Test
    fun sendenLegtKopieInGesendetAb() {
        val c = MailClient(acc, TestServer.PASSWORD)
        try {
            val subject = "Gesendet-Test " + System.nanoTime()
            val d = Draft(
                accountId = acc.id, to = "Alice Anders <alice@example.com>; bob@example.com", subject = subject,
                body = "Hallo Alice, Grüße aus Dänemark – äöü ß.", inReplyTo = "<orig@x>", references = "<orig@x>",
                attachments = listOf(DraftAttachment("notiz.txt", "text/plain", 5) { "Notiz".toByteArray() }),
            )
            assertEquals(null, c.send(d, "Sent"))
            val h = c.headers("Sent").first { it.subject == subject }
            assertTrue(h.seen)
            val content = MailClient.contentOf(h, c.raw(h)!!)
            assertTrue(content.text.contains("Grüße aus Dänemark – äöü ß"))
            assertEquals(listOf("alice@example.com", "bob@example.com"), content.toAddresses)
            assertEquals(listOf("notiz.txt"), content.attachments.map { it.name })
            assertTrue(content.references.contains("<orig@x>"))
        } finally { c.close() }
    }

    @Test
    fun ungueltigeAdresseWirdGemeldet() {
        val e = runCatching { MailClient.parseAddresses("alice@example.com, kein-at") }.exceptionOrNull()
        assertNotNull(e)
        assertTrue(e!!.message!!.startsWith("Ungültige Adresse"))
    }

    @Test
    fun pushMeldetNeueMail() {
        val watcher = MailClient(acc, TestServer.PASSWORD)
        val latch = CountDownLatch(1)
        var got = ""
        val running = java.util.concurrent.atomic.AtomicBoolean(true)
        val t = Thread {
            runCatching { watcher.watch("INBOX", { running.get() }) { list -> got = list.joinToString { it.subject }; latch.countDown() } }
        }.apply { isDaemon = true; start() }
        Thread.sleep(1500)
        Imap.append("INBOX", Imap.htmlMail("Push-Test"))
        assertTrue("Push kam nicht an", latch.await(15, TimeUnit.SECONDS))
        assertEquals("Push-Test", got)
        running.set(false)
        watcher.stopWatch()
        t.join(5000)
        // Aufräumen, damit die anderen Tests ihre 2 Mails im Posteingang vorfinden
        Imap.withFolder("INBOX") { f ->
            f.messages.filter { it.subject == "Push-Test" }.forEach { it.setFlag(jakarta.mail.Flags.Flag.DELETED, true) }
            f.expunge()
        }
        assertEquals(FolderRole.INBOX, MailClient(acc, TestServer.PASSWORD).let { cl -> cl.folders().first().role.also { cl.close() } })
    }
}
