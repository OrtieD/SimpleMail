package de.simplemail.tablet.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Postausgang: ohne Verbindung gesendete Mails (fertige Mail-Datei), werden später automatisch zugestellt */
class Outbox(private val dir: File) {
    data class Item(val id: String, val accountId: String, val subject: String, val to: String, val at: Long, val lastError: String,
                    val draftAccount: String = "", val draftFolder: String = "", val draftUid: Long = 0, val draftMid: String = "")

    private val index get() = File(dir, "outbox.json")

    @Synchronized
    fun list(): List<Item> = runCatching {
        val a = JSONArray(index.readText())
        (0 until a.length()).map { i -> a.getJSONObject(i).let { o ->
            Item(o.getString("id"), o.getString("accountId"), o.optString("subject"), o.optString("to"), o.optLong("at"), o.optString("lastError"),
                o.optString("draftAccount"), o.optString("draftFolder"), o.optLong("draftUid"), o.optString("draftMid"))
        } }
    }.getOrDefault(emptyList())

    private fun write(list: List<Item>) {
        dir.mkdirs()
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("id", it.id).put("accountId", it.accountId).put("subject", it.subject).put("to", it.to)
            .put("at", it.at).put("lastError", it.lastError).put("draftAccount", it.draftAccount).put("draftFolder", it.draftFolder)
            .put("draftUid", it.draftUid).put("draftMid", it.draftMid)) }
        val tmp = File(dir, "outbox.json.tmp")
        tmp.writeText(a.toString())
        if (!tmp.renameTo(index)) { index.delete(); tmp.renameTo(index) }
    }

    @Synchronized
    fun add(item: Item, raw: ByteArray): Item {
        val it = item.copy(id = item.id.ifEmpty { UUID.randomUUID().toString() })
        dir.mkdirs()
        File(dir, "${it.id}.eml").writeBytes(raw)
        write(list() + it)
        return it
    }

    fun raw(id: String): ByteArray? = File(dir, "$id.eml").takeIf { it.exists() }?.readBytes()

    @Synchronized
    fun remove(id: String) {
        write(list().filter { it.id != id })
        File(dir, "$id.eml").delete()
    }

    @Synchronized
    fun setError(id: String, msg: String) = write(list().map { if (it.id == id) it.copy(lastError = msg) else it })

    @Synchronized
    fun removeAccount(accountId: String) = list().filter { it.accountId == accountId }.forEach { remove(it.id) }
}
