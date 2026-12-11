package de.simplemail.tablet.logic

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * iCalendar (RFC 5545) – Port von ics.js (Windows): Einladungen lesen, Antworten erzeugen,
 * Online-Meeting-Links (Teams, Zoom, Meet …) erkennen.
 */
object Ics {
    data class Person(val email: String, val name: String, val partstat: String, val role: String)
    data class Meeting(val provider: String, val name: String, val url: String)
    data class Event(
        val uid: String, val summary: String, val description: String, val location: String, val url: String,
        val status: String, val sequence: Int,
        /** Epoch-Millisekunden (null, wenn kein DTSTART) */
        val start: Long?, val end: Long?, val allDay: Boolean,
        val organizer: Person?, val attendees: List<Person>, val conference: String,
        val recurrenceId: Long?, val meeting: Meeting?,
    )
    data class Calendar(val method: String, val events: List<Event>)
    data class Invite(val method: String, val event: Event)

    private val WIN_TZ = mapOf(
        "W. Europe Standard Time" to "Europe/Berlin", "Central Europe Standard Time" to "Europe/Budapest",
        "Central European Standard Time" to "Europe/Warsaw", "Romance Standard Time" to "Europe/Paris",
        "GMT Standard Time" to "Europe/London", "Greenwich Standard Time" to "Atlantic/Reykjavik",
        "E. Europe Standard Time" to "Europe/Chisinau", "FLE Standard Time" to "Europe/Kiev",
        "GTB Standard Time" to "Europe/Bucharest", "Russian Standard Time" to "Europe/Moscow",
        "Turkey Standard Time" to "Europe/Istanbul", "Eastern Standard Time" to "America/New_York",
        "Central Standard Time" to "America/Chicago", "Mountain Standard Time" to "America/Denver",
        "Pacific Standard Time" to "America/Los_Angeles", "China Standard Time" to "Asia/Shanghai",
        "Tokyo Standard Time" to "Asia/Tokyo", "India Standard Time" to "Asia/Kolkata",
        "UTC" to "UTC", "Coordinated Universal Time" to "UTC",
    )

    fun resolveZone(tzid: String?): ZoneId? {
        if (tzid.isNullOrEmpty()) return null
        val tz = tzid.removePrefix("\"").removeSuffix("\"").trimStart('/')
        WIN_TZ[tz]?.let { return ZoneId.of(it) }
        runCatching { return ZoneId.of(tz) }
        val i = RegexOption.IGNORE_CASE
        if (Regex("berlin|amsterdam|wien|vienna|zurich|zürich", i).containsMatchIn(tz)) return ZoneId.of("Europe/Berlin")
        if (Regex("london|dublin|lisbon|lissabon", i).containsMatchIn(tz)) return ZoneId.of("Europe/London")
        if (Regex("paris|brussels|brüssel|madrid|kopenhagen|copenhagen", i).containsMatchIn(tz)) return ZoneId.of("Europe/Paris")
        return null
    }

    data class DateVal(val ms: Long, val allDay: Boolean)

    fun parseDate(value: String?, params: Map<String, String> = emptyMap()): DateVal? {
        val v = value.orEmpty().trim()
        var m = Regex("^(\\d{4})(\\d{2})(\\d{2})$").find(v)
        if (m != null || params["VALUE"] == "DATE") {
            m = m ?: Regex("^(\\d{4})(\\d{2})(\\d{2})").find(v) ?: return null
            val g = m.groupValues
            val d = runCatching { LocalDate.of(g[1].toInt(), g[2].toInt(), g[3].toInt()) }.getOrNull() ?: return null
            return DateVal(d.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(), true)
        }
        m = Regex("^(\\d{4})(\\d{2})(\\d{2})T(\\d{2})(\\d{2})(\\d{2})?(Z)?$").find(v) ?: return null
        val g = m.groupValues
        val ldt = runCatching {
            LocalDateTime.of(g[1].toInt(), g[2].toInt(), g[3].toInt(), g[4].toInt(), g[5].toInt(), g[6].ifEmpty { "0" }.toInt())
        }.getOrNull() ?: return null
        if (g[7].isNotEmpty()) return DateVal(ldt.toInstant(ZoneOffset.UTC).toEpochMilli(), false)
        val zone = resolveZone(params["TZID"]) ?: ZoneId.systemDefault()
        return DateVal(ldt.atZone(zone).toInstant().toEpochMilli(), false)
    }

    fun parseDuration(v: String?): Long? {
        val m = Regex("^([+-])?P(?:(\\d+)W)?(?:(\\d+)D)?(?:T(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?)?$").find(v.orEmpty().trim()) ?: return null
        val n = { i: Int -> m.groupValues[i].toLongOrNull() ?: 0L }
        val ms = (n(2) * 7 * 86400 + n(3) * 86400 + n(4) * 3600 + n(5) * 60 + n(6)) * 1000
        return if (m.groupValues[1] == "-") -ms else ms
    }

    fun unescapeText(v: String?): String =
        Regex("\\\\([nN,;\\\\])").replace(v.orEmpty()) { r -> val c = r.groupValues[1]; if (c == "n" || c == "N") "\n" else c }

    fun escapeText(v: String?): String =
        v.orEmpty().replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace(Regex("\\r?\\n"), "\\\\n")

    data class Line(val name: String, val params: Map<String, String>, val value: String)

    fun parseLine(line: String): Line {
        var i = 0
        var quoted = false
        while (i < line.length) {
            val c = line[i]
            if (c == '"') quoted = !quoted else if (c == ':' && !quoted) break
            i++
        }
        val head = line.substring(0, i)
        val value = if (i + 1 <= line.length) line.substring(minOf(i + 1, line.length)) else ""
        val segs = mutableListOf<String>()
        val cur = StringBuilder()
        quoted = false
        for (c in head) {
            if (c == '"') quoted = !quoted
            if (c == ';' && !quoted) { segs += cur.toString(); cur.clear() } else cur.append(c)
        }
        segs += cur.toString()
        val params = linkedMapOf<String, String>()
        for (p in segs.drop(1)) {
            val k = p.indexOf('=')
            if (k > 0) params[p.substring(0, k).uppercase()] = p.substring(k + 1).removePrefix("\"").removeSuffix("\"")
        }
        return Line(segs[0].uppercase(), params, value)
    }

    private fun person(p: Line?): Person? = p?.let {
        Person(
            email = it.value.replace(Regex("^mailto:", RegexOption.IGNORE_CASE), "").trim(),
            name = it.params["CN"].orEmpty(),
            partstat = (it.params["PARTSTAT"] ?: "NEEDS-ACTION").uppercase(),
            role = it.params["ROLE"].orEmpty(),
        )
    }

    private class Raw { val props = HashMap<String, Line>(); val multi = HashMap<String, MutableList<Line>>() }

    fun parse(text: String?): Calendar {
        val lines = text.orEmpty().replace(Regex("\\r?\\n[ \\t]"), "").split(Regex("\\r?\\n"))
        var method = ""
        val events = mutableListOf<Event>()
        var ev: Raw? = null
        var depth = 0
        for (raw in lines) {
            if (raw.isBlank()) continue
            val p = parseLine(raw)
            if (p.name == "BEGIN" && p.value.uppercase() == "VEVENT") { ev = Raw(); depth = 0; continue }
            if (ev != null && p.name == "BEGIN") { depth++; continue }
            if (ev != null && p.name == "END" && p.value.uppercase() != "VEVENT") { depth--; continue }
            if (ev != null && p.name == "END") { events += buildEvent(ev); ev = null; continue }
            if (ev == null) { if (p.name == "METHOD") method = p.value.trim().uppercase(); continue }
            if (depth > 0) continue
            if (p.name == "ATTENDEE" || p.name == "EXDATE") ev.multi.getOrPut(p.name) { mutableListOf() } += p
            else ev.props[p.name] = p
        }
        return Calendar(method, events)
    }

    /** Einladung aus einem Kalender-Anhang wie main.js: erstes Ereignis, Methode sonst PUBLISH */
    fun invite(text: String?): Invite? {
        val c = runCatching { parse(text) }.getOrNull() ?: return null
        val e = c.events.firstOrNull() ?: return null
        return Invite(c.method.ifEmpty { "PUBLISH" }, e)
    }

    private fun buildEvent(r: Raw): Event {
        val props = r.props
        val v = { n: String -> props[n]?.value.orEmpty() }
        val s = props["DTSTART"]?.let { parseDate(it.value, it.params) }
        var e = props["DTEND"]?.let { parseDate(it.value, it.params) }
        if (e == null && s != null && props["DURATION"] != null) {
            parseDuration(props["DURATION"]!!.value)?.let { d -> e = DateVal(s.ms + d, s.allDay) }
        }
        if (e == null && s != null) e = DateVal(s.ms + if (s.allDay) 86_400_000L else 3_600_000L, s.allDay)
        val rid = props["RECURRENCE-ID"]?.let { parseDate(it.value, it.params) }
        val conference = confUrl(props)
        val url = v("URL")
        val location = unescapeText(v("LOCATION"))
        val description = unescapeText(v("DESCRIPTION"))
        return Event(
            uid = v("UID"),
            summary = unescapeText(v("SUMMARY")).ifEmpty { "(ohne Titel)" },
            description = description, location = location, url = url,
            status = v("STATUS").uppercase(),
            sequence = v("SEQUENCE").trim().takeWhile { it.isDigit() || it == '-' }.toIntOrNull() ?: 0,
            start = s?.ms, end = e?.ms, allDay = s?.allDay == true,
            organizer = person(props["ORGANIZER"]),
            attendees = r.multi["ATTENDEE"].orEmpty().mapNotNull { person(it) },
            conference = conference,
            recurrenceId = rid?.ms,
            meeting = findMeeting(conference, url, location, description),
        )
    }

    private fun confUrl(props: Map<String, Line>): String {
        for (n in listOf("X-MICROSOFT-SKYPETEAMSMEETINGURL", "X-MICROSOFT-ONLINEMEETINGCONFLINK", "X-GOOGLE-CONFERENCE", "CONFERENCE")) {
            val v = props[n]?.value?.trim().orEmpty()
            if (v.isNotEmpty() && v.startsWith("https://", ignoreCase = true)) return v
        }
        return ""
    }

    // ------------------------------------------------------------ Online-Meetings

    private val I = RegexOption.IGNORE_CASE
    val MEETING_PROVIDERS: List<Triple<String, String, Regex>> = listOf(
        Triple("teams", "Microsoft Teams", Regex("^https://(teams\\.microsoft\\.com/(l/meetup-join|meet|l/meet)/|teams\\.live\\.com/meet/)", I)),
        Triple("zoom", "Zoom", Regex("^https://([a-z0-9-]+\\.)*zoom(gov)?\\.(us|com|de)/(j|my|w|s|wc/join)/", I)),
        Triple("meet", "Google Meet", Regex("^https://meet\\.google\\.com/[a-z]{3,4}-[a-z]{4}-[a-z]{3,4}", I)),
        Triple("webex", "Webex", Regex("^https://([a-z0-9-]+\\.)*webex\\.com/(meet/|join/|wbxmjs/|[a-z0-9._-]+/(j|e|m)\\.php)", I)),
        Triple("goto", "GoTo Meeting", Regex("^https://(meet\\.goto\\.com|global\\.gotomeeting\\.com/join|app\\.gotomeeting\\.com)/", I)),
        Triple("jitsi", "Jitsi Meet", Regex("^https://meet\\.jit\\.si/[^\\s/?#]+", I)),
        Triple("whereby", "Whereby", Regex("^https://whereby\\.com/[^\\s/?#]+", I)),
        Triple("skype", "Skype", Regex("^https://join\\.skype\\.com/", I)),
    )

    private fun queryParam(u: URI, key: String): String? {
        val q = u.rawQuery ?: return null
        for (kv in q.split('&')) {
            val k = kv.substringBefore('=')
            if (runCatching { URLDecoder.decode(k, "UTF-8") }.getOrDefault(k) == key) {
                val raw = kv.substringAfter('=', "")
                return runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
            }
        }
        return null
    }

    /** Weiterleitungen (Outlook Safe Links, Google) auflösen */
    fun unwrapUrl(u: String): String {
        val x = runCatching { URI(u) }.getOrNull() ?: return u
        val host = x.host.orEmpty()
        if (Regex("(^|\\.)safelinks\\.protection\\.outlook\\.com$", I).containsMatchIn(host)) queryParam(x, "url")?.takeIf { it.isNotEmpty() }?.let { return it }
        if (Regex("^(www\\.)?google\\.[a-z.]+$", I).matches(host) && x.rawPath == "/url") queryParam(x, "q")?.takeIf { it.isNotEmpty() }?.let { return it }
        return u
    }

    fun urlsIn(text: String?): List<String> {
        val t = text.orEmpty().replace("&amp;", "&").replace(Regex("&#x2F;|&#47;", I), "/")
        return Regex("https://[^\\s<>\"'\\]\\[{}|\\\\^`]+", I).findAll(t)
            .map { unwrapUrl(it.value.replace(Regex("[.,;:!?)]+$"), "")) }.toList()
    }

    fun meetingFromUrl(u: String): Meeting? =
        MEETING_PROVIDERS.firstOrNull { it.third.containsMatchIn(u) }?.let { Meeting(it.first, it.second, u) }

    /** Erster Meeting-Link in den Texten (Reihenfolge = Vorrang) */
    fun findMeeting(vararg texts: String?): Meeting? {
        for (t in texts) for (u in urlsIn(t)) meetingFromUrl(u)?.let { return it }
        return null
    }

    // ------------------------------------------------------------ Antworten (iMIP REPLY)

    fun fold(line: String): String {
        val out = mutableListOf<String>()
        var rest = line
        fun bytes(s: String) = s.toByteArray(Charsets.UTF_8).size
        while (bytes(rest) > 74) {
            var cut = 74
            while (bytes(rest.substring(0, cut)) > 74) cut--
            // keine Ersatzzeichen-Paare trennen (JS zählt UTF-16 genauso, trennt aber nie mitten in einem Byte)
            if (Character.isHighSurrogate(rest[cut - 1])) cut--
            out += rest.substring(0, cut)
            rest = " " + rest.substring(cut)
        }
        out += rest
        return out.joinToString("\r\n")
    }

    private val UTC_FMT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)
    private val DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd")

    fun utcStamp(ms: Long): String = UTC_FMT.format(Instant.ofEpochMilli(ms))
    fun dateStamp(ms: Long): String = DATE_FMT.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

    /** Antwort auf eine Einladung; partstat: ACCEPTED | TENTATIVE | DECLINED */
    fun buildReply(ev: Event, meEmail: String, meName: String, partstat: String, now: Long = System.currentTimeMillis()): String {
        val org = ev.organizer
        val start = ev.start ?: now
        val end = ev.end ?: start
        val lines = mutableListOf(
            "BEGIN:VCALENDAR", "PRODID:-//SimpleMail//DE", "VERSION:2.0", "METHOD:REPLY", "BEGIN:VEVENT",
            "UID:${ev.uid}", "SEQUENCE:${ev.sequence}", "DTSTAMP:${utcStamp(now)}",
            if (ev.allDay) "DTSTART;VALUE=DATE:${dateStamp(start)}" else "DTSTART:${utcStamp(start)}",
            if (ev.allDay) "DTEND;VALUE=DATE:${dateStamp(end)}" else "DTEND:${utcStamp(end)}",
            "SUMMARY:${escapeText(ev.summary)}",
            "ORGANIZER${if (!org?.name.isNullOrEmpty()) ";CN=\"${org!!.name.replace("\"", "")}\"" else ""}:mailto:${org?.email.orEmpty()}",
            "ATTENDEE;PARTSTAT=$partstat${if (meName.isNotEmpty()) ";CN=\"${meName.replace("\"", "")}\"" else ""}:mailto:$meEmail",
        )
        ev.recurrenceId?.let { lines += "RECURRENCE-ID:${utcStamp(it)}" }
        lines += listOf("END:VEVENT", "END:VCALENDAR")
        return lines.joinToString("\r\n") { fold(it) } + "\r\n"
    }

    // ------------------------------------------------------------ Einladung (iMIP REQUEST)

    data class NewEvent(val uid: String, val summary: String, val start: Long, val end: Long, val allDay: Boolean,
                        val location: String, val description: String, val meetingUrl: String, val sequence: Int = 0)
    data class Who(val email: String, val name: String)

    /** Einladung wie buildRequest (ics.js) */
    fun buildRequest(ev: NewEvent, organizer: Who, attendees: List<Who>, now: Long = System.currentTimeMillis()): String {
        fun cn(n: String) = if (n.isNotEmpty()) ";CN=\"${n.replace(Regex("[\"\r\n]"), "")}\"" else ""
        val meet = if (ev.meetingUrl.isNotEmpty()) meetingFromUrl(ev.meetingUrl) else null
        var desc = ev.description
        if (ev.meetingUrl.isNotEmpty()) desc = (if (desc.isNotEmpty()) "$desc\n\n" else "") +
            "Online-Meeting${if (meet != null) " (${meet.name})" else ""} beitreten:\n${ev.meetingUrl}"
        val lines = mutableListOf(
            "BEGIN:VCALENDAR", "PRODID:-//SimpleMail//DE", "VERSION:2.0", "CALSCALE:GREGORIAN", "METHOD:REQUEST", "BEGIN:VEVENT",
            "UID:${ev.uid}", "SEQUENCE:${ev.sequence}", "DTSTAMP:${utcStamp(now)}",
            if (ev.allDay) "DTSTART;VALUE=DATE:${dateStamp(ev.start)}" else "DTSTART:${utcStamp(ev.start)}",
            if (ev.allDay) "DTEND;VALUE=DATE:${dateStamp(ev.end)}" else "DTEND:${utcStamp(ev.end)}",
            "SUMMARY:${escapeText(ev.summary.ifEmpty { "(ohne Titel)" })}",
            "STATUS:CONFIRMED", "TRANSP:OPAQUE",
        )
        if (desc.isNotEmpty()) lines += "DESCRIPTION:${escapeText(desc)}"
        val loc = ev.location.ifEmpty { if (ev.meetingUrl.isNotEmpty()) (if (meet != null) "${meet.name}: ${ev.meetingUrl}" else ev.meetingUrl) else "" }
        if (loc.isNotEmpty()) lines += "LOCATION:${escapeText(loc)}"
        if (ev.meetingUrl.isNotEmpty()) {
            lines += "URL:${ev.meetingUrl}"
            lines += "CONFERENCE;VALUE=URI;FEATURE=AUDIO,VIDEO;LABEL=${escapeText(meet?.name ?: "Online-Meeting")}:${ev.meetingUrl}"
            if (meet?.provider == "teams") lines += "X-MICROSOFT-SKYPETEAMSMEETINGURL:${ev.meetingUrl}"
        }
        lines += "ORGANIZER${cn(organizer.name)}:mailto:${organizer.email}"
        for (a in attendees) lines += "ATTENDEE;CUTYPE=INDIVIDUAL;ROLE=REQ-PARTICIPANT;PARTSTAT=NEEDS-ACTION;RSVP=TRUE${cn(a.name)}:mailto:${a.email}"
        if (!ev.allDay) lines += listOf("BEGIN:VALARM", "ACTION:DISPLAY", "DESCRIPTION:Erinnerung", "TRIGGER:-PT10M", "END:VALARM")
        lines += listOf("END:VEVENT", "END:VCALENDAR")
        return lines.joinToString("\r\n") { fold(it) } + "\r\n"
    }

    /** Neuer Termin als Event (für die Google-Kalender-Vorlage) */
    fun asEvent(ev: NewEvent, organizer: Who?): Event = Event(ev.uid, ev.summary.ifEmpty { "(ohne Titel)" }, ev.description, ev.location, "", "CONFIRMED", ev.sequence,
        ev.start, ev.end, ev.allDay, organizer?.let { Person(it.email, it.name, "ACCEPTED", "") }, emptyList(), "", null,
        if (ev.meetingUrl.isNotEmpty()) meetingFromUrl(ev.meetingUrl) ?: Meeting("other", "Online-Meeting", ev.meetingUrl) else null)

    /** Zufälliger Jitsi-Raum – funktioniert ohne Konto */
    fun jitsiLink(): String {
        val b = ByteArray(9).also { java.security.SecureRandom().nextBytes(it) }
        val rnd = java.util.Base64.getEncoder().encodeToString(b).replace(Regex("[^a-zA-Z0-9]"), "").take(10)
        return "https://meet.jit.si/SimpleMail-$rnd"
    }

    // ------------------------------------------------------------ Google-Kalender (Vorlage im Browser)

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    fun googleTemplateUrl(ev: Event): String {
        val s = ev.start ?: 0L
        val e = ev.end ?: s
        val dates = if (ev.allDay) "${dateStamp(s)}/${dateStamp(e)}" else "${utcStamp(s)}/${utcStamp(e)}"
        val q = mutableListOf("action" to "TEMPLATE", "text" to ev.summary, "dates" to dates)
        var details = ev.description
        // Meeting-Link auch im eingetragenen Termin behalten (calendar:openGoogle)
        val meet = ev.meeting
        if (meet != null && !details.contains(meet.url)) details = (if (details.isNotEmpty()) "$details\n\n" else "") + "${meet.name} beitreten: ${meet.url}"
        if (details.isNotEmpty()) q += "details" to details.take(1500)
        val loc = ev.location.ifEmpty { meet?.url.orEmpty() }
        if (loc.isNotEmpty()) q += "location" to loc
        return "https://calendar.google.com/calendar/render?" + q.joinToString("&") { "${it.first}=${enc(it.second)}" }
    }
}
