package de.simplemail.tablet

import de.simplemail.tablet.logic.Contacts
import de.simplemail.tablet.logic.RuleRunner
import de.simplemail.tablet.logic.Rules
import de.simplemail.tablet.logic.Smart
import de.simplemail.tablet.logic.Snoozes
import de.simplemail.tablet.mail.MailClient
import de.simplemail.tablet.model.MailHeader
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar

/** 0.4: Einteilung, Regeln, Sperrliste, Verschieben/Löschen/Suche, „Später“, Adressvorschläge – gleiche Fälle wie Windows */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AlltagTest {
    private val client = MailClient(TestServer.account, TestServer.PASSWORD)

    @After
    fun tearDown() = client.close()

    private fun mail(from: String, name: String, subj: String, extra: String = "", body: String = "Text") =
        "From: $name <$from>\r\nTo: ortie@test.local\r\nSubject: $subj\r\n${extra}Date: Thu, 13 Nov 2026 12:00:00 +0100\r\n" +
            "Message-ID: <${java.util.UUID.randomUUID()}@x>\r\nContent-Type: text/plain; charset=utf-8\r\n\r\n$body\r\n"

    private fun fresh(path: String) = Imap.withFolder(path, create = true) { f ->
        f.messages.forEach { it.setFlag(jakarta.mail.Flags.Flag.DELETED, true) }; f.expunge()
    }

    private val unsub = "List-Unsubscribe: <https://shop.example/abmelden>\r\n"

    @Test
    fun einordnungWieWindows() {
        fresh("Einordnung")
        listOf(
            mail("info@shop.example", "Shop", "Ihre Bestellung wurde versandt", unsub),
            mail("info@shop.example", "Shop", "Herbst-Angebote für Sie", unsub),
            mail("mitglieder@verein.example", "Verein", "Rundbrief November", "List-Id: <verein.example>\r\n"),
            mail("no-reply@bank.example", "Bank", "Neuer Kontoauszug"),
            mail("walter.noreplyfan@example.com", "Walter", "Hallo"),
            mail("max.muster@googlemail.com", "Max", "Fotos vom Wochenende", unsub),
            mail("carla@example.com", "Carla", "Mittagessen?"),
            mail("newsletter@zeitung.example", "Zeitung", "Heute"),
            mail("kalender@firma.example", "Firma", "Einladung", "Auto-Submitted: auto-generated\r\n"),
        ).forEach { Imap.append("Einordnung", it) }
        val cats = client.headers("Einordnung").associate { it.subject to it.category }
        assertEquals("notification", cats["Ihre Bestellung wurde versandt"])
        assertEquals("newsletter", cats["Herbst-Angebote für Sie"])
        assertEquals("newsletter", cats["Rundbrief November"])
        assertEquals("notification", cats["Neuer Kontoauszug"])
        assertEquals("personal", cats["Hallo"])
        assertEquals("newsletter", cats["Fotos vom Wochenende"])
        assertEquals("personal", cats["Mittagessen?"])
        assertEquals("newsletter", cats["Heute"])
        assertEquals("notification", cats["Einladung"])
        // Kontakt mit gmail.com-Adresse, Mail von googlemail.com → Persönlich; selbst gewählte Kategorie hat Vorrang
        val known = setOf(Smart.normAddr("max.muster@gmail.com"))
        assertEquals("personal", Smart.personalCategory("newsletter", "max.muster@googlemail.com", known, emptyMap()))
        assertEquals("newsletter", Smart.personalCategory("personal", "carla@example.com", known, mapOf("carla@example.com" to "newsletter")))
        // Empfänger für Regeln enthalten List-Id
        assertTrue(client.headers("Einordnung").first { it.subject == "Rundbrief November" }.recipients.contains("verein.example"))
    }

    @Test
    fun regelnWieWindows() {
        val h = MailHeader("a", "INBOX", 1, "Ihre Rechnung Nr. 5", "Shop GmbH", "rechnung@shop.example", 0, false, false,
            to = "Ortie <ortie@test.local>", recipients = "Ortie <ortie@test.local> verteiler@firma.example")
        fun rule(match: String, vararg conds: Triple<String, String, String>) = Rules.Rule("r", "R", "ortie@test.local", JSONObject()
            .put("match", match).put("conditions", org.json.JSONArray(conds.map { JSONObject().put("field", it.first).put("op", it.second).put("value", it.third) })))
        assertTrue(Rules.matches(rule("all", Triple("from", "contains", "shop.example")), h))
        assertTrue(Rules.matches(rule("all", Triple("from", "equals", "Shop GmbH")), h))
        assertTrue(Rules.matches(rule("all", Triple("to", "contains", "verteiler@")), h))
        assertTrue(Rules.matches(rule("all", Triple("subject", "contains", "mahnung, rechnung")), h))
        assertFalse(Rules.matches(rule("all", Triple("subject", "notContains", "mahnung; rechnung")), h))
        assertFalse(Rules.matches(rule("all", Triple("subject", "contains", "rechnung"), Triple("from", "endsWith", "@bank.de")), h))
        assertTrue(Rules.matches(rule("any", Triple("subject", "contains", "rechnung"), Triple("from", "endsWith", "@bank.de")), h))
        assertFalse(Rules.matches(rule("all", Triple("subject", "contains", " ")), h))
        // Sperrliste: Adresse oder Domain samt Subdomains
        val blocked = JSONObject().put("spam@evil.example", JSONObject().put("updatedAt", 1)).put("@werbung.example", JSONObject().put("updatedAt", 1))
            .put("alt@weg.example", JSONObject().put("deleted", true).put("updatedAt", 1))
        assertTrue(Rules.isBlocked("Spam@Evil.example", blocked))
        assertTrue(Rules.isBlocked("x@werbung.example", blocked)); assertTrue(Rules.isBlocked("x@mail.werbung.example", blocked))
        assertFalse(Rules.isBlocked("alt@weg.example", blocked)); assertFalse(Rules.isBlocked("x@evil.example", blocked))
    }

    @Test
    fun regelnAufNeueMails() {
        fresh("INBOX/Regeltest".let { "Regeltest" }); fresh("Newsletter"); fresh("Spam")
        val dir = kotlin.io.path.createTempDirectory("sm-rules").toFile()
        val runner = RuleRunner(dir)
        Imap.append("Regeltest", mail("alt@example.com", "Alt", "Schon da"))
        val first = client.page("Regeltest")
        assertTrue("erster Abruf: nichts ist neu", runner.newSinceLastCheck("a", "Regeltest", first.uidValidity, first.headers).isEmpty())
        Imap.append("Regeltest", mail("news@verlag.example", "Verlag", "Neue Ausgabe"))
        Imap.append("Regeltest", mail("spam@evil.example", "Evil", "Gewinn"))
        Imap.append("Regeltest", mail("freund@example.com", "Freund", "Hallo"))
        val page = client.page("Regeltest")
        val fresh = runner.newSinceLastCheck("a", "Regeltest", page.uidValidity, page.headers)
        assertEquals(3, fresh.size)
        val rules = JSONObject().put("r1", JSONObject().put("id", "r1").put("name", "Newsletter").put("accountEmail", "ortie@test.local")
            .put("conditions", org.json.JSONArray().put(JSONObject().put("field", "from").put("op", "contains").put("value", "news@")))
            .put("actions", JSONObject().put("moveTo", "Newsletter").put("markRead", true)).put("updatedAt", 1))
            .put("r2", JSONObject().put("id", "r2").put("accountEmail", "andere@test.local").put("conditions", org.json.JSONArray()
                .put(JSONObject().put("field", "any").put("value", "Hallo"))).put("actions", JSONObject().put("moveTo", "Newsletter")))
        val blocked = JSONObject().put("spam@evil.example", JSONObject().put("updatedAt", 1))
        val r = runner.apply(client, TestServer.account, client.folders(), "Regeltest", fresh, rules, blocked)
        assertEquals(1, r.hits); assertEquals(1, r.blocked); assertEquals(2, r.moved.size)
        assertEquals(listOf("Alt", "Freund"), client.headers("Regeltest").map { it.fromName }.sorted())
        val nl = client.headers("Newsletter").single()
        assertEquals("Neue Ausgabe", nl.subject); assertTrue("als gelesen markiert", nl.seen)
        assertEquals("Gewinn", client.headers("Spam").single().subject)
        // Beim nächsten Abruf ist nichts mehr neu
        val again = client.page("Regeltest")
        assertTrue(runner.newSinceLastCheck("a", "Regeltest", again.uidValidity, again.headers).isEmpty())
    }

    @Test
    fun verschiebenLoeschenSuchen() {
        fresh("Aktionen"); fresh("Ziel")
        Imap.append("Aktionen", mail("carla@example.com", "Carla", "Urlaubsfotos", body = "Die Bilder vom Gardasee"))
        Imap.append("Aktionen", mail("dora@example.com", "Dora", "Termin", body = "Bis Montag"))
        Imap.append("Aktionen", mail("emil@example.com", "Emil", "Frage", body = "Kurze Frage"))
        // Serversuche findet auch Wörter im Text
        assertEquals(listOf("Urlaubsfotos"), client.search("Aktionen", "Gardasee").map { it.subject })
        assertEquals(listOf("Termin"), client.search("Aktionen", "dora").map { it.subject })
        val list = client.headers("Aktionen")
        client.move("Aktionen", list.filter { it.subject != "Frage" }.map { it.uid }, "Ziel")
        assertEquals(setOf("Urlaubsfotos", "Termin"), client.headers("Ziel").map { it.subject }.toSet())
        // Löschen → Papierkorb; markieren/gelesen
        val frage = client.headers("Aktionen").single()
        client.setFlags("Aktionen", listOf(frage.uid), jakarta.mail.Flags.Flag.FLAGGED, true)
        assertTrue(client.headers("Aktionen").single().flagged)
        client.delete("Aktionen", listOf(frage.uid), "Trash")
        assertTrue(client.headers("Aktionen").isEmpty())
        assertTrue(client.headers("Trash").any { it.subject == "Frage" })
        // In ein anderes Konto: Rohdaten anhängen (hier gleiches Postfach, anderer Ordner)
        val t = client.headers("Ziel").first { it.subject == "Termin" }
        client.append("Aktionen", client.raw(t)!!, true)
        assertTrue(client.headers("Aktionen").single().seen)
    }

    @Test
    fun spaeterUndVorschlaege() {
        // Zeitpunkte wie Windows (Mittwoch 10.12.2026, 10:00)
        val now = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 10, 10, 0, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
        val opts = Snoozes.options(now)
        assertEquals(listOf("In 3 Stunden", "Heute Abend (18:00)", "Morgen früh (8:00)", "Am Wochenende (Sa 9:00)", "Nächste Woche (Mo 8:00)"), opts.map { it.first })
        val cal = Calendar.getInstance()
        cal.timeInMillis = opts[3].second; assertEquals(Calendar.SATURDAY, cal.get(Calendar.DAY_OF_WEEK)); assertEquals(9, cal.get(Calendar.HOUR_OF_DAY))
        cal.timeInMillis = opts[4].second; assertEquals(Calendar.MONDAY, cal.get(Calendar.DAY_OF_WEEK)); assertEquals(14, cal.get(Calendar.DAY_OF_MONTH))
        // Eintrag im Windows-Format, Abgleich per Message-ID
        val h = MailHeader("a", "INBOX", 7, "Betreff", "Alice", "alice@example.com", 0, true, false, "<m1@x>")
        val e = Snoozes.newEntry("Ortie@Test.local", h, opts[0].second, now)
        assertEquals("ortie@test.local", e.getString("accountEmail")); assertTrue(e.getString("until").endsWith("Z"))
        val entry = Snoozes.entries(JSONObject().put(Snoozes.keyFor("ortie@test.local", h), e)).single()
        assertEquals("ortie@test.local|<m1@x>", entry.key)
        assertEquals(opts[0].second, entry.until)
        assertTrue(Snoozes.matches(entry, h.copy(uid = 99), "ortie@test.local"))
        assertFalse(Snoozes.matches(entry, h.copy(messageId = "<anders@x>"), "ortie@test.local"))
        assertEquals(1765357200000L, Snoozes.parseTime("2025-12-10T09:00:00.000Z"))

        // Adressvorschläge: Kontakte zuerst nach Anfang, ohne eigene Adresse und noreply
        val contacts = Contacts.live(JSONObject()
            .put("k1", JSONObject().put("id", "k1").put("name", "Carla Conrad").put("emails", org.json.JSONArray().put("carla@example.com")).put("updatedAt", 1))
            .put("k2", JSONObject().put("id", "k2").put("name", "Alt").put("deleted", true).put("emails", org.json.JSONArray().put("carlo@example.com"))))
        val mails = listOf(MailHeader("a", "INBOX", 1, "s", "Oscar", "oscar.car@example.com", 0, true, false, to = "Ortie <ortie@test.local>, \"Bernd\" <bernd.carl@example.com>"),
            MailHeader("a", "INBOX", 2, "s", "Shop", "noreply@car.example", 0, true, false))
        val pool = Contacts.pool(contacts, mails, setOf("ortie@test.local"))
        val s = Contacts.suggestions("dora@x.de, car", pool)
        assertEquals("carla@example.com", s.first().email)
        assertTrue(s.any { it.email == "oscar.car@example.com" }); assertTrue(s.any { it.email == "bernd.carl@example.com" })
        assertFalse(s.any { it.email.contains("noreply") || it.email == "carlo@example.com" })
        assertEquals("dora@x.de, Carla Conrad <carla@example.com>, ", Contacts.complete("dora@x.de, car", s.first()))
        assertTrue(Contacts.suggestions("c", pool).isEmpty())
    }
}
