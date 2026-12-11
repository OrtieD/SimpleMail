package de.simplemail.tablet

import de.simplemail.tablet.logic.Ics
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.io.File
import java.util.TimeZone
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Einladungen/Meeting-Links: Kotlin-Port gegen den Windows-Code (ics.js) geprüft */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class IcsTest {
    private fun cal(method: String?, vararg ev: String) = buildString {
        append("BEGIN:VCALENDAR\r\nPRODID:-//Test//DE\r\nVERSION:2.0\r\n")
        if (method != null) append("METHOD:$method\r\n")
        append("BEGIN:VTIMEZONE\r\nTZID:W. Europe Standard Time\r\nBEGIN:STANDARD\r\nDTSTART:16010101T030000\r\nEND:STANDARD\r\nEND:VTIMEZONE\r\n")
        append("BEGIN:VEVENT\r\n"); ev.forEach { append(it).append("\r\n") }; append("END:VEVENT\r\nEND:VCALENDAR\r\n")
    }

    private fun cases(): JSONArray {
        val a = JSONArray()
        // Outlook/Teams: Windows-Zeitzone, gefaltete Zeilen, VALARM, Escapes, CN mit Doppelpunkt
        a.put(JSONObject().put("me", "ortie@test.local").put("meName", "Ortie").put("ps", "ACCEPTED").put("ics", cal("REQUEST",
            "UID:040000008200E00074C5B7101A82E008", "SEQUENCE:2",
            "SUMMARY;LANGUAGE=de-DE:Projektbesprechung\\, Planung\\; Teil 2 – Überblick über Änderungen und Zuständigkeite",
            " n im Team",
            "DTSTART;TZID=W. Europe Standard Time:20261214T100000", "DTEND;TZID=W. Europe Standard Time:20261214T113000",
            "LOCATION:Microsoft Teams-Besprechung",
            "DESCRIPTION:Hallo\\nbitte teilnehmen.\\n\\nhttps://teams.microsoft.com/l/meetup-join/19%3ameeting_abc%40thread.v2/0?context=%7b%22Tid%22%7d",
            "ORGANIZER;CN=\"Müller, Anna: Vertrieb\":mailto:anna@firma.example",
            "ATTENDEE;ROLE=REQ-PARTICIPANT;PARTSTAT=NEEDS-ACTION;RSVP=TRUE;CN=Ortie:mailto:ortie@test.local",
            "ATTENDEE;ROLE=OPT-PARTICIPANT;CN=Bert:MAILTO:bert@firma.example",
            "X-MICROSOFT-SKYPETEAMSMEETINGURL:https://teams.microsoft.com/l/meetup-join/19%3ameeting_abc%40thread.v2/0?context=%7b%22Tid%22%7d",
            "BEGIN:VALARM", "TRIGGER:-PT15M", "DESCRIPTION:Erinnerung", "SUMMARY:falsch", "END:VALARM", "STATUS:CONFIRMED")))
        // Google: ganztägig, X-GOOGLE-CONFERENCE, Absage
        a.put(JSONObject().put("me", "ortie@test.local").put("ps", "DECLINED").put("ics", cal("REQUEST",
            "UID:abc123@google.com", "SUMMARY:Teamtag", "DTSTART;VALUE=DATE:20261220", "DTEND;VALUE=DATE:20261222",
            "ORGANIZER;CN=Chef:mailto:chef@gmail.example", "X-GOOGLE-CONFERENCE:https://meet.google.com/abc-defg-hij")))
        // Zoom im Text hinter Safe Links, DURATION, UTC, Serientermin
        a.put(JSONObject().put("me", "ortie@test.local").put("ps", "TENTATIVE").put("ics", cal("REQUEST",
            "UID:z1", "SUMMARY:Zoom-Call", "DTSTART:20261215T080000Z", "DURATION:PT45M", "RECURRENCE-ID:20261215T080000Z",
            "DESCRIPTION:Beitreten: https://eur01.safelinks.protection.outlook.com/?url=https%3A%2F%2Fus02web.zoom.us%2Fj%2F123456789%3Fpwd%3Dabc&data=x.",
            "ORGANIZER:mailto:z@zoom.example")))
        // Absage und Antwort, lokale Zeit ohne Zone, Datum ohne Ende
        a.put(JSONObject().put("ics", cal("CANCEL", "UID:c1", "SUMMARY:Fällt aus", "DTSTART:20261216T140000", "STATUS:CANCELLED")))
        a.put(JSONObject().put("ics", cal("REPLY", "UID:r1", "SUMMARY:Abstimmung", "DTSTART;TZID=Europe/Berlin:20260701T090000",
            "ATTENDEE;PARTSTAT=ACCEPTED;CN=Bert:mailto:bert@firma.example")))
        a.put(JSONObject().put("ics", cal(null, "UID:p1", "SUMMARY:Ohne Methode", "DTSTART;VALUE=DATE:20261231",
            "LOCATION:Jitsi https://meet.jit.si/SimpleMail-Test", "URL:https://example.org/info")))
        // Nur Meeting-Links in Texten (Mails ohne Einladung)
        a.put(JSONObject().put("texts", JSONArray(listOf("Kein Link hier", "<a href=\"https://www.google.com/url?q=https://meet.google.com/xyz-abcd-efg&amp;sa=D\">Meet</a>"))))
        a.put(JSONObject().put("texts", JSONArray(listOf("Bitte https://zoom.us/j/987654321?pwd=xyz. und https://teams.live.com/meet/9341"))))
        a.put(JSONObject().put("texts", JSONArray(listOf("https://firma.webex.com/firma/j.php?MTID=m123), danke", ""))))
        a.put(JSONObject().put("texts", JSONArray(listOf("Website https://example.org/zoom.us/j/1 und https://whereby.com/raum"))))
        a.put(JSONObject().put("texts", JSONArray(listOf("http://zoom.us/j/1 ohne https"))))
        // Einladung erstellen (buildRequest): Teams mit Umlauten/Kommas, ganztägig ohne Link
        val org = JSONObject().put("email", "ortie@test.local").put("name", "Ortie \"O\" Test")
        a.put(JSONObject().put("request", JSONObject().put("uid", "abc@simplemail").put("summary", "Planung, Teil 2; Überblick über alle Änderungen im nächsten Quartal")
            .put("start", 1765702800000L).put("end", 1765706400000L).put("allDay", false).put("location", "").put("description", "Bitte vorbereiten\nDanke")
            .put("meetingUrl", "https://teams.microsoft.com/l/meetup-join/19%3ameeting_x%40thread.v2/0").put("organizer", org)
            .put("attendees", JSONArray().put(JSONObject().put("email", "bert@firma.example").put("name", "Bert Müller")).put(JSONObject().put("email", "c@x.example").put("name", "")))))
        a.put(JSONObject().put("request", JSONObject().put("uid", "d@simplemail").put("summary", "Teamtag").put("start", 1766185200000L).put("end", 1766271600000L)
            .put("allDay", true).put("location", "Berlin").put("description", "").put("meetingUrl", "").put("organizer", org)
            .put("attendees", JSONArray().put(JSONObject().put("email", "bert@firma.example").put("name", "Bert")))))
        return a
    }

    private fun meetingJson(m: Ics.Meeting?) = m?.let { JSONObject().put("provider", it.provider).put("name", it.name).put("url", it.url) }

    private fun personJson(p: Ics.Person?) = p?.let { JSONObject().put("email", it.email).put("name", it.name).put("partstat", it.partstat).put("role", it.role) }

    @Test fun gegenprobeMitWindows() {
        val old = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
        try {
            val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "test-server/win-ics-check.js").exists() }
            val input = cases()
            val pb = ProcessBuilder("node", File(root, "test-server/win-ics-check.js").path)
            pb.environment()["TZ"] = "Europe/Berlin"
            val p = pb.start()
            p.outputStream.use { it.write(input.toString().toByteArray()) }
            val out = JSONArray(p.inputStream.readBytes().toString(Charsets.UTF_8))
            assertEquals(p.errorStream.readBytes().toString(Charsets.UTF_8), 0, p.waitFor())
            for (i in 0 until input.length()) {
                val c = input.getJSONObject(i)
                val w = out.getJSONObject(i)
                val what = "Fall $i"
                if (c.has("request")) {
                    val q = c.getJSONObject("request")
                    val who = { o: JSONObject -> Ics.Who(o.getString("email"), o.getString("name")) }
                    val att = q.getJSONArray("attendees").let { arr -> (0 until arr.length()).map { who(arr.getJSONObject(it)) } }
                    val mine = Ics.buildRequest(Ics.NewEvent(q.getString("uid"), q.getString("summary"), q.getLong("start"), q.getLong("end"), q.getBoolean("allDay"),
                        q.getString("location"), q.getString("description"), q.getString("meetingUrl")), who(q.getJSONObject("organizer")), att)
                        .split("\r\n").filterNot { it.startsWith("DTSTAMP:") }.joinToString("\r\n")
                    assertEquals(what, w.getString("request"), mine)
                    continue
                }
                if (c.has("texts")) {
                    val t = c.getJSONArray("texts").let { arr -> (0 until arr.length()).map { arr.getString(it) } }
                    assertEquals(what, w.opt("meeting").toString(), (meetingJson(Ics.findMeeting(*t.toTypedArray())) ?: JSONObject.NULL).toString())
                    continue
                }
                val cal = Ics.parse(c.getString("ics"))
                assertEquals(what, w.getString("method"), cal.method)
                assertEquals(what, w.getInt("count"), cal.events.size)
                val we = w.getJSONObject("event")
                val e = cal.events[0]
                assertEquals(what, we.getString("uid"), e.uid)
                assertEquals(what, we.getString("summary"), e.summary)
                assertEquals(what, we.getString("description"), e.description)
                assertEquals(what, we.getString("location"), e.location)
                assertEquals(what, we.getString("url"), e.url)
                assertEquals(what, we.getString("status"), e.status)
                assertEquals(what, we.getInt("sequence"), e.sequence)
                assertEquals(what, we.optLong("start"), e.start ?: 0L)
                assertEquals(what, we.optLong("end"), e.end ?: 0L)
                assertEquals(what, we.getBoolean("allDay"), e.allDay)
                assertEquals(what, we.opt("organizer").toString(), (personJson(e.organizer) ?: JSONObject.NULL).toString())
                assertEquals(what, we.getJSONArray("attendees").toString(), JSONArray(e.attendees.map { personJson(it) }).toString())
                assertEquals(what, we.getString("conference"), e.conference)
                assertEquals(what, if (we.isNull("recurrenceId")) null else we.getLong("recurrenceId"), e.recurrenceId)
                assertEquals(what, we.opt("meeting").toString(), (meetingJson(e.meeting) ?: JSONObject.NULL).toString())
                if (w.has("reply")) {
                    val mine = Ics.buildReply(e, c.getString("me"), c.optString("meName"), c.getString("ps"))
                        .split("\r\n").filterNot { it.startsWith("DTSTAMP:") }.joinToString("\r\n")
                    assertEquals(what, w.getString("reply"), mine)
                }
            }
        } finally { TimeZone.setDefault(old) }
    }

    @Test fun teamsEinladungErkannt() {
        val inv = Ics.invite(cases().getJSONObject(0).getString("ics"))
        assertNotNull(inv)
        assertEquals("REQUEST", inv!!.method)
        assertEquals("teams", inv.event.meeting?.provider)
    }
}
