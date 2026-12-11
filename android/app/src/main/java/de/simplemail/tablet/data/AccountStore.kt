package de.simplemail.tablet.data

import de.simplemail.tablet.model.Account
import de.simplemail.tablet.model.Security
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Konten als accounts.json im App-Ordner; Passwörter nur verschlüsselt */
class AccountStore(private val dir: File, private val secrets: Secrets) {
    private val file get() = File(dir, "accounts.json")

    private val orderFile get() = File(dir, "account-order.json")

    /** Reihenfolge der Konten nur für dieses Tablet (E-Mail-Adressen, klein) – neue Konten kommen ans Ende */
    fun order(): List<String> = runCatching { JSONArray(orderFile.readText()).let { a -> (0 until a.length()).map { a.getString(it) } } }.getOrDefault(emptyList())

    fun setOrder(emails: List<String>) { dir.mkdirs(); orderFile.writeText(JSONArray(emails.map { it.lowercase() }).toString()) }

    fun load(): List<Account> {
        val f = file
        if (!f.exists()) return emptyList()
        val list = try {
            val arr = JSONArray(f.readText())
            (0 until arr.length()).mapNotNull { i -> fromJson(arr.getJSONObject(i)) }
        } catch (e: Exception) {
            emptyList()
        }
        val order = order()
        if (order.isEmpty()) return list
        return list.withIndex().sortedWith(compareBy({ order.indexOf(it.value.email.lowercase()).let { i -> if (i < 0) Int.MAX_VALUE else i } }, { it.index }))
            .map { it.value }
    }

    fun password(accountId: String): String {
        val f = file
        if (!f.exists()) return ""
        val arr = JSONArray(f.readText())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (o.optString("id") == accountId) return runCatching { secrets.decrypt(o.optString("password")) }.getOrDefault("")
        }
        return ""
    }

    /** Alle Konten auf einmal ersetzen (nach dem Sync); Passwörter bleiben je Konto-ID erhalten */
    fun replaceAll(list: List<Account>) {
        val old = if (file.exists()) JSONArray(file.readText()) else JSONArray()
        val pw = (0 until old.length()).associate { i -> old.getJSONObject(i).let { it.optString("id") to it.optString("password") } }
        val out = JSONArray()
        list.forEach { a -> out.put(toJson(a).put("password", pw[a.id].orEmpty())) }
        write(out)
    }

    fun hasPassword(accountId: String): Boolean = password(accountId).isNotEmpty()

    /** Speichert oder ersetzt ein Konto; password null = altes Passwort behalten */
    fun save(account: Account, password: String?) {
        val old = if (file.exists()) JSONArray(file.readText()) else JSONArray()
        val out = JSONArray()
        var keptPw = ""
        for (i in 0 until old.length()) {
            val o = old.getJSONObject(i)
            if (o.optString("id") == account.id) keptPw = o.optString("password") else out.put(o)
        }
        val json = toJson(account)
        json.put("password", if (password != null) secrets.encrypt(password) else keptPw)
        out.put(json)
        write(out)
    }

    fun remove(accountId: String) {
        if (!file.exists()) return
        val old = JSONArray(file.readText())
        val out = JSONArray()
        for (i in 0 until old.length()) {
            val o = old.getJSONObject(i)
            if (o.optString("id") != accountId) out.put(o)
        }
        write(out)
    }

    private fun write(arr: JSONArray) {
        dir.mkdirs()
        val tmp = File(dir, "accounts.json.tmp")
        tmp.writeText(arr.toString(1))
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    companion object {
        fun toJson(a: Account) = JSONObject().apply {
            put("id", a.id); put("displayName", a.name); put("email", a.email); put("username", a.username)
            put("imapHost", a.imapHost); put("imapPort", a.imapPort); put("imapSecurity", a.imapSecurity.name.lowercase())
            put("smtpHost", a.smtpHost); put("smtpPort", a.smtpPort); put("smtpSecurity", a.smtpSecurity.name.lowercase())
            put("color", a.color); put("updatedAt", a.updatedAt)
            put("signature", a.signature); put("signatureHtml", a.signatureHtml); put("sigUpdatedAt", a.sigUpdatedAt)
            put("colorUpdatedAt", a.colorUpdatedAt); put("fromSync", a.fromSync); put("allowInvalidCerts", a.allowInvalidCerts)
        }

        fun fromJson(o: JSONObject): Account? {
            val id = o.optString("id"); val email = o.optString("email")
            if (id.isBlank() || email.isBlank()) return null
            fun sec(s: String, def: Security) = Security.entries.firstOrNull { it.name.equals(s, true) } ?: def
            return Account(
                id = id, name = o.optString("displayName", o.optString("name")), email = email,
                username = o.optString("username").ifBlank { email },
                imapHost = o.optString("imapHost"), imapPort = o.optInt("imapPort", 993),
                imapSecurity = sec(o.optString("imapSecurity"), Security.SSL),
                smtpHost = o.optString("smtpHost"), smtpPort = o.optInt("smtpPort", 465),
                smtpSecurity = sec(o.optString("smtpSecurity"), Security.SSL),
                color = o.optString("color"), updatedAt = o.optLong("updatedAt"),
                signature = o.optString("signature"), signatureHtml = o.optString("signatureHtml"),
                sigUpdatedAt = o.optLong("sigUpdatedAt"), colorUpdatedAt = o.optLong("colorUpdatedAt"),
                fromSync = o.optBoolean("fromSync"), allowInvalidCerts = o.optBoolean("allowInvalidCerts"),
            )
        }
    }
}
