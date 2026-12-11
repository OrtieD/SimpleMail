package de.simplemail.tablet.logic

import de.simplemail.tablet.model.MailHeader
import org.json.JSONObject
import java.time.Instant
import java.util.Calendar
import java.util.UUID

/**
 * „Später“ wie Windows (renderer/app.js snooze/snoozeEntry): die Mail bleibt im Posteingang auf dem Server,
 * wird bis zum Zeitpunkt ausgeblendet und kommt dann oben wieder. Einträge liegen im Sync-Bereich snoozes,
 * Schlüssel „adresse|Message-ID“ (sonst UID).
 */
object Snoozes {
    data class Entry(val key: String, val email: String, val messageId: String, val uid: Long, val until: Long,
                     val notified: Boolean, val subject: String, val sender: String)

    fun parseTime(s: String): Long = runCatching { Instant.parse(s).toEpochMilli() }.getOrDefault(0L)
    fun iso(ms: Long): String = Instant.ofEpochMilli(ms).toString().let { if (it.length == 20) it.dropLast(1) + ".000Z" else it }

    fun entries(section: JSONObject): List<Entry> = section.keys().asSequence().mapNotNull { k ->
        val e = section.optJSONObject(k) ?: return@mapNotNull null
        if (e.optBoolean("deleted")) return@mapNotNull null
        Entry(k, e.optString("accountEmail").lowercase(), e.optString("messageId"), e.optLong("uid"), parseTime(e.optString("until")),
            e.optBoolean("notified"), e.optString("subject"), e.optString("sender"))
    }.toList()

    fun matches(e: Entry, h: MailHeader, email: String): Boolean = e.email == email.lowercase() &&
        (if (e.messageId.isNotEmpty() && h.messageId.isNotEmpty()) e.messageId == h.messageId else e.uid == h.uid)

    fun keyFor(email: String, h: MailHeader) = "${email.lowercase()}|${h.messageId.ifEmpty { h.uid.toString() }}"

    fun newEntry(email: String, h: MailHeader, until: Long, now: Long = System.currentTimeMillis()): JSONObject = JSONObject()
        .put("id", UUID.randomUUID().toString()).put("accountEmail", email.lowercase()).put("messageId", h.messageId).put("uid", h.uid)
        .put("until", iso(until)).put("subject", h.subject).put("sender", h.sender).put("notified", false).put("deleted", false)
        .put("updatedAt", now)

    private fun atHour(hour: Int, addDays: Int, now: Calendar): Long = (now.clone() as Calendar).apply {
        add(Calendar.DAY_OF_MONTH, addDays); set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    /** Nächster Wochentag (Calendar.SATURDAY …) um hour Uhr, frühestens morgen – wie nextWeekday in Windows */
    private fun nextWeekday(day: Int, hour: Int, now: Calendar): Long {
        var diff = (day - now.get(Calendar.DAY_OF_WEEK) + 7) % 7
        if (diff == 0) diff = 7
        return atHour(hour, diff, now)
    }

    /** Auswahl wie snoozeOptions() in Windows */
    fun options(nowMs: Long = System.currentTimeMillis()): List<Pair<String, Long>> {
        val now = Calendar.getInstance().apply { timeInMillis = nowMs }
        val out = mutableListOf("In 3 Stunden" to nowMs + 3 * 3600_000L)
        if (now.get(Calendar.HOUR_OF_DAY) < 17) out += "Heute Abend (18:00)" to atHour(18, 0, now)
        out += "Morgen früh (8:00)" to atHour(8, 1, now)
        val dow = now.get(Calendar.DAY_OF_WEEK)
        if (dow != Calendar.SUNDAY && dow != Calendar.SATURDAY) out += "Am Wochenende (Sa 9:00)" to nextWeekday(Calendar.SATURDAY, 9, now)
        out += "Nächste Woche (Mo 8:00)" to nextWeekday(Calendar.MONDAY, 8, now)
        return out
    }
}

/** Fällige Erinnerungen einmalig melden (App und Push-Dienst teilen sich den Zustand über SyncState.LOCK) */
object SnoozeTicker {
    fun due(state: de.simplemail.tablet.sync.SyncState, now: Long = System.currentTimeMillis()): List<Snoozes.Entry> =
        synchronized(de.simplemail.tablet.sync.SyncState.LOCK) {
            val sec = state.section("snoozes")
            val out = Snoozes.entries(sec).filter { !it.notified && it.until in 1..now }
            for (e in out) state.putEntry("snoozes", e.key, sec.getJSONObject(e.key).put("notified", true).put("updatedAt", now))
            out
        }
}
