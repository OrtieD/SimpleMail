package de.simplemail.tablet.logic

import de.simplemail.tablet.model.MailHeader
import org.json.JSONObject

/**
 * Regeln aus dem Sync-Dokument – Auswertung wie ruleMatches() in Windows main.js:
 * { id, name, enabled, accountEmail, match: all|any, conditions: [{field, op, value}], actions: {moveTo, markRead, flag, …} }
 * Es greift die erste passende Regel (Reihenfolge order).
 */
object Rules {
    data class Rule(val id: String, val name: String, val accountEmail: String, val json: JSONObject) {
        val moveTo: String get() = json.optJSONObject("actions")?.optString("moveTo").orEmpty()
        val markRead: Boolean get() = json.optJSONObject("actions")?.optBoolean("markRead") == true
        val flag: Boolean get() = json.optJSONObject("actions")?.optBoolean("flag") == true
        val forwardTo: String get() = json.optJSONObject("actions")?.optString("forwardTo").orEmpty()
        val copyTo: String get() = json.optJSONObject("actions")?.optString("copyTo").orEmpty()
    }

    /** Aktive Regeln eines Kontos in der Reihenfolge der Einstellungen */
    fun forAccount(rules: JSONObject, email: String): List<Rule> = rules.keys().asSequence()
        .mapNotNull { rules.optJSONObject(it) }
        .filter { !it.optBoolean("deleted") && it.optBoolean("enabled", true) && it.optString("accountEmail").equals(email, true) }
        .sortedBy { it.optDouble("order", 0.0) }
        .map { Rule(it.optString("id"), it.optString("name"), it.optString("accountEmail"), it) }
        .toList()

    fun all(rules: JSONObject): List<Rule> = rules.keys().asSequence()
        .mapNotNull { rules.optJSONObject(it) }.filter { !it.optBoolean("deleted") }
        .sortedBy { it.optDouble("order", 0.0) }
        .map { Rule(it.optString("id"), it.optString("name"), it.optString("accountEmail"), it) }.toList()

    private fun text(field: String, m: MailHeader): String = when (field) {
        "from" -> "${m.fromName} <${m.fromAddress}>"
        "to" -> m.recipients.ifEmpty { m.to }
        "subject" -> m.subject
        else -> "${m.fromName} ${m.fromAddress} ${m.recipients.ifEmpty { m.to }} ${m.subject}"
    }

    private fun test(field: String, op: String, value: String, m: MailHeader): Boolean {
        val terms = value.lowercase().split(Regex("[,;]")).map { it.trim() }.filter { it.isNotEmpty() }
        if (terms.size > 1) {
            val one = { t: String -> test(field, op, t, m) }
            return if (op == "notContains") terms.all(one) else terms.any(one)
        }
        val v = value.trim().lowercase()
        val hay = text(field, m).lowercase()
        val whole = if (field == "from") listOf(m.fromAddress.lowercase(), m.fromName.lowercase()) else listOf(hay)
        return when (op) {
            "equals" -> whole.any { it == v }
            "startsWith" -> whole.any { it.startsWith(v) }
            "endsWith" -> whole.any { it.endsWith(v) }
            "notContains" -> !hay.contains(v)
            else -> hay.contains(v)
        }
    }

    fun matches(rule: Rule, m: MailHeader): Boolean {
        val arr = rule.json.optJSONArray("conditions") ?: return false
        val conds = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.filter { it.optString("value").isNotBlank() }
        if (conds.isEmpty()) return false
        val t = { c: JSONObject -> test(c.optString("field"), c.optString("op"), c.optString("value"), m) }
        return if (rule.json.optString("match") == "any") conds.any(t) else conds.all(t)
    }

    /** Gesperrter Absender? Adresse oder „@domain“ (auch Subdomains) – wie security.isBlocked in Windows */
    fun isBlocked(address: String, blocked: JSONObject): Boolean {
        val a = address.lowercase()
        val d = "@" + a.substringAfterLast('@', "")
        for (k in blocked.keys()) {
            val v = blocked.optJSONObject(k) ?: continue
            if (v.optBoolean("deleted")) continue
            if (k == a || k == d || (k.startsWith("@") && d.endsWith("." + k.substring(1)))) return true
        }
        return false
    }
}
