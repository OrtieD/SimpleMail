package de.simplemail.tablet.data

import de.simplemail.tablet.model.MailHeader
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** Offline-Zwischenspeicher wie Windows: Kopfzeilen je Ordner (headers.json) + Mails als .eml */
class MailCache(private val root: File) {
    private fun folderDir(accountId: String, folder: String): File {
        val h = MessageDigest.getInstance("SHA-1").digest(folder.toByteArray()).joinToString("") { "%02x".format(it) }.take(16)
        return File(File(root, accountId.replace(Regex("[^A-Za-z0-9_-]"), "_")), h)
    }

    fun headers(accountId: String, folder: String): List<MailHeader>? {
        val f = File(folderDir(accountId, folder), "headers.json")
        if (!f.exists()) return null
        return runCatching {
            val o = JSONObject(f.readText())
            val arr = o.getJSONArray("messages")
            (0 until arr.length()).map { i ->
                val m = arr.getJSONObject(i)
                MailHeader(
                    accountId, folder, m.getLong("uid"), m.optString("subject"), m.optString("fromName"),
                    m.optString("fromAddress"), m.optLong("date"), m.optBoolean("seen"), m.optBoolean("flagged"), m.optString("messageId"),
                    m.optString("category", "personal"), m.optString("to"), m.optString("recipients"),
                    m.optInt("spamScore"), m.optBoolean("authFailed"),
                )
            }
        }.getOrNull()
    }

    fun saveHeaders(accountId: String, folder: String, uidValidity: Long, list: List<MailHeader>) {
        val dir = folderDir(accountId, folder)
        val file = File(dir, "headers.json")
        // Neue UIDVALIDITY: alte UIDs gelten nicht mehr → Ordner-Cache verwerfen
        val old = runCatching { JSONObject(file.readText()).optLong("uidValidity") }.getOrNull()
        if (old != null && old != uidValidity) dir.deleteRecursively()
        dir.mkdirs()
        val arr = JSONArray()
        list.forEach { h ->
            arr.put(JSONObject().apply {
                put("uid", h.uid); put("subject", h.subject); put("fromName", h.fromName); put("fromAddress", h.fromAddress)
                put("date", h.date); put("seen", h.seen); put("flagged", h.flagged); put("messageId", h.messageId)
                put("category", h.category); put("to", h.to); put("recipients", h.recipients)
                put("spamScore", h.spamScore); put("authFailed", h.authFailed)
            })
        }
        val tmp = File(dir, "headers.json.tmp")
        tmp.writeText(JSONObject().put("uidValidity", uidValidity).put("savedAt", System.currentTimeMillis()).put("messages", arr).toString())
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    /** Gelesen/Markiert im gespeicherten Ordner nachziehen, damit die gespeicherte Liste nicht den alten Stand zeigt */
    @Synchronized
    fun updateFlags(list: List<MailHeader>) {
        for ((k, l) in list.groupBy { it.accountId to it.folder }) {
            val file = File(folderDir(k.first, k.second), "headers.json")
            if (!file.exists()) continue
            runCatching {
                val o = JSONObject(file.readText())
                val arr = o.getJSONArray("messages")
                val byUid = l.associateBy { it.uid }
                for (i in 0 until arr.length()) {
                    val m = arr.getJSONObject(i)
                    byUid[m.getLong("uid")]?.let { h -> m.put("seen", h.seen); m.put("flagged", h.flagged) }
                }
                val tmp = File(file.parentFile, "headers.json.tmp")
                tmp.writeText(o.toString())
                if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
            }
        }
    }

    fun body(h: MailHeader): ByteArray? = File(folderDir(h.accountId, h.folder), "${h.uid}.eml").takeIf { it.exists() }?.readBytes()

    fun saveBody(h: MailHeader, raw: ByteArray) {
        val dir = folderDir(h.accountId, h.folder).apply { mkdirs() }
        File(dir, "${h.uid}.eml").writeBytes(raw)
        trim()
    }

    fun clearAccount(accountId: String) {
        File(root, accountId.replace(Regex("[^A-Za-z0-9_-]"), "_")).deleteRecursively()
    }

    fun sizeBytes(): Long = root.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    fun clearAll() { root.deleteRecursively() }

    /** Mails im Cache auf ca. 200 MB begrenzen, älteste zuerst löschen */
    fun trim(limit: Long = 200L * 1024 * 1024) {
        val files = root.walkTopDown().filter { it.isFile && it.name.endsWith(".eml") }.toMutableList()
        var total = files.sumOf { it.length() }
        if (total <= limit) return
        files.sortBy { it.lastModified() }
        for (f in files) {
            if (total <= limit * 0.8) break
            total -= f.length(); f.delete()
        }
    }
}
