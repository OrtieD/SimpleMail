package de.simplemail.tablet

import de.simplemail.tablet.logic.RuleRunner
import de.simplemail.tablet.logic.Security
import de.simplemail.tablet.mail.MailClient
import de.simplemail.tablet.model.Security as Sec
import de.simplemail.tablet.ui.sanitizeHtml
import de.simplemail.tablet.ui.trackerCount
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** 0.5 Sicherheit: Gegenprobe mit dem Windows-Code (security.js) und Prüfungen gegen den Testserver */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SicherheitTest {
    private val client = MailClient(TestServer.account, TestServer.PASSWORD)

    @After
    fun tearDown() = client.close()

    private val urls = listOf(
        "https://shop.list-manage.com/track/open.php?u=1", "https://cdn.example.com/bild.png", "https://news.example.com/o.gif?id=3",
        "https://x.example.com/pixel.gif", "https://example.com/seite?utm_source=nl&id=5&fbclid=abc", "https://example.com/a?b=1",
        "https://example.com/?utm_medium=mail", "mailto:a@b.de", "//awstrack.me/x",
    )

    /** Testfälle: Phishing-Arten, Absenderprüfung, Links, Newsletter, Spam-Betreffs */
    private fun cases(): JSONArray = JSONArray().apply {
        fun c(fromName: String, fromAddress: String, subject: String = "", html: String = "", auth: String? = null, unsub: String? = null,
              unsubPost: String? = null, spamFlag: String? = null, spamStatus: String? = null) = put(JSONObject().put("fromName", fromName)
            .put("fromAddress", fromAddress).put("subject", subject).put("html", html).putOpt("auth", auth).putOpt("unsub", unsub)
            .putOpt("unsubPost", unsubPost).putOpt("spamFlag", spamFlag).putOpt("spamStatus", spamStatus).put("urls", JSONArray(urls)))
        c("PayPal Service", "service@paypa1-secure.com", "Ihr Konto wurde gesperrt")
        c("Kundenservice", "info@paypal-sicherheit.de", "Bitte bestätigen")
        c("PayPal", "service@paypal.de", "Ihre Zahlung")
        c("Sparkasse Köln", "info@sparkasse-koelnbonn.de", "Kontoauszug")
        c("Sparkasse", "info@banking-online.ru", "Wichtig")
        c("chef@firma.de", "x@evil.example", "Rechnung")
        c("max@gmail.com", "max@googlemail.com", "Hallo")
        c("Bank", "info@bank.example", "Hallo", auth = "mx.web.de; spf=pass smtp.mailfrom=bank.example; dkim=pass; dmarc=fail (p=reject)")
        c("Bank", "info@bank.example", "Hallo", auth = "mx.web.de; spf=fail smtp.mailfrom=bank.example")
        c("Bank", "info@bank.example", "Hallo", auth = "mx; dmarc=fail (p=none) header.from=bank.example")
        c("Shop", "news@shop.example", "Angebote", html = "<a href=\"https://evil.example/login\">www.shop.example</a>")
        c("Shop", "news@shop.example", "Angebote", html = "<a href=\"https://track.example/x\">www.shop.example</a>",
            unsub = "<https://shop.example/ab>, <mailto:ab@shop.example?subject=weg>", unsubPost = "List-Unsubscribe=One-Click")
        c("Gewinn", "win@lotto.example", "SIE HABEN GEWONNEN!!! Lotto")
        c("Anna", "anna@example.com", "Treffen morgen", spamFlag = "YES")
        c("Anna", "anna@example.com", "Treffen", spamStatus = "Yes, score=9")
        c("", "kaputt", "BITCOIN JETZT KAUFEN €€€")
        c("DHL Paket", "noreply@dhl.de", "Ihre Sendung")
        c("Microsoft 365", "admin@m1crosoft-online.com", "Passwort läuft ab")
    }

    @Test
    fun gegenprobeMitWindows() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "test-server/win-security-check.js").exists() }
        val input = cases()
        val p = ProcessBuilder("node", File(root, "test-server/win-security-check.js").path).start()
        p.outputStream.use { it.write(input.toString().toByteArray()) }
        val out = JSONArray(p.inputStream.readBytes().toString(Charsets.UTF_8))
        assertEquals(p.errorStream.readBytes().toString(Charsets.UTF_8), 0, p.waitFor())
        for (i in 0 until input.length()) {
            val c = input.getJSONObject(i)
            val w = out.getJSONObject(i)
            val auth = c.optString("auth").ifEmpty { null }
            val a = Security.analyze(c.getString("fromName"), c.getString("fromAddress"), c.getString("html"), auth,
                c.optString("unsub").ifEmpty { null }, c.optString("unsubPost").ifEmpty { null })
            val what = "Fall $i (${c.getString("fromAddress")})"
            assertEquals(what, (0 until w.getJSONArray("warnings").length()).map { w.getJSONArray("warnings").getString(it) }, a.warnings)
            val wu = w.optJSONObject("unsubscribe")
            assertEquals(what, wu?.let { Security.Unsubscribe(it.optString("url").ifEmpty { null }.takeIf { _ -> !it.isNull("url") },
                it.optString("mailto").ifEmpty { null }.takeIf { _ -> !it.isNull("mailto") }, it.getBoolean("oneClick")) }, a.unsubscribe)
            val h = mapOf("authentication-results" to auth, "x-spam-flag" to c.optString("spamFlag").ifEmpty { null },
                "x-spam-status" to c.optString("spamStatus").ifEmpty { null })
            val s = Security.spamScore(c.getString("fromName"), c.getString("fromAddress"), c.getString("subject")) { h[it] }
            assertEquals(what, w.getInt("score"), s.score)
            assertEquals(what, (0 until w.getJSONArray("reasons").length()).map { w.getJSONArray("reasons").getString(it) }, s.reasons)
            assertEquals(what, w.getBoolean("authFailed"), Security.authFailed(auth))
            urls.forEachIndexed { j, u ->
                assertEquals("Tracker $u", w.getJSONArray("tracker").getBoolean(j), Security.isTrackerUrl(u))
                assertEquals("Link $u", w.getJSONArray("clean").getString(j), Security.cleanLinkUrl(u))
            }
        }
        // Mindestens die erwarteten Treffer (damit die Gegenprobe nicht leer durchläuft)
        assertTrue(out.getJSONObject(0).getJSONArray("warnings").length() > 0)
        assertTrue(out.getJSONObject(12).getInt("score") >= 4)
    }

    @Test
    fun anhaengeUndHtml() {
        // Programme/Apps gesperrt, auch getarnt mit Leerzeichen/Punkt/Steuerzeichen am Ende
        for (n in listOf("rechnung.apk", "Rechnung.pdf.exe", "x.exe ", "x.exe.", "foto‮gpj.apk", "update.APK", "tool.sh"))
            assertEquals(n, "blocked", Security.fileRisk(n))
        // 1.1.2: gemeinsame Liste mit Windows/Mac
        for (n in listOf("zugang.rdp", "sandbox.wsb", "start.jnlp", "addin.vsto", "daten.iqy", "tabelle.slk", "hilfe.dll", "profil.mobileconfig", "lib.dylib"))
            assertEquals(n, "blocked", Security.fileRisk(n))
        for (n in listOf("Bericht.docm", "seite.html", "daten.zip")) assertEquals(n, "dangerous", Security.fileRisk(n))
        for (n in listOf("archiv.7z", "paket.rar", "daten.xml")) assertEquals(n, "dangerous", Security.fileRisk(n))
        for (n in listOf("Rechnung.pdf", "Foto.jpg", "Brief.docx")) assertEquals(n, "", Security.fileRisk(n))
        // 1.1.3: „Kein Spam“ blendet nur Warnungen zur Absenderprüfung aus
        val w = listOf("Der Mailserver konnte nicht bestätigen, dass die Mail wirklich von x.de stammt (DMARC fehlgeschlagen).",
            "Ein Link zeigt „a“, führt aber zu „b“.")
        assertEquals(w, Security.visibleWarnings("info@x.de", w, emptySet()))
        assertEquals(listOf(w[1]), Security.visibleWarnings("Info@X.de", w, setOf("info@x.de")))
        assertTrue(Security.isAuthWarning("Die Absenderprüfung des Mailservers ist fehlgeschlagen (SPF) – Absender evtl. gefälscht."))
        assertFalse(Security.cleanFileName("../../etc/passwd").startsWith("."))
        assertFalse(Security.cleanFileName("../../etc/passwd").contains("/"))
        assertEquals("_con.txt", Security.cleanFileName("con.txt"))

        // HTML: Formulare, Skripte, Ereignisse, Zählpixel raus
        val html = "<form action=\"https://evil.example/login\"><input name=pw></form><script>alert(1)</script>" +
            "<img src=\"https://shop.example/a.png\" onerror=\"x()\"><img src=\"https://t.example/p.gif\" width=\"1\" height=\"1\">" +
            "<a href=\"https://x.example\" ping=\"https://t.example/ping\">x</a><img src=\"https://shop.list-manage.com/track/open.php?u=1\">"
        val clean = sanitizeHtml(html)
        assertFalse(clean.contains("<form", true)); assertFalse(clean.contains("<script", true)); assertFalse(clean.contains("onerror"))
        assertFalse(clean.contains("p.gif")); assertFalse(clean.contains("ping="))
        assertTrue(clean.contains("a.png"))
        assertEquals(2, trackerCount(html))
    }

    @Test
    fun nurVerschluesselteServer() {
        val plain = TestServer.account.copy(id = "x", imapHost = "imap.example.com", smtpHost = "smtp.example.com")
        val c = MailClient(plain, "x")
        val e = runCatching { c.check() }.exceptionOrNull()
        assertTrue(e?.message.orEmpty(), e?.message.orEmpty().contains("nur für einen Testserver"))
        c.close()
        // Testserver auf dem Gerät bleibt erlaubt
        client.check()
        assertTrue(MailClient.isLoopback("127.0.0.1") && !MailClient.isLoopback("127.example.com".let { "imap.$it" }))
        assertEquals(Sec.NONE, TestServer.account.imapSecurity)
    }

    private fun mail(from: String, name: String, subj: String, extra: String = "") =
        "From: $name <$from>\r\nTo: ortie@test.local\r\nSubject: $subj\r\n${extra}Date: Thu, 13 Nov 2026 12:00:00 +0100\r\n" +
            "Message-ID: <${java.util.UUID.randomUUID()}@x>\r\nContent-Type: text/plain; charset=utf-8\r\n\r\nText\r\n"

    @Test
    fun spamfilterVerschiebtNeueMails() {
        val subjects = listOf("GEWINNSPIEL GEWONNEN!!!", "Paket kommt", "Treffen Freitag")
        Imap.withFolder("INBOX") { f -> f.messages.filter { it.subject in subjects }.forEach { it.setFlag(jakarta.mail.Flags.Flag.DELETED, true) }; f.expunge() }
        Imap.withFolder("Spam", create = true) { f -> f.messages.forEach { it.setFlag(jakarta.mail.Flags.Flag.DELETED, true) }; f.expunge() }
        Imap.append("INBOX", mail("win@lotto.example", "Lotto", subjects[0], "X-Spam-Flag: YES\r\n"))
        Imap.append("INBOX", mail("noreply@dhl-paket-info.com", "DHL Paket", subjects[1],
            "Authentication-Results: mx.test.local; spf=fail smtp.mailfrom=dhl-paket-info.com\r\n"))
        // Kontakt mit fehlgeschlagener Prüfung, aber ohne Spam-Punkte genug → bleibt; Kontakt mit Spam-Kennzeichnung → bleibt (bekannt)
        Imap.append("INBOX", mail("freund@example.com", "Freund", subjects[2], "X-Spam-Flag: YES\r\n"))
        val list = client.headers("INBOX").filter { it.subject in subjects }
        assertEquals(3, list.size)
        assertTrue(list.first { it.subject == subjects[1] }.authFailed)
        val dir = kotlin.io.path.createTempDirectory("sm-spam").toFile()
        val r = RuleRunner(dir).apply(client, TestServer.account, client.folders(), "INBOX", list, JSONObject(), JSONObject(),
            RuleRunner.SpamFilter(true, "medium", setOf("ortie@test.local"), setOf("freund@example.com")))
        assertEquals(2, r.spam)
        val inSpam = Imap.withFolder("Spam") { f -> f.messages.map { it.subject } }
        assertTrue(inSpam.toString(), subjects[0] in inSpam && subjects[1] in inSpam)
        val inbox = Imap.withFolder("INBOX") { f -> f.messages.map { it.subject } }
        assertTrue(subjects[2] in inbox)
        Imap.withFolder("INBOX") { f -> f.messages.filter { it.subject in subjects }.forEach { it.setFlag(jakarta.mail.Flags.Flag.DELETED, true) }; f.expunge() }
    }
}
