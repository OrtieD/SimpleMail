package de.simplemail.tablet.sync

import de.simplemail.tablet.data.AccountStore
import de.simplemail.tablet.mail.MailClient
import org.json.JSONObject

/** Ein Abgleich: holen, zusammenführen, übernehmen, bei Änderung zurückschreiben (wie syncNow in Windows) */
class SyncEngine(private val store: AccountStore, private val state: SyncState) {
    data class Result(val ok: Boolean, val message: String, val accountsChanged: Boolean = false, val pending: Int = 0)

    /** App und Push-Dienst haben eigene Instanzen – nie zwei Abgleiche gleichzeitig */
    fun syncNow(): Result = synchronized(RUN_LOCK) { run() }

    companion object { val RUN_LOCK = Any() }

    private fun run(): Result {
        if (!state.enabled) return Result(false, "Abgleich ist ausgeschaltet.")
        val accounts = store.load()
        val acc = accounts.firstOrNull { it.email.equals(state.accountEmail, true) }
            ?: return Result(false, "Sync-Konto ist nicht eingerichtet.").also { state.result(false, it.message) }
        val pw = store.password(acc.id)
        if (pw.isEmpty()) return Result(false, "Für das Sync-Konto fehlt das Passwort.").also { state.result(false, it.message) }
        val client = MailClient(acc, pw)
        return try {
            val folder = client.syncFolderPath()
            val pass = state.passphrase()
            val rawJson = client.pullSyncJson(folder)
            var remote: JSONObject? = null
            var remoteEncrypted = false
            if (rawJson != null) {
                val o = JSONObject(rawJson)
                if (SyncCrypto.isEncrypted(o)) {
                    remoteEncrypted = true
                    remote = JSONObject(SyncCrypto.decrypt(o, pass))
                } else if (pass.isEmpty()) {
                    remote = o
                }
                // Mit Sync-Passwort nur verschlüsselte Dokumente übernehmen – ein unverschlüsseltes könnte untergeschoben sein
            }
            val local = SyncDoc.buildLocal(accounts, state.deletedAccounts(), state.kept())
            val merged = SyncDoc.merge(local, remote)
            val applied = SyncDoc.apply(merged, store.load())
            if (applied.changed) store.replaceAll(applied.accounts)
            state.mergeKept(applied.kept)
            state.setPending(applied.pending)
            val wantEncrypted = pass.isNotEmpty()
            if (remote == null || SyncDoc.canonical(remote) != SyncDoc.canonical(merged) || remoteEncrypted != wantEncrypted) {
                val payload = if (wantEncrypted) SyncCrypto.encrypt(merged.toString(), pass).toString() else merged.toString()
                client.pushSyncJson(folder, payload)
            }
            state.result(true, null)
            Result(true, "Abgeglichen", applied.changed, applied.pending.size)
        } catch (e: Exception) {
            val msg = if (e is SyncException) e.message!! else "Abgleich fehlgeschlagen: " + de.simplemail.tablet.ui.AppViewModel.message(e)
            state.result(false, msg)
            Result(false, msg)
        } finally {
            client.close()
        }
    }
}
