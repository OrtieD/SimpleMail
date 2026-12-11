package de.simplemail.tablet.logic

import de.simplemail.tablet.model.MailHeader
import org.json.JSONObject

/** Kontakte aus dem Sync (Format wie Windows: { id, name, company, emails: [], phones: [], … }) und Adressvorschläge */
object Contacts {
    data class Contact(val id: String, val name: String, val company: String, val emails: List<String>, val phones: List<String>,
                       val street: String, val zip: String, val city: String, val notes: String, val color: String, val country: String = "")
    data class Suggestion(val name: String, val email: String)

    private fun strings(o: JSONObject, key: String): List<String> {
        val arr = o.optJSONArray(key) ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            when (val v = arr.opt(i)) {
                is JSONObject -> v.optString("value").ifEmpty { v.optString("email").ifEmpty { v.optString("number") } }
                null, JSONObject.NULL -> null
                else -> v.toString()
            }?.trim()?.takeIf { it.isNotEmpty() }
        }
    }

    fun live(section: JSONObject): List<Contact> = section.keys().asSequence().mapNotNull { k ->
        val c = section.optJSONObject(k) ?: return@mapNotNull null
        if (c.optBoolean("deleted")) return@mapNotNull null
        Contact(c.optString("id", k), c.optString("name"), c.optString("company"), strings(c, "emails"), strings(c, "phones"),
            c.optString("street"), c.optString("zip"), c.optString("city"), c.optString("notes"), c.optString("color"), c.optString("country"))
    }.sortedBy { it.name.ifBlank { it.company.ifBlank { it.emails.firstOrNull().orEmpty() } }.lowercase() }.toList()

    /** Adressbuch + Absender/Empfänger geladener Mails, ohne eigene Konten (wie rebuildContacts in Windows) */
    fun pool(contacts: List<Contact>, mails: List<MailHeader>, own: Set<String>): List<Suggestion> {
        val map = LinkedHashMap<String, Suggestion>()
        fun add(name: String, email: String) {
            val k = email.trim().lowercase()
            if (!k.contains('@') || k.contains("noreply") || k.contains("no-reply")) return
            val ex = map[k]
            if (ex != null && ex.name.isNotEmpty()) return
            map[k] = Suggestion(name.trim(), email.trim())
        }
        for (c in contacts) for (e in c.emails) add(c.name.ifBlank { c.company }, e)
        for (m in mails) {
            add(m.fromName, m.fromAddress)
            for (part in m.to.split(',')) {
                val mm = Regex("^\\s*(.*?)\\s*<([^>]+)>\\s*$").find(part)
                if (mm != null) add(mm.groupValues[1].trim('"'), mm.groupValues[2]) else add("", part.trim())
            }
        }
        return map.values.filter { it.email.lowercase() !in own }
    }

    /** Vorschläge für das letzte Wort eines Adressfelds (wie suggestions() in Windows) */
    fun suggestions(field: String, pool: List<Suggestion>): List<Suggestion> {
        val token = field.split(',').last().trim().lowercase()
        if (token.length < 2 || token.contains('<')) return emptyList()
        val hits = pool.filter { (it.email.lowercase().contains(token) || it.name.lowercase().contains(token)) && it.email.lowercase() != token }
        val starts = { s: Suggestion -> s.email.lowercase().startsWith(token) || s.name.lowercase().startsWith(token) }
        return (hits.filter(starts) + hits.filterNot(starts)).take(6)
    }

    fun display(s: Suggestion) = if (s.name.isBlank() || Regex("[,\"]").containsMatchIn(s.name)) s.email else "${s.name} <${s.email}>"

    /** Vorschlag übernehmen: letztes Wort ersetzen, Komma anhängen */
    fun complete(field: String, s: Suggestion): String {
        val parts = field.split(',').map { it.trim() }.dropLast(1).filter { it.isNotEmpty() }
        return (parts + display(s)).joinToString(", ") + ", "
    }
}
