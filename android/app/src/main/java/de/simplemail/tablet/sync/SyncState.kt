package de.simplemail.tablet.sync

import de.simplemail.tablet.data.Secrets
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Gerätebezogener Sync-Zustand (sync-state.json) und mitgeführte Sync-Bereiche (sync-data.json) */
class SyncState(private val dir: File, private val secrets: Secrets) {
    private val stateFile get() = File(dir, "sync-state.json")
    private val dataFile get() = File(dir, "sync-data.json")

    private fun read(f: File): JSONObject = runCatching { JSONObject(f.readText()) }.getOrDefault(JSONObject())
    private fun write(f: File, o: JSONObject) {
        dir.mkdirs()
        val tmp = File(dir, f.name + ".tmp")
        tmp.writeText(o.toString())
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    private fun update(block: (JSONObject) -> Unit) = synchronized(LOCK) { val o = read(stateFile); block(o); write(stateFile, o) }

    val enabled: Boolean get() = read(stateFile).optBoolean("enabled", false)
    val accountEmail: String get() = read(stateFile).optString("accountEmail")
    val lastSync: Long get() = read(stateFile).optLong("lastSync")
    val lastError: String get() = read(stateFile).optString("lastError")

    fun configure(enabled: Boolean, accountEmail: String) = update { it.put("enabled", enabled).put("accountEmail", accountEmail.lowercase()) }

    fun passphrase(): String = read(stateFile).optString("passphrase").let { if (it.isEmpty()) "" else runCatching { secrets.decrypt(it) }.getOrDefault("") }
    fun setPassphrase(p: String) = update { it.put("passphrase", if (p.isEmpty()) "" else secrets.encrypt(p)) }

    fun result(ok: Boolean, error: String?) = update {
        if (ok) it.put("lastSync", System.currentTimeMillis())
        it.put("lastError", error ?: "")
    }

    fun deletedAccounts(): Map<String, Long> {
        val o = read(stateFile).optJSONObject("deletedAccounts") ?: return emptyMap()
        return o.keys().asSequence().associateWith { o.optLong(it) }
    }
    fun markDeleted(email: String) = update { it.put("deletedAccounts", (it.optJSONObject("deletedAccounts") ?: JSONObject()).put(email.lowercase(), System.currentTimeMillis())) }
    fun unmarkDeleted(email: String) = update { it.optJSONObject("deletedAccounts")?.remove(email.lowercase()) }

    fun pending(): List<SyncDoc.Pending> {
        val arr = read(stateFile).optJSONArray("pending") ?: return emptyList()
        return (0 until arr.length()).map { i ->
            val p = arr.getJSONObject(i)
            val cur = p.optJSONObject("current") ?: JSONObject()
            SyncDoc.Pending(p.getString("email"), p.optLong("updatedAt"), cur.keys().asSequence().associateWith { cur.optString(it) }, p.optJSONObject("proposed") ?: JSONObject())
        }
    }
    fun setPending(list: List<SyncDoc.Pending>) = update {
        val arr = JSONArray()
        list.forEach { p -> arr.put(JSONObject().put("email", p.email).put("updatedAt", p.updatedAt).put("current", JSONObject(p.current)).put("proposed", p.proposed)) }
        it.put("pending", arr)
    }

    /** Mitgeführte Bereiche (Regeln, Kontakte, … und prefs) – Nutzung ab 0.4, prefs nie angewendet */
    fun kept(): JSONObject = read(dataFile)
    fun setKept(o: JSONObject) = synchronized(LOCK) { write(dataFile, o) }

    /** Ein Bereich der mitgeführten Daten (rules, contacts, snoozes, senderCats, blocked …) */
    fun section(name: String): JSONObject = kept().optJSONObject(name) ?: JSONObject()

    /** Eintrag lokal ändern (mit updatedAt); geht beim nächsten Abgleich an Mac/Windows */
    fun putEntry(section: String, key: String, value: JSONObject) = synchronized(LOCK) {
        val k = read(dataFile)
        val sec = k.optJSONObject(section) ?: JSONObject().also { k.put(section, it) }
        sec.put(key, value)
        write(dataFile, k)
    }

    /**
     * Ergebnis eines Abgleichs speichern, ohne lokale Änderungen zu verlieren, die während des Abgleichs
     * entstanden sind (z. B. „Später“ angetippt): je Eintrag gewinnt der neuere.
     */
    fun mergeKept(fromSync: JSONObject) = synchronized(LOCK) {
        val cur = read(dataFile)
        val out = JSONObject()
        for (s in SyncDoc.SECTIONS) out.put(s, SyncDoc.mergeMaps(SyncDoc.obj(fromSync, s), SyncDoc.obj(cur, s)))
        out.put("prefs", SyncDoc.obj(fromSync, "prefs"))
        write(dataFile, out)
    }

    companion object {
        /** Gemeinsame Sperre für App und Push-Dienst (eigene Instanzen, gleiche Dateien) */
        val LOCK = Any()
    }
}
