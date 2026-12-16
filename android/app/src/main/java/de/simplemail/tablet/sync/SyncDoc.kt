package de.simplemail.tablet.sync

import de.simplemail.tablet.model.Account
import de.simplemail.tablet.model.Security
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Gemeinsames Sync-Dokument (Format 1) – Merge-Regeln wie mergeDocs/mergeAccounts/applyDoc in Windows main.js:
 * jeder Eintrag trägt updatedAt, der neuere gewinnt, Löschungen bleiben als deleted erhalten.
 * Das Tablet übernimmt KEINE Einstellungen (prefs): sie werden nur unverändert weitergereicht.
 */
object SyncDoc {
    /** Bereiche, die das Tablet speichert und unverändert mitführt (Nutzung ab 0.4) */
    val SECTIONS = listOf("snippets", "rules", "contacts", "snoozes", "trusted", "blocked", "senderCats", "folderColors")
    private val ACCOUNT_FIELDS = listOf("displayName", "email", "username", "imapHost", "imapPort", "smtpHost", "smtpPort", "allowInvalidCerts")
    private val SIG_FIELDS = listOf("signature", "signatureHtml")
    private val CONN_FIELDS = listOf("username", "imapHost", "imapPort", "smtpHost", "smtpPort", "allowInvalidCerts")

    fun ts(o: Any?): Long = (o as? JSONObject)?.optLong("updatedAt", 0) ?: 0

    fun obj(o: JSONObject?, key: String): JSONObject = o?.optJSONObject(key) ?: JSONObject()

    fun mergeMaps(a: JSONObject, b: JSONObject): JSONObject {
        val out = JSONObject(a.toString())
        for (k in b.keys()) {
            val v = b.get(k)
            if (!out.has(k) || ts(v) > ts(out.opt(k))) out.put(k, v)
        }
        return out
    }

    fun mergeAccounts(a: JSONObject, b: JSONObject): JSONObject {
        val out = JSONObject(a.toString())
        for (k in b.keys()) {
            val v = b.getJSONObject(k)
            val mine = out.optJSONObject(k)
            if (mine == null) { out.put(k, v); continue }
            val base = JSONObject((if (ts(v) > ts(mine)) v else mine).toString())
            if (!base.optBoolean("deleted") && !mine.optBoolean("deleted") && !v.optBoolean("deleted")) {
                val sigSrc = if (v.optLong("sigUpdatedAt") > mine.optLong("sigUpdatedAt")) v else mine
                for (f in SIG_FIELDS) if (sigSrc.has(f)) base.put(f, sigSrc.get(f)) else base.remove(f)
                base.put("sigUpdatedAt", sigSrc.optLong("sigUpdatedAt"))
                val colSrc = if (v.optLong("colorUpdatedAt") > mine.optLong("colorUpdatedAt")) v else mine
                base.put("color", colSrc.optString("color"))
                base.put("colorUpdatedAt", colSrc.optLong("colorUpdatedAt"))
            }
            out.put(k, base)
        }
        return out
    }

    fun merge(local: JSONObject, remote: JSONObject?): JSONObject {
        if (remote == null) return local
        val prefs = JSONObject(obj(local, "prefs").toString())
        val rp = obj(remote, "prefs")
        for (k in rp.keys()) if (!prefs.has(k) || ts(rp.get(k)) > ts(prefs.opt(k))) prefs.put(k, rp.get(k))
        val out = JSONObject().put("format", 1)
            .put("accounts", mergeAccounts(obj(local, "accounts"), obj(remote, "accounts")))
        for (s in SECTIONS) out.put(s, mergeMaps(obj(local, s), obj(remote, s)))
        out.put("prefs", prefs)
        return out
    }

    /** Sortierte JSON-Fassung, um „hat sich etwas geändert?“ zu prüfen (wie canonical in Windows) */
    fun canonical(v: Any?): String = when (v) {
        is JSONObject -> v.keys().asSequence().sorted().joinToString(",", "{", "}") { JSONObject.quote(it) + ":" + canonical(v.get(it)) }
        is JSONArray -> (0 until v.length()).joinToString(",", "[", "]") { canonical(v.get(it)) }
        is String -> JSONObject.quote(v)
        null, JSONObject.NULL -> "null"
        is Number -> if (v.toDouble() == v.toLong().toDouble()) v.toLong().toString() else v.toString()
        else -> v.toString()
    }

    /** Lokaler Stand als Dokument: Konten + mitgeführte Bereiche + mitgeführte prefs */
    fun buildLocal(accounts: List<Account>, deleted: Map<String, Long>, kept: JSONObject): JSONObject {
        val doc = JSONObject().put("format", 1)
        val acc = JSONObject()
        for (a in accounts) {
            val e = JSONObject()
                .put("displayName", a.name).put("email", a.email).put("username", a.username)
                .put("imapHost", a.imapHost).put("imapPort", a.imapPort).put("smtpHost", a.smtpHost).put("smtpPort", a.smtpPort)
                .put("allowInvalidCerts", a.allowInvalidCerts)
                .put("signature", a.signature).put("signatureHtml", a.signatureHtml)
                .put("updatedAt", if (a.updatedAt > 0) a.updatedAt else 1).put("sigUpdatedAt", a.sigUpdatedAt)
                .put("color", a.color).put("colorUpdatedAt", a.colorUpdatedAt)
            acc.put(a.email.lowercase(), e)
        }
        for ((email, t) in deleted) {
            if (!acc.has(email) || t > ts(acc.opt(email))) acc.put(email, JSONObject().put("email", email).put("deleted", true).put("updatedAt", t))
        }
        doc.put("accounts", acc)
        for (s in SECTIONS) doc.put(s, obj(kept, s))
        doc.put("prefs", obj(kept, "prefs"))
        return doc
    }

    /** Vorgeschlagene Serveränderung eines Kontos, die der Nutzer bestätigen muss */
    data class Pending(val email: String, val updatedAt: Long, val current: Map<String, String>, val proposed: JSONObject)

    data class Applied(val accounts: List<Account>, val changed: Boolean, val pending: List<Pending>, val kept: JSONObject)

    private fun sec(port: Int, host: String, ssl: Int): Security = when {
        host == "127.0.0.1" || host == "localhost" -> Security.NONE
        port == ssl -> Security.SSL
        else -> Security.STARTTLS
    }

    private fun norm(acc: Account, f: String, v: Any?): String {
        var x = (if (v == null || v == JSONObject.NULL) "" else v.toString()).trim().lowercase()
        if (f == "username" && x.isEmpty()) x = acc.email.lowercase()
        if (f == "allowInvalidCerts") x = (v == true || x == "true").toString()
        return x
    }

    private fun localValue(a: Account, f: String): Any = when (f) {
        "username" -> a.username; "imapHost" -> a.imapHost; "imapPort" -> a.imapPort
        "smtpHost" -> a.smtpHost; "smtpPort" -> a.smtpPort; "allowInvalidCerts" -> a.allowInvalidCerts
        else -> ""
    }

    private fun withConn(a: Account, e: JSONObject): Account {
        val imapPort = e.optInt("imapPort", a.imapPort); val smtpPort = e.optInt("smtpPort", a.smtpPort)
        val imapHost = e.optString("imapHost", a.imapHost); val smtpHost = e.optString("smtpHost", a.smtpHost)
        return a.copy(
            username = e.optString("username", a.username).ifBlank { a.email },
            imapHost = imapHost, imapPort = imapPort,
            imapSecurity = if (imapHost == a.imapHost && imapPort == a.imapPort) a.imapSecurity else sec(imapPort, imapHost, 993),
            smtpHost = smtpHost, smtpPort = smtpPort,
            smtpSecurity = if (smtpHost == a.smtpHost && smtpPort == a.smtpPort) a.smtpSecurity else sec(smtpPort, smtpHost, 465),
            allowInvalidCerts = e.optBoolean("allowInvalidCerts", a.allowInvalidCerts),
        )
    }

    /** Abgeglichenes Dokument übernehmen (Gegenstück zu applyDoc in Windows) */
    fun apply(doc: JSONObject, current: List<Account>): Applied {
        val accounts = current.toMutableList()
        var changed = false
        val pending = mutableListOf<Pending>()
        val docAcc = obj(doc, "accounts")
        for (email in docAcc.keys()) {
            val e = docAcc.getJSONObject(email)
            val i = accounts.indexOfFirst { it.email.lowercase() == email }
            if (e.optBoolean("deleted")) {
                if (i >= 0 && ts(e) > accounts[i].updatedAt) { accounts.removeAt(i); changed = true }
                continue
            }
            if (i < 0) {
                val imapHost = e.optString("imapHost"); val smtpHost = e.optString("smtpHost")
                val imapPort = e.optInt("imapPort", 993); val smtpPort = e.optInt("smtpPort", 465)
                accounts += Account(
                    id = UUID.randomUUID().toString(), name = e.optString("displayName"), email = e.optString("email", email),
                    username = e.optString("username").ifBlank { e.optString("email", email) },
                    imapHost = imapHost, imapPort = imapPort, imapSecurity = sec(imapPort, imapHost, 993),
                    smtpHost = smtpHost, smtpPort = smtpPort, smtpSecurity = sec(smtpPort, smtpHost, 465),
                    color = e.optString("color"), updatedAt = ts(e),
                    signature = e.optString("signature"), signatureHtml = e.optString("signatureHtml"),
                    sigUpdatedAt = e.optLong("sigUpdatedAt"), colorUpdatedAt = e.optLong("colorUpdatedAt"),
                    fromSync = true, allowInvalidCerts = false,   // 1.1.2: nie aus dem Sync übernehmen – auf dem Tablet selbst einschalten
                )
                changed = true
                continue
            }
            var a = accounts[i]
            if (ts(e) > a.updatedAt) {
                val diff = CONN_FIELDS.filter { f -> e.has(f) && norm(a, f, localValue(a, f)) != norm(a, f, e.opt(f)) }
                if (diff.isNotEmpty()) {
                    // Sicherheit: geänderte Serverdaten nie automatisch übernehmen (Passwort-Umleitung) – der Nutzer entscheidet
                    val prop = JSONObject(); diff.forEach { prop.put(it, e.opt(it)) }
                    pending += Pending(email, ts(e), diff.associateWith { localValue(a, it).toString() }, prop)
                } else {
                    a = a.copy(name = e.optString("displayName", a.name), updatedAt = ts(e))
                    changed = true
                }
            }
            if (e.optLong("sigUpdatedAt") > a.sigUpdatedAt) {
                a = a.copy(signature = e.optString("signature"), signatureHtml = e.optString("signatureHtml"), sigUpdatedAt = e.optLong("sigUpdatedAt"))
                changed = true
            }
            if (e.optLong("colorUpdatedAt") > a.colorUpdatedAt) {
                a = a.copy(color = e.optString("color"), colorUpdatedAt = e.optLong("colorUpdatedAt"))
                changed = true
            }
            accounts[i] = a
        }
        val kept = JSONObject()
        for (s in SECTIONS) kept.put(s, obj(doc, s))
        kept.put("prefs", obj(doc, "prefs"))
        return Applied(accounts, changed, pending, kept)
    }

    /** Bestätigte Serveränderung übernehmen */
    fun acceptPending(a: Account, p: Pending): Account = withConn(a, p.proposed).copy(updatedAt = System.currentTimeMillis())
}
