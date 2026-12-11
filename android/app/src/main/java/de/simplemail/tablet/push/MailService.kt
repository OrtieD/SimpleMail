package de.simplemail.tablet.push

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.ServiceCompat
import de.simplemail.tablet.data.AccountStore
import de.simplemail.tablet.data.KeystoreSecrets
import de.simplemail.tablet.mail.MailClient
import de.simplemail.tablet.model.Account

/**
 * Push: hält je Konto eine IDLE-Verbindung auf den Posteingang.
 * Vordergrunddienst (specialUse), damit Android ihn nicht nach kurzer Zeit beendet.
 */
class MailService : Service() {
    private val workers = mutableMapOf<String, Worker>()
    private var ticker: Thread? = null

    /** Erinnerungen für „Später“, wenn die App geschlossen ist (in der App erledigt das das ViewModel) */
    private fun startTicker() {
        if (ticker?.isAlive == true) return
        ticker = Thread({
            val state = de.simplemail.tablet.sync.SyncState(filesDir, KeystoreSecrets())
            var lastSync = 0L
            while (!Thread.currentThread().isInterrupted) {
                if (!MailEvents.appVisible) runCatching {
                    for (e in de.simplemail.tablet.logic.SnoozeTicker.due(state)) Notifier.reminder(this, e.sender, e.subject)
                }
                // Abgleich alle 5 Minuten auch bei geschlossener App (wie Windows im Hintergrund)
                val now = System.currentTimeMillis()
                if (!MailEvents.appVisible && state.enabled && now - lastSync >= 5 * 60_000L && now - state.lastSync >= 4 * 60_000L) {
                    lastSync = now
                    runCatching { de.simplemail.tablet.sync.SyncEngine(AccountStore(filesDir, KeystoreSecrets()), state).syncNow() }
                        .onFailure { de.simplemail.tablet.data.DiagLog.add("Abgleich im Hintergrund", it) }
                }
                try { Thread.sleep(60_000) } catch (_: InterruptedException) { break }
            }
        }, "snooze-ticker").apply { isDaemon = true; start() }
    }

    /** Keine Benachrichtigung für gesperrte Absender und erkannten Spam (wird beim nächsten Abruf aussortiert) */
    private fun looksLikeSpam(h: de.simplemail.tablet.model.MailHeader): Boolean = runCatching {
        val state = de.simplemail.tablet.sync.SyncState(filesDir, KeystoreSecrets())
        if (de.simplemail.tablet.logic.Rules.isBlocked(h.fromAddress, state.section("blocked"))) return true
        val lp = runCatching { org.json.JSONObject(java.io.File(filesDir, "local-prefs.json").readText()) }.getOrDefault(org.json.JSONObject())
        val sp = lp.optJSONObject("spamFilter") ?: org.json.JSONObject()
        if (!sp.optBoolean("enabled", true)) return false
        val norm = de.simplemail.tablet.logic.Smart::normAddr
        val known = de.simplemail.tablet.logic.Contacts.live(state.section("contacts")).flatMap { c -> c.emails.map(norm) }.toSet() +
            state.section("trusted").let { t -> t.keys().asSequence().filter { t.optJSONObject(it)?.optBoolean("deleted") != true }.map(norm).toSet() }
        val own = AccountStore(filesDir, KeystoreSecrets()).load().map { norm(it.email) }.toSet()
        de.simplemail.tablet.logic.Security.isSpam(h.fromAddress, h.spamScore, h.authFailed, sp.optString("level", "medium"), own, known)
    }.getOrDefault(false)

    private inner class Worker(val account: Account, password: String) : Thread("idle-" + account.email) {
        @Volatile var running = true
        val client = MailClient(account, password)
        override fun run() {
            var wait = 5_000L
            while (running) {
                try {
                    val inbox = client.folders().firstOrNull { it.role == de.simplemail.tablet.model.FolderRole.INBOX }?.path ?: "INBOX"
                    wait = 5_000L
                    client.watch(inbox, { running }) { list ->
                        MailEvents.emit(list)
                        if (!MailEvents.appVisible) Notifier.newMail(this@MailService, list.filter { !looksLikeSpam(it) })
                    }
                } catch (e: Exception) {
                    if (!running) break
                    client.close()
                    try { sleep(wait) } catch (_: InterruptedException) { break }
                    wait = (wait * 2).coerceAtMost(5 * 60_000L)   // Netz weg: langsam neu versuchen
                }
            }
            client.close()
        }
        fun shutdown() { running = false; client.stopWatch(); interrupt() }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Notifier.channels(this)
        val store = AccountStore(filesDir, KeystoreSecrets())
        val accounts = store.load().filter { !it.fromSync && store.hasPassword(it.id) }
        if (accounts.isEmpty()) { stopSelf(); return START_NOT_STICKY }
        ServiceCompat.startForeground(this, 1, Notifier.serviceNotification(this, accounts.size), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        // Konten abgleichen: neue starten, entfernte/geänderte beenden
        val wanted = accounts.associateBy { it.id }
        workers.keys.filter { id -> wanted[id] == null || wanted[id] != workers[id]?.account }.forEach { workers.remove(it)?.shutdown() }
        for (a in accounts) if (workers[a.id] == null) {
            Worker(a, store.password(a.id)).also { workers[a.id] = it; it.isDaemon = true; it.start() }
        }
        startTicker()
        return START_STICKY
    }

    override fun onDestroy() {
        ticker?.interrupt()
        workers.values.forEach { it.shutdown() }
        workers.clear()
    }

    companion object {
        fun start(ctx: Context) {
            runCatching { ctx.startForegroundService(Intent(ctx, MailService::class.java)) }
        }
    }
}

/** Nach dem Neustart des Tablets Push wieder starten */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) MailService.start(context)
    }
}
