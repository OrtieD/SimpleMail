package de.simplemail.tablet.logic

import de.simplemail.tablet.mail.MailClient
import de.simplemail.tablet.model.Account
import de.simplemail.tablet.model.FolderRole
import de.simplemail.tablet.model.MailFolder
import de.simplemail.tablet.model.MailHeader
import jakarta.mail.Flags
import org.json.JSONObject
import java.io.File

/**
 * Regeln und Sperrliste auf neu eingegangene Mails anwenden (wie applyRules in Windows main.js).
 * Weiterleiten und „Kopie ablegen“ übernimmt das Tablet nicht – das erledigen Mac/Windows (sonst doppelt).
 */
class RuleRunner(private val dir: File) {
    data class Result(val moved: Set<Long>, val hits: Int, val blocked: Int, val markedRead: Set<Long>, val flagged: Set<Long>, val spam: Int = 0)

    /** Automatischer Spamfilter (nur Tablet-Einstellung): Stufe low/medium/high, eigene und bekannte Absender */
    data class SpamFilter(val enabled: Boolean, val level: String, val own: Set<String>, val known: Set<String>)

    private val stateFile get() = File(dir, "rules-state.json")

    /** Nur Mails, die seit dem letzten Abruf neu sind (beim ersten Mal keine) – wie newSinceLastCheck */
    @Synchronized
    fun newSinceLastCheck(accountId: String, folder: String, uidValidity: Long, list: List<MailHeader>): List<MailHeader> {
        val st = runCatching { JSONObject(stateFile.readText()) }.getOrDefault(JSONObject())
        val key = "$accountId|$folder"
        val prev = st.optJSONObject(key)
        val maxUid = list.maxOfOrNull { it.uid } ?: 0L
        val prevLast = if (prev != null && prev.optLong("uidValidity") == uidValidity) prev.optLong("lastUid") else 0L
        st.put(key, JSONObject().put("uidValidity", uidValidity).put("lastUid", maxOf(maxUid, prevLast)))
        dir.mkdirs(); stateFile.writeText(st.toString())
        if (prev == null || prev.optLong("uidValidity") != uidValidity) return emptyList()
        return list.filter { it.uid > prev.optLong("lastUid") }
    }

    fun apply(client: MailClient, account: Account, folders: List<MailFolder>, folder: String, mails: List<MailHeader>,
              rules: JSONObject, blocked: JSONObject, spamFilter: SpamFilter? = null): Result {
        val moved = mutableSetOf<Long>()
        if (mails.isEmpty()) return Result(moved, 0, 0, emptySet(), emptySet())
        // Gesperrte Absender → Spam-Ordner
        var blockedCount = 0
        val junk = folders.firstOrNull { it.role == FolderRole.JUNK && it.specialUse }?.path ?: folders.firstOrNull { it.role == FolderRole.JUNK }?.path
        if (junk != null && junk != folder) {
            val spam = mails.filter { Rules.isBlocked(it.fromAddress, blocked) }.map { it.uid }
            if (spam.isNotEmpty()) runCatching { client.move(folder, spam, junk) }.onSuccess { moved += spam; blockedCount = spam.size }
        }
        var list = mails.filter { it.uid !in moved }
        // Automatischer Spamfilter (nur Posteingang)
        var spamCount = 0
        val inbox = folders.firstOrNull { it.role == FolderRole.INBOX }?.path ?: "INBOX"
        if (spamFilter != null && spamFilter.enabled && folder == inbox && list.isNotEmpty()) {
            val spam = list.filter { Security.isSpam(it.fromAddress, it.spamScore, it.authFailed, spamFilter.level, spamFilter.own, spamFilter.known) }.map { it.uid }
            if (spam.isNotEmpty()) {
                runCatching {
                    val target = junk ?: client.createJunk()
                    if (target != folder) { client.move(folder, spam, target); moved += spam; spamCount = spam.size }
                }.onFailure { de.simplemail.tablet.data.DiagLog.add("Spamfilter", it) }
            }
            list = list.filter { it.uid !in moved }
        }
        val active = Rules.forAccount(rules, account.email)
        if (active.isEmpty() || list.isEmpty()) return Result(moved, 0, blockedCount, emptySet(), emptySet(), spamCount)
        val groups = linkedMapOf<String, MutableList<Long>>()
        val seen = mutableSetOf<Long>(); val flagged = mutableSetOf<Long>()
        var hits = 0
        val existing = folders.map { it.path }.toSet()
        for (m in list) {
            val r = active.firstOrNull { Rules.matches(it, m) } ?: continue
            hits++
            if (r.markRead && !m.seen) seen += m.uid
            if (r.flag && !m.flagged) flagged += m.uid
            if (r.moveTo.isNotEmpty() && r.moveTo != folder && r.moveTo in existing) groups.getOrPut(r.moveTo) { mutableListOf() } += m.uid
        }
        if (seen.isNotEmpty()) runCatching { client.setFlags(folder, seen.toList(), Flags.Flag.SEEN, true) }
        if (flagged.isNotEmpty()) runCatching { client.setFlags(folder, flagged.toList(), Flags.Flag.FLAGGED, true) }
        for ((target, uids) in groups) runCatching { client.move(folder, uids, target) }.onSuccess { moved += uids }
        return Result(moved, hits, blockedCount, seen, flagged, spamCount)
    }
}
