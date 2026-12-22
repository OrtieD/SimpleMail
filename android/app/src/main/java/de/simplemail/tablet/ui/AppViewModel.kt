package de.simplemail.tablet.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.simplemail.tablet.data.AccountStore
import de.simplemail.tablet.data.KeystoreSecrets
import de.simplemail.tablet.data.Secrets
import de.simplemail.tablet.mail.MailClient
import de.simplemail.tablet.mail.Drafts
import de.simplemail.tablet.data.MailCache
import de.simplemail.tablet.model.Account
import de.simplemail.tablet.model.AttachmentInfo
import de.simplemail.tablet.model.ComposeMode
import de.simplemail.tablet.model.Draft
import de.simplemail.tablet.model.DraftRef
import de.simplemail.tablet.push.MailEvents
import de.simplemail.tablet.sync.SyncDoc
import de.simplemail.tablet.sync.SyncEngine
import de.simplemail.tablet.sync.SyncState
import de.simplemail.tablet.model.FolderRole
import de.simplemail.tablet.model.MailContent
import de.simplemail.tablet.model.MailFolder
import de.simplemail.tablet.model.MailHeader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** Was links ausgewählt ist: alle Posteingänge oder ein Ordner eines Kontos */
sealed class Selection {
    data object AllInboxes : Selection()
    data class InFolder(val folder: MailFolder) : Selection()
    /** Zurückgestellte Mails („Später“) aller Posteingänge */
    data object Snoozed : Selection()
    data object ContactList : Selection()
}

/** Eine Zeile der Mailliste: Mail oder einklappbare Gruppe der Smart Inbox */
sealed class ListItem {
    data class Mail(val h: MailHeader) : ListItem()
    data class Group(val cat: String, val count: Int, val unread: Int, val expanded: Boolean) : ListItem()
}

data class UiState(
    val accounts: List<Account> = emptyList(),
    val folders: Map<String, List<MailFolder>> = emptyMap(),
    val selection: Selection = Selection.AllInboxes,
    val headers: List<MailHeader> = emptyList(),
    val loadingList: Boolean = false,
    val openMail: MailHeader? = null,
    val content: MailContent? = null,
    val loadingContent: Boolean = false,
    val error: String? = null,
    val accountDialog: Boolean = false,
    val accountBusy: Boolean = false,
    val accountError: String? = null,
    /** Offenes Schreibfenster */
    val draft: Draft? = null,
    val sending: Boolean = false,
    /** Externe Bilder für diese Mail erlaubt */
    val remoteAllowed: Boolean = false,
    /** Kontoeinstellungen offen für dieses Konto */
    val settingsFor: String? = null,
    val info: String? = null,
    val offline: Boolean = false,
    // Abgleich mit Mac/Windows
    val syncDialog: Boolean = false,
    val syncEnabled: Boolean = false,
    val syncAccount: String = "",
    val syncHasPass: Boolean = false,
    val syncBusy: Boolean = false,
    val syncStatus: String = "",
    val pending: List<SyncDoc.Pending> = emptyList(),
    /** Passwort-Eingabe für ein per Sync übernommenes Konto */
    val passwordFor: String? = null,
    val passwordBusy: Boolean = false,
    val passwordError: String? = null,
    // Alltag (0.4)
    val selected: Set<String> = emptySet(),
    val expanded: Set<String> = emptySet(),
    val search: String = "",
    val searchResults: List<MailHeader>? = null,
    val searching: Boolean = false,
    val snoozes: List<de.simplemail.tablet.logic.Snoozes.Entry> = emptyList(),
    val contacts: List<de.simplemail.tablet.logic.Contacts.Contact> = emptyList(),
    /** Vorbelegung (Name, E-Mail) für einen neuen Kontakt */
    val contactPrefill: Pair<String, String>? = null,
    val senderCats: Map<String, String> = emptyMap(),
    /** Absender, die immer „Persönlich“ sind: Kontakte und eigene Konten */
    val known: Set<String> = emptySet(),
    val snoozeFor: List<MailHeader>? = null,
    val moveFor: List<MailHeader>? = null,
    val rulesDialog: Boolean = false,
    val rulesBusy: Boolean = false,
    val rulesReport: String? = null,
    val openContact: String? = null,
    val logDialog: Boolean = false,
    // Einstellungen (0.4.2): offener Reiter, null = zu
    val prefsTab: String? = null,
    val prefsBusy: Boolean = false,
    val prefsMsg: String? = null,
    /** Zähler, damit die Einstellungen nach Änderungen an Sync-Bereichen neu zeichnen */
    val keptGen: Int = 0,
    /** Externe Inhalte blockieren (nur dieses Tablet, wie blockImages unter Windows) */
    val blockImages: Boolean = true,
    val trusted: Set<String> = emptySet(),
    // Sicherheit (0.5): Spamfilter nur für dieses Tablet (prefs werden nicht abgeglichen)
    val spamEnabled: Boolean = true,
    val spamLevel: String = "medium",
    /** Rückfrage vor dem Öffnen eines riskanten Anhangs */
    val riskyAttachment: AttachmentInfo? = null,
    /** Beantwortete Einladungen (Mail-Schlüssel → ACCEPTED/TENTATIVE/DECLINED) wie S.inviteAnswers */
    val inviteAnswers: Map<String, String> = emptyMap(),
    val inviteBusy: Boolean = false,
    /** Postausgang: offline gesendete Mails */
    val outbox: List<de.simplemail.tablet.data.Outbox.Item> = emptyList(),
    val showOutbox: Boolean = false,
    /** Hochformat dreispaltig (nur dieses Tablet, Vorgabe aus) */
    val portraitThree: Boolean = false,
    /** Dialog „Online-Meeting / Termin“ (null = zu) */
    val meetingDialog: AppViewModel.MeetingPrefill? = null,
    val meetingBusy: Boolean = false,
    val meetingError: String? = null,
    /** Auswählen-Modus: Antippen markiert statt zu öffnen */
    val selectMode: Boolean = false,
)

/** Für Tests austauschbar (Robolectric kennt den Android Keystore nicht) */
object Services {
    var secrets: Secrets? = null
    var dataDir: java.io.File? = null
    var cacheDir: java.io.File? = null
    /** Push-Dienst starten (in Tests abgeschaltet) */
    var startPush: Boolean = true
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val store = AccountStore(Services.dataDir ?: app.filesDir, Services.secrets ?: KeystoreSecrets())
    private val secrets: Secrets = Services.secrets ?: KeystoreSecrets()
    private val syncState = SyncState(Services.dataDir ?: app.filesDir, secrets)
    private val engine = SyncEngine(store, syncState)
    private var syncJob: Job? = null
    private val cache = MailCache(java.io.File(Services.cacheDir ?: app.cacheDir, "mail"))
    /** Rohdaten der offenen Mail (für Anhänge und eingebettete Bilder) */
    @Volatile private var openRaw: ByteArray? = null
    private val clients = mutableMapOf<String, MailClient>()
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()
    private var listJob: Job? = null
    private val dataDir = Services.dataDir ?: app.filesDir
    private val rules = de.simplemail.tablet.logic.RuleRunner(dataDir)
    private val localPrefs = java.io.File(dataDir, "local-prefs.json")
    private val outbox = de.simplemail.tablet.data.Outbox(java.io.File(dataDir, "outbox"))
    @Volatile private var outboxBusy = false
    /** Gerade verschobene/gelöschte Mails: ein laufender Abruf soll sie nicht wieder einblenden */
    private val removed = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private var contentJob: Job? = null
    private data class Pending(val seen: Boolean?, val flagged: Boolean?, val at: Long, val done: Long = 0L)
    /** Gelesen/Markiert lokal geändert: gilt, bis ein Abruf nach der Server-Bestätigung kommt (höchstens 10 Minuten) */
    private val pendingFlags = java.util.concurrent.ConcurrentHashMap<String, Pending>()

    init {
        de.simplemail.tablet.data.DiagLog.dir = dataDir
        val accounts = store.load()
        _state.update { it.copy(accounts = accounts, accountDialog = accounts.isEmpty()) }
        loadSyncState()
        val exp = runCatching { org.json.JSONObject(localPrefs.readText()).optJSONArray("expandedGroups") }.getOrNull()
        val lp = runCatching { org.json.JSONObject(localPrefs.readText()) }.getOrDefault(org.json.JSONObject())
        val sp = lp.optJSONObject("spamFilter") ?: org.json.JSONObject()
        _state.update { it.copy(expanded = (0 until (exp?.length() ?: 0)).map { i -> exp!!.getString(i) }.toSet(),
            blockImages = lp.optBoolean("blockImages", true), portraitThree = lp.optBoolean("portraitThree", false), spamEnabled = sp.optBoolean("enabled", true),
            spamLevel = sp.optString("level").takeIf { l -> l in de.simplemail.tablet.logic.Security.SPAM_LEVELS } ?: "medium") }
        if (accounts.isNotEmpty()) {
            showCachedList()
            refreshAll()
            startPush()
        }
        _state.update { it.copy(outbox = outbox.list()) }
        // Postausgang alle 30 Sekunden abarbeiten (wie processOutbox in Windows)
        viewModelScope.launch {
            while (true) {
                kotlinx.coroutines.delay(OUTBOX_INTERVAL_MS)
                if (_state.value.outbox.isNotEmpty()) processOutbox()
            }
        }
        // Abgleich beim Start und alle 5 Minuten (wie Windows)
        viewModelScope.launch {
            while (true) {
                if (syncState.enabled) runSync(quiet = true)
                kotlinx.coroutines.delay(SYNC_INTERVAL_MS)
            }
        }
        // Erinnerungen für „Später“ (wie tick() in Windows)
        viewModelScope.launch {
            while (true) {
                tickSnoozes()
                kotlinx.coroutines.delay(30_000)
            }
        }
        // Neue Mails vom Push-Dienst: Liste und Zähler auffrischen
        viewModelScope.launch {
            MailEvents.newMail.collect { list ->
                val ids = list.map { it.accountId }.toSet()
                val sel = _state.value.selection
                val affects = sel is Selection.AllInboxes || (sel is Selection.InFolder && sel.folder.accountId in ids)
                if (affects) loadList(quiet = true)
                refreshFolders(ids)
            }
        }
    }

    private fun startPush() {
        if (Services.startPush) de.simplemail.tablet.push.MailService.start(getApplication())
    }

    /** Sofort die zuletzt gespeicherte Liste zeigen (Offline-Start) */
    private fun showCachedList() {
        val list = cachedHeaders(_state.value.selection)
        if (list.isNotEmpty()) _state.update { it.copy(headers = list) }
    }

    private fun inboxPath(accountId: String) =
        _state.value.folders[accountId]?.firstOrNull { it.role == FolderRole.INBOX }?.path ?: "INBOX"

    private fun cachedHeaders(sel: Selection): List<MailHeader> = when (sel) {
        is Selection.InFolder -> cache.headers(sel.folder.accountId, sel.folder.path).orEmpty()
        Selection.AllInboxes, Selection.Snoozed -> _state.value.accounts.flatMap { cache.headers(it.id, inboxPath(it.id)).orEmpty() }.sortedByDescending { it.date }
        Selection.ContactList -> emptyList()
    }

    private fun refreshFolders(ids: Set<String>) {
        viewModelScope.launch(Dispatchers.IO) {
            for (a in _state.value.accounts.filter { it.id in ids }) {
                runCatching { client(a).folders() }.onSuccess { list -> _state.update { s -> s.copy(folders = s.folders + (a.id to list)) } }
            }
        }
    }

    /** Konto ist verbindbar (übernommene Konten erst nach Passwort-Eingabe) */
    private fun usable(a: Account) = !a.fromSync && store.hasPassword(a.id)

    private fun client(a: Account): MailClient = synchronized(clients) {
        clients.getOrPut(a.id) { MailClient(a, store.password(a.id)) }
    }

    fun accountOf(id: String): Account? = _state.value.accounts.firstOrNull { it.id == id }

    /** Ordnerlisten aller Konten und die aktuelle Liste neu laden */
    fun refreshAll() {
        viewModelScope.launch {
            val accounts = _state.value.accounts.filter { usable(it) }
            accounts.map { a ->
                async(Dispatchers.IO) {
                    try {
                        val list = client(a).folders()
                        _state.update { s -> s.copy(folders = s.folders + (a.id to list), offline = false) }
                    } catch (e: Exception) {
                        de.simplemail.tablet.data.DiagLog.add("Ordner ${a.imapHost}", e)
                        if (isNetwork(e)) _state.update { it.copy(offline = true) }
                        else showError("${a.name.ifBlank { a.email }}: ${message(e)}")
                    }
                }
            }.awaitAll()
            if (_state.value.outbox.isNotEmpty() && !_state.value.offline) processOutbox()
            loadList()
        }
    }

    fun select(sel: Selection) {
        _state.update { it.copy(selection = sel, headers = cachedHeaders(sel), openMail = null, content = null, selected = emptySet(), selectMode = false,
            searchResults = null, search = "", openContact = null) }
        if (sel != Selection.ContactList) loadList()
    }

    fun loadList(quiet: Boolean = false) {
        listJob?.cancel()
        listJob = viewModelScope.launch {
            if (!quiet) _state.update { it.copy(loadingList = true) }
            val sel = _state.value.selection
            val fetchStart = System.currentTimeMillis()
            var netFailed = false
            /** Ordner laden und zwischenspeichern; offline → letzte gespeicherte Fassung. Posteingang: Regeln auf neue Mails */
            fun fetch(a: Account, path: String): List<MailHeader> = try {
                val page = client(a).page(path)
                var list = page.headers
                if (path == inboxPath(a.id)) {
                    val fresh = rules.newSinceLastCheck(a.id, path, page.uidValidity, list)
                    if (fresh.isNotEmpty()) {
                        val r = rules.apply(client(a), a, _state.value.folders[a.id].orEmpty(), path, fresh, syncState.section("rules"), syncState.section("blocked"), spamFilter())
                        list = list.filter { it.uid !in r.moved }.map { h ->
                            if (h.uid in r.markedRead || h.uid in r.flagged) h.copy(seen = h.seen || h.uid in r.markedRead, flagged = h.flagged || h.uid in r.flagged) else h
                        }
                    }
                }
                cache.saveHeaders(a.id, path, page.uidValidity, list)
                list
            } catch (e: Exception) {
                de.simplemail.tablet.data.DiagLog.add("Laden ${a.imapHost} $path", e)
                if (isNetwork(e) && e !is java.net.SocketTimeoutException && e.cause !is java.net.SocketTimeoutException) netFailed = true
                else showError("${a.name.ifBlank { a.email }}: ${message(e)}")
                cache.headers(a.id, path).orEmpty()
            }
            val result = withContext(Dispatchers.IO) {
                runCatching { flushOps() }
                when (sel) {
                    is Selection.InFolder -> accountOf(sel.folder.accountId)?.let { fetch(it, sel.folder.path) }.orEmpty()
                    Selection.AllInboxes, Selection.Snoozed -> _state.value.accounts.filter { usable(it) }.map { a -> async { fetch(a, inboxPath(a.id)) } }
                        .awaitAll().flatten().sortedByDescending { it.date }
                    Selection.ContactList -> emptyList()
                }
            }
            val now = System.currentTimeMillis()
            removed.entries.removeIf { now - it.value > 120_000 }
            // Erledigt und danach frisch abgerufen → Server-Stand gilt; sonst lokale Änderung behalten
            pendingFlags.entries.removeIf { (it.value.done in 1 until fetchStart) || now - it.value.at > 600_000 }
            // Gerade geänderte Flags gewinnen gegen einen Abruf, der vorher begann (wie pendingFlags in Windows/Mac)
            val visible = applyQueued(result).filter { !removed.containsKey(it.key) }.map { h ->
                pendingFlags[h.key]?.let { p -> h.copy(seen = p.seen ?: h.seen, flagged = p.flagged ?: h.flagged) } ?: h
            }
            _state.update { it.copy(headers = visible, loadingList = false, offline = netFailed) }
        }
    }

    fun open(h: MailHeader) {
        contentJob?.cancel()
        openRaw = null
        _state.update { it.copy(openMail = h, content = null, loadingContent = true,
            remoteAllowed = !it.blockImages || (h.fromAddress.lowercase() in it.trusted && !h.authFailed)) }
        // Sofort als gelesen anzeigen und an den Server schicken (nicht erst nach dem Laden des Inhalts)
        if (!h.seen) {
            updateLocal(listOf(h)) { it.copy(seen = true) }
            _state.update { s -> s.copy(folders = s.folders.mapValues { (_, list) ->
                list.map { f -> if (f.accountId == h.accountId && f.path == h.folder && f.unread > 0) f.copy(unread = f.unread - 1) else f } }) }
            accountOf(h.accountId)?.let { a ->
                viewModelScope.launch(Dispatchers.IO) {
                    var ok = false
                    for (attempt in 0..2) {
                        val r = runCatching { client(a).setSeen(h, true) }
                        if (r.isSuccess) { ok = true; break }
                        de.simplemail.tablet.data.DiagLog.add("Gelesen ${a.imapHost} ${h.folder} (Versuch ${attempt + 1})", r.exceptionOrNull())
                        if (isNetwork(r.exceptionOrNull()!!)) {
                            // offline: später nachholen
                            queueOp(QOp(a.id, h.folder, listOf(h.uid), "seen", System.currentTimeMillis()))
                            return@launch
                        }
                        kotlinx.coroutines.delay(3000L * (attempt + 1))
                    }
                    if (ok) markDone(listOf(h)) else {
                        pendingFlags.remove(h.key)
                        showError("Gelesen-Markierung konnte nicht auf dem Server gespeichert werden.")
                    }
                }
            }
        }
        contentJob = viewModelScope.launch {
            val a = accountOf(h.accountId) ?: return@launch
            val c = withContext(Dispatchers.IO) {
                try {
                    val raw = cache.body(h) ?: client(a).raw(h)?.also { cache.saveBody(h, it) }
                    if (raw == null) null else {
                        openRaw = raw
                        MailClient.contentOf(h.copy(seen = true), raw)
                    }
                } catch (e: Exception) {
                    showError(if (isNetwork(e)) "Keine Verbindung – diese Mail ist noch nicht offline gespeichert." else message(e)); null
                }
            }
            _state.update { s ->
                s.copy(
                    content = c, loadingContent = false,
                    headers = s.headers.map { if (it.key == h.key) it.copy(seen = true) else it },
                )
            }
        }
    }

    fun closeMail() = _state.update { it.copy(openMail = null, content = null) }

    fun allowRemote() = _state.update { it.copy(remoteAllowed = true) }

    /** „Immer für diesen Absender“: vertrauter Absender (Sync-Bereich trusted wie Windows) */
    fun trustSender(address: String) {
        val a = address.trim().lowercase()
        if (a.isEmpty()) return
        putKept("trusted", a, org.json.JSONObject().put("deleted", false))
        allowRemote()
    }

    /** Bytes eines Anhangs bzw. eingebetteten Bildes (cid:) der offenen Mail */
    fun attachmentBytes(part: String): ByteArray? = openRaw?.let { MailClient.attachmentBytes(it, part) }

    fun inlineImage(cid: String): ByteArray? {
        val att = _state.value.content?.attachments?.firstOrNull { it.contentId.equals(cid, true) } ?: return null
        return attachmentBytes(att.part)
    }

    /** Anhang in den App-Cache schreiben, damit ihn eine andere App öffnen/teilen kann */
    fun attachmentFile(att: AttachmentInfo): java.io.File? {
        val bytes = attachmentBytes(att.part) ?: return null
        val dir = java.io.File(getApplication<Application>().cacheDir, "anhaenge").apply { mkdirs() }
        val safe = de.simplemail.tablet.logic.Security.cleanFileName(att.name)
        return java.io.File(dir, safe).apply { writeBytes(bytes) }
    }

    // ------------------------------------------------------------ Schreiben

    fun compose(mode: ComposeMode, accountId: String? = null) {
        val st = _state.value
        val h = st.openMail
        val c = st.content
        val accId = accountId ?: h?.accountId ?: (st.selection as? Selection.InFolder)?.folder?.accountId ?: st.accounts.firstOrNull()?.id ?: return
        val acc = accountOf(accId) ?: return
        val draft = if (mode == ComposeMode.NEW || h == null || c == null) Draft(accountId = acc.id, body = acc.signatureBlock())
        else Drafts.reply(mode, acc, h, c, ::attachmentBytes)
        _state.update { it.copy(draft = draft) }
    }

    fun updateDraft(d: Draft) = _state.update { it.copy(draft = d) }

    fun closeDraft() = _state.update { it.copy(draft = null, sending = false) }

    private fun draftsFolder(acc: Account): String =
        roleFolder(acc.id, FolderRole.DRAFTS)
            ?: runCatching { client(acc).folders().also { l -> _state.update { s -> s.copy(folders = s.folders + (acc.id to l)) } } }.getOrNull()
                ?.firstOrNull { it.role == FolderRole.DRAFTS }?.path
            ?: client(acc).createDrafts().also { refreshFolders(setOf(acc.id)) }

    /** „Als Entwurf speichern“ (wie Windows 3.2.44): im Entwürfe-Ordner ablegen, vorigen Stand löschen; close = danach schließen */
    fun saveDraft(close: Boolean) {
        val d = _state.value.draft ?: return
        if (_state.value.sending) return
        val acc = accountOf(d.accountId) ?: return
        _state.update { it.copy(sending = true) }
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val c = client(acc)
                    val ref = c.saveDraft(d, draftsFolder(acc))
                    val old = d.draftRef
                    if (old != null && old != ref) runCatching { accountOf(old.accountId)?.let { client(it).deleteDraft(old) } }
                        .onFailure { de.simplemail.tablet.data.DiagLog.add("Entwurf löschen", it) }
                    ref
                }
            }
            r.onSuccess { ref ->
                _state.update { it.copy(sending = false, draft = if (close) null else it.draft?.copy(draftRef = ref), info = "Als Entwurf gespeichert") }
                val sel = _state.value.selection
                if (sel is Selection.InFolder && sel.folder.accountId == ref.accountId && sel.folder.path == ref.folder) loadList(quiet = true)
            }.onFailure { e ->
                de.simplemail.tablet.data.DiagLog.add("Entwurf speichern ${acc.imapHost}", e)
                _state.update { it.copy(sending = false) }
                showError("Entwurf nicht gespeichert: " + message(e))
            }
        }
    }

    fun isDraftFolder(h: MailHeader) = _state.value.folders[h.accountId]?.firstOrNull { it.path == h.folder }?.role == FolderRole.DRAFTS

    /** „Erneut senden“ nur bei gesendeten bzw. eigenen Mails (wie canResend in Windows) */
    fun canResend(h: MailHeader): Boolean = !isDraftFolder(h) &&
        (_state.value.folders[h.accountId]?.firstOrNull { it.path == h.folder }?.role == FolderRole.SENT ||
            _state.value.accounts.any { it.email.equals(h.fromAddress, ignoreCase = true) })

    /** Entwurf aus dem Entwürfe-Ordner zum Weiterschreiben öffnen */
    fun openDraft(h: MailHeader) = reopen(h, asDraft = true)

    /** Eigene/gesendete Mail mit Empfängern, Betreff, Text und Anhängen neu öffnen */
    fun resend(h: MailHeader) = reopen(h, asDraft = false)

    private fun reopen(h: MailHeader, asDraft: Boolean) {
        if (_state.value.draft != null) { showError("Bitte zuerst die offene E-Mail senden, speichern oder verwerfen."); return }
        val acc = accountOf(h.accountId) ?: return
        viewModelScope.launch {
            val d = withContext(Dispatchers.IO) {
                try {
                    val raw = cache.body(h) ?: client(acc).raw(h)?.also { cache.saveBody(h, it) } ?: return@withContext null
                    val own = _state.value.accounts.firstOrNull { it.email.equals(h.fromAddress, ignoreCase = true) }
                    MailClient.draftFrom(raw, if (asDraft) acc.id else own?.id ?: acc.id,
                        if (asDraft) DraftRef(acc.id, h.folder, h.uid, h.messageId) else null)
                } catch (e: Exception) { showError(message(e)); null }
            }
            if (d != null) _state.update { it.copy(draft = d) }
        }
    }

    fun send() {
        val d = _state.value.draft ?: return
        if (_state.value.sending) return
        val acc = accountOf(d.accountId) ?: return
        _state.update { it.copy(sending = true) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val sent = _state.value.folders[acc.id]?.firstOrNull { it.role == FolderRole.SENT }?.path
                        ?: runCatching { client(acc).folders().firstOrNull { it.role == FolderRole.SENT }?.path }.getOrNull()
                    val note = client(acc).send(d, sent)
                    d.draftRef?.let { ref -> runCatching { accountOf(ref.accountId)?.let { client(it).deleteDraft(ref) } }
                        .onFailure { de.simplemail.tablet.data.DiagLog.add("Entwurf löschen", it) } }
                    Result.success(note)
                } catch (e: Exception) { Result.failure(e) }
            }
            result.onSuccess { note ->
                _state.update { it.copy(draft = null, sending = false, info = note ?: "Gesendet") }
                val sel = _state.value.selection
                if (sel is Selection.InFolder && (sel.folder.role == FolderRole.SENT || sel.folder.role == FolderRole.DRAFTS)) loadList(quiet = true)
            }.onFailure { e ->
                if (isNetwork(e) && e !is IllegalArgumentException) { queueOutbox(d); return@onFailure }
                _state.update { it.copy(sending = false) }
                showError("Nicht gesendet: " + (if (e is IllegalArgumentException) e.message else message(e)))
            }
        }
    }

    /** Ohne Verbindung: fertige Mail in den Postausgang, Versand folgt automatisch */
    private fun queueOutbox(d: Draft) {
        val acc = accountOf(d.accountId) ?: return
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val msg = MailClient.buildMessage(jakarta.mail.Session.getInstance(java.util.Properties()), acc, d)
                    val raw = java.io.ByteArrayOutputStream().also { msg.writeTo(it) }.toByteArray()
                    val ref = d.draftRef
                    outbox.add(de.simplemail.tablet.data.Outbox.Item("", acc.id, d.subject, d.to, System.currentTimeMillis(), "",
                        ref?.accountId.orEmpty(), ref?.folder.orEmpty(), ref?.uid ?: 0L, ref?.messageId.orEmpty()), raw)
                }
            }
            r.onSuccess {
                _state.update { it.copy(draft = null, sending = false, outbox = outbox.list(), offline = true,
                    info = "Keine Verbindung – im Postausgang. Wird automatisch gesendet.") }
            }.onFailure { e ->
                _state.update { it.copy(sending = false) }
                showError("Nicht gesendet: " + message(e))
            }
        }
    }

    /** Postausgang zustellen; hört beim ersten Verbindungsfehler auf */
    fun processOutbox() {
        if (outboxBusy) return
        outboxBusy = true
        viewModelScope.launch {
            var sentAny = 0
            withContext(Dispatchers.IO) {
                try {
                    for (item in outbox.list()) {
                        val acc = accountOf(item.accountId)
                        if (acc == null) { outbox.remove(item.id); continue }
                        if (!usable(acc)) continue
                        val raw = outbox.raw(item.id) ?: run { outbox.remove(item.id); null } ?: continue
                        try {
                            val sent = roleFolder(acc.id, FolderRole.SENT)
                            client(acc).sendRaw(raw, sent)
                            outbox.remove(item.id)
                            sentAny++
                            if (item.draftFolder.isNotEmpty()) runCatching {
                                accountOf(item.draftAccount)?.let { a -> client(a).deleteDraft(DraftRef(a.id, item.draftFolder, item.draftUid.takeIf { it > 0 }, item.draftMid)) }
                            }
                        } catch (e: Exception) {
                            de.simplemail.tablet.data.DiagLog.add("Postausgang ${acc.smtpHost}", e)
                            outbox.setError(item.id, message(e))
                            if (isNetwork(e)) break
                        }
                    }
                } finally { outboxBusy = false }
            }
            _state.update { it.copy(outbox = outbox.list(),
                info = if (sentAny > 0) (if (sentAny == 1) "E-Mail aus dem Postausgang gesendet" else "$sentAny E-Mails aus dem Postausgang gesendet") else it.info) }
            if (sentAny > 0) {
                val sel = _state.value.selection
                if (sel is Selection.InFolder && sel.folder.role == FolderRole.SENT) loadList(quiet = true)
            }
        }
    }

    fun showOutbox(show: Boolean) = _state.update { it.copy(showOutbox = show) }

    fun removeOutbox(id: String) {
        outbox.remove(id)
        _state.update { it.copy(outbox = outbox.list(), showOutbox = it.showOutbox && outbox.list().isNotEmpty()) }
    }

    fun dismissInfo() = _state.update { it.copy(info = null) }

    // ------------------------------------------------------------ Kontoeinstellungen

    /** Zahnrad am Konto: Einstellungen, Reiter Konten, dieses Konto gewählt */
    fun openSettings(accountId: String?) = openPrefs(if (accountId == null) null else "accounts", accountId)

    /** Einstellungen wie Windows öffnen/schließen (Reiter: accounts, snippets, rules, privacy, offline, about) */
    fun openPrefs(tab: String?, accountId: String? = null) = _state.update {
        it.copy(prefsTab = tab, prefsMsg = null, rulesReport = null,
            settingsFor = if (tab == null) null else accountId ?: it.settingsFor ?: it.accounts.firstOrNull()?.id)
    }

    /** Konto in der Reihenfolge nach oben (-1) oder unten (+1) – Seitenleiste und „Alle Posteingänge“ folgen */
    fun moveAccount(id: String, dir: Int) {
        val list = _state.value.accounts.map { it.email.lowercase() }.toMutableList()
        val i = list.indexOf(accountOf(id)?.email?.lowercase() ?: return)
        val j = i + dir
        if (i < 0 || j < 0 || j >= list.size) return
        list[i] = list[j].also { list[j] = list[i] }
        store.setOrder(list)
        _state.update { it.copy(accounts = store.load()) }
    }

    fun selectPrefsAccount(id: String?) = _state.update { it.copy(settingsFor = id, prefsMsg = null) }

    fun prefsMessage(msg: String?) = _state.update { it.copy(prefsMsg = msg) }

    /** Ein Sync-Bereich (snippets, rules, trusted, blocked, senderCats …) zum Anzeigen */
    fun section(name: String): org.json.JSONObject = syncState.section(name)

    /** Eintrag in einem Sync-Bereich speichern (updatedAt = jetzt) und abgleichen */
    fun putKept(section: String, key: String, value: org.json.JSONObject) {
        syncState.putEntry(section, key, value.put("updatedAt", System.currentTimeMillis()))
        loadKept()
        requestSync()
    }

    /** Löschmarkierung setzen (bleibt für den Abgleich erhalten) */
    fun removeKept(section: String, key: String) {
        val o = syncState.section(section).optJSONObject(key) ?: org.json.JSONObject()
        putKept(section, key, org.json.JSONObject(o.toString()).put("deleted", true))
    }

    private fun putLocal(key: String, v: Any) {
        val o = runCatching { org.json.JSONObject(localPrefs.readText()) }.getOrDefault(org.json.JSONObject())
        runCatching { localPrefs.writeText(o.put(key, v).toString()) }
    }

    fun setPortraitThree(on: Boolean) {
        putLocal("portraitThree", on)
        _state.update { it.copy(portraitThree = on) }
    }

    fun setBlockImages(on: Boolean) {
        putLocal("blockImages", on)
        _state.update { it.copy(blockImages = on) }
    }

    fun setSpamFilter(enabled: Boolean, level: String) {
        putLocal("spamFilter", org.json.JSONObject().put("enabled", enabled).put("level", level))
        _state.update { it.copy(spamEnabled = enabled, spamLevel = level) }
    }

    /** Wer nie aussortiert wird: eigene Konten, Kontakte, vertrauenswürdige (wie spamFilterOptions in Windows) */
    fun spamFilter(): de.simplemail.tablet.logic.RuleRunner.SpamFilter {
        val st = _state.value
        val known = st.contacts.flatMap { c -> c.emails.map { de.simplemail.tablet.logic.Smart.normAddr(it) } }.toSet() +
            st.trusted.map { de.simplemail.tablet.logic.Smart.normAddr(it) }
        return de.simplemail.tablet.logic.RuleRunner.SpamFilter(st.spamEnabled, st.spamLevel,
            st.accounts.map { de.simplemail.tablet.logic.Smart.normAddr(it.email) }.toSet(), known)
    }

    // ---- Spam, Sperren, Abmelden (wie Windows)

    /** Als Spam: Absender sperren (Adresse oder @domain) und in den Spam-Ordner */
    fun markSpam(list: List<MailHeader>, block: String?) {
        if (block != null) putKept("blocked", block.lowercase(), org.json.JSONObject().put("deleted", false))
        list.groupBy { it.accountId }.forEach { (id, l) ->
            val junk = roleFolder(id, FolderRole.JUNK)
            if (junk == null) { showError("Kein Spam-Ordner im Konto – „Verschieben“ benutzen."); return@forEach }
            _state.value.folders[id]?.firstOrNull { it.path == junk }?.let { moveTo(l, it) }
        }
        _state.update { it.copy(info = if (block != null) "$block gesperrt – künftige Mails landen im Spam." else "In den Spam-Ordner verschoben.") }
    }

    /** Kein Spam: Sperre aufheben, Absender vertrauen, zurück in den Posteingang */
    fun markNotSpam(list: List<MailHeader>) {
        for (h in list) {
            val a = h.fromAddress.lowercase()
            val d = "@" + a.substringAfter('@')
            val bl = syncState.section("blocked")
            for (k in listOf(a, d)) if (bl.optJSONObject(k)?.optBoolean("deleted") == false) removeKept("blocked", k)
            if (a.isNotEmpty() && a !in _state.value.trusted) putKept("trusted", a, org.json.JSONObject().put("deleted", false))
        }
        list.groupBy { it.accountId }.forEach { (id, l) ->
            _state.value.folders[id]?.firstOrNull { it.role == FolderRole.INBOX }?.let { moveTo(l, it) }
        }
        _state.update { it.copy(info = "In den Posteingang verschoben – Absender wird nicht mehr als Spam aussortiert.") }
    }

    /** „Kein Spam“ direkt in der Warnung einer Mail, die nicht im Spam-Ordner liegt (1.1.3) */
    fun markNotSpamHere(h: MailHeader) {
        val a = h.fromAddress.trim().lowercase()
        if (a.isEmpty()) return
        val d = "@" + a.substringAfter('@')
        val bl = syncState.section("blocked")
        for (k in listOf(a, d)) if (bl.optJSONObject(k)?.optBoolean("deleted") == false) removeKept("blocked", k)
        putKept("trusted", a, org.json.JSONObject().put("deleted", false))
        _state.update { it.copy(info = "Kein Spam – bei $a erscheint künftig nur noch ein Hinweis statt der Warnung.") }
    }

    /** „Wieder warnen“: Markierung „Kein Spam“ aufheben */
    fun warnAgain(h: MailHeader) {
        val a = h.fromAddress.trim().lowercase()
        if (a in _state.value.trusted) removeKept("trusted", a)
    }

    /** Abmelden wie mail:unsubscribe in Windows: One-Click per POST, sonst Abmelde-Mail, sonst Link im Browser */
    fun unsubscribe(h: MailHeader, u: de.simplemail.tablet.logic.Security.Unsubscribe, openUrl: (String) -> Unit) {
        viewModelScope.launch {
            val msg = withContext(Dispatchers.IO) {
                try {
                    when {
                        u.oneClick && u.url != null && u.url.startsWith("https://", true) -> {
                            val c = java.net.URL(u.url).openConnection() as javax.net.ssl.HttpsURLConnection
                            c.requestMethod = "POST"; c.doOutput = true; c.instanceFollowRedirects = false
                            c.connectTimeout = 15000; c.readTimeout = 15000
                            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                            c.setRequestProperty("User-Agent", "Mozilla/5.0")
                            c.outputStream.use { it.write("List-Unsubscribe=One-Click".toByteArray()) }
                            val code = c.responseCode; c.disconnect()
                            if (code in 200..399) "Abgemeldet." else "Abmelden fehlgeschlagen (HTTP $code)."
                        }
                        u.mailto != null -> {
                            val a = accountOf(h.accountId) ?: return@withContext "Konto fehlt."
                            val uri = android.net.Uri.parse(u.mailto)
                            val to = uri.schemeSpecificPart.substringBefore('?')
                            val q = { k: String -> Regex("(?:^|[?&])$k=([^&]*)", RegexOption.IGNORE_CASE).find(u.mailto)?.groupValues?.get(1)
                                ?.let { java.net.URLDecoder.decode(it, "UTF-8") } }
                            client(a).send(de.simplemail.tablet.model.Draft(accountId = a.id, to = to, subject = q("subject") ?: "unsubscribe", body = q("body") ?: "unsubscribe"), null)
                            "Abmelde-Mail an $to gesendet."
                        }
                        u.url != null && u.url.startsWith("https://", true) -> { withContext(Dispatchers.Main) { openUrl(u.url) }; "Abmeldeseite im Browser geöffnet." }
                        else -> "Kein gültiger Abmelde-Link vorhanden."
                    }
                } catch (e: Exception) { "Abmelden fehlgeschlagen: " + message(e) }
            }
            _state.update { it.copy(info = msg) }
        }
    }

    /** Einladung beantworten (wie calendar:respond in Windows): Mail mit METHOD:REPLY an den Organisator */
    fun respondInvite(h: MailHeader, ev: de.simplemail.tablet.logic.Ics.Event, partstat: String) {
        val org = ev.organizer
        if (org == null || org.email.isBlank()) { showError("Die Einladung enthält keinen Organisator."); return }
        if (partstat !in listOf("ACCEPTED", "TENTATIVE", "DECLINED")) return
        val acc = accountOf(h.accountId) ?: _state.value.accounts.firstOrNull() ?: return
        if (_state.value.inviteBusy) return
        _state.update { it.copy(inviteBusy = true) }
        viewModelScope.launch {
            val err = withContext(Dispatchers.IO) {
                try {
                    val mine = _state.value.accounts.map { it.email.lowercase() }
                    val att = ev.attendees.firstOrNull { it.email.lowercase() in mine }
                    val meEmail = att?.email ?: acc.email
                    val word = mapOf("ACCEPTED" to "Zugesagt", "TENTATIVE" to "Mit Vorbehalt", "DECLINED" to "Abgelehnt")[partstat]!!
                    val loc = java.util.Locale.GERMANY
                    val fmt = if (ev.allDay) java.text.DateFormat.getDateInstance(java.text.DateFormat.FULL, loc)
                        else java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.FULL, java.text.DateFormat.SHORT, loc)
                    val whenTxt = fmt.format(java.util.Date(ev.start ?: System.currentTimeMillis()))
                    val to = if (org.name.isNotEmpty()) "\"${org.name.replace("\"", "")}\" <${org.email}>" else org.email
                    val d = Draft(accountId = acc.id, to = to, subject = "$word: ${ev.summary}",
                        body = "${acc.name.ifBlank { meEmail }} hat die Einladung „${ev.summary}“ ($whenTxt) beantwortet: $word.",
                        icalEvent = de.simplemail.tablet.logic.Ics.buildReply(ev, meEmail, acc.name, partstat))
                    client(acc).send(d, null)
                    null
                } catch (e: Exception) { "Antwort nicht gesendet: " + message(e) }
            }
            if (err != null) showError(err)
            _state.update {
                if (err != null) it.copy(inviteBusy = false)
                else it.copy(inviteBusy = false, inviteAnswers = it.inviteAnswers + (h.key to partstat),
                    info = if (partstat == "DECLINED") "Absage gesendet" else "Antwort gesendet")
            }
        }
    }

    /** Online-Meeting/Termin planen (wie openEventDialog in Windows); prefill aus einer Mail */
    data class MeetingPrefill(val title: String = "", val to: String = "", val link: String = "", val provider: String = "", val notes: String = "",
                              val accountId: String? = null)

    fun openMeeting(p: MeetingPrefill?) = _state.update { it.copy(meetingDialog = p, meetingBusy = false, meetingError = null) }

    /** Aus der offenen Mail: Titel, gefundener Meeting-Link, Absender als Vorschlag */
    fun meetingFromMail() {
        val st = _state.value
        val h = st.openMail
        val c = st.content
        val m = c?.meeting
        openMeeting(MeetingPrefill(title = h?.subject.orEmpty(), link = m?.url.orEmpty(),
            provider = m?.provider?.takeIf { it in listOf("teams", "zoom", "meet", "webex", "jitsi") } ?: if (m != null) "other" else "",
            notes = if (h != null && c != null) "E-Mail von ${h.sender} <${h.fromAddress}>\n\n${c.text.trim().take(1200)}" else "",
            accountId = h?.accountId))
    }

    /**
     * Einladung senden (wie calendar:invite): Teilnehmer aus „An“, eigene Adressen raus, Jitsi-Link automatisch.
     * Ohne Teilnehmer nur in den Kalender (Google-Vorlage im Browser).
     */
    fun sendMeeting(accountId: String, to: String, summary: String, start: Long, end: Long, allDay: Boolean, location: String,
                    description: String, provider: String, link0: String, saveToCalendar: Boolean, openUrl: (String) -> Unit) {
        val acc = accountOf(accountId) ?: _state.value.accounts.firstOrNull() ?: return
        var link = if (provider == "none") "" else link0.trim()
        fun fail(msg: String) = _state.update { it.copy(meetingError = msg) }
        if (end <= start) return fail("Bitte Beginn und Dauer prüfen.")
        if (link.isNotEmpty() && !Regex("^https://\\S+$", RegexOption.IGNORE_CASE).matches(link)) return fail("Der Meeting-Link muss mit https:// beginnen.")
        if (provider == "jitsi" && link.isEmpty()) link = de.simplemail.tablet.logic.Ics.jitsiLink()
        if (provider != "none" && link.isEmpty()) return fail(if (provider == "meet") "Bitte den Meet-Link eintragen (meet.google.com → „Neue Videokonferenz“)." else "Bitte den Meeting-Link eintragen.")
        val mine = _state.value.accounts.map { it.email.lowercase() }.toSet()
        val seen = HashSet<String>()
        val attendees = runCatching { jakarta.mail.internet.InternetAddress.parse(to.replace(';', ','), false).toList() }.getOrElse { return fail("Teilnehmer: ungültige Adresse.") }
            .filter { it.address?.contains('@') == true }
            .map { de.simplemail.tablet.logic.Ics.Who(it.address.trim(), MailClient.fixUtf8(it.personal.orEmpty())) }
            .filter { val k = it.email.lowercase(); k !in mine && seen.add(k) }
        val ev = de.simplemail.tablet.logic.Ics.NewEvent("${java.util.UUID.randomUUID()}@simplemail", summary.trim().ifEmpty { "(ohne Titel)" },
            start, end, allDay, location.trim(), description.trim(), link)
        val organizer = de.simplemail.tablet.logic.Ics.Who(acc.email, acc.name)
        val calUrl = de.simplemail.tablet.logic.Ics.googleTemplateUrl(de.simplemail.tablet.logic.Ics.asEvent(ev, organizer))
        if (attendees.isEmpty()) {
            if (to.isNotBlank()) return fail("Bitte mindestens einen Teilnehmer angeben.")
            if (saveToCalendar) openUrl(calUrl)
            _state.update { it.copy(meetingDialog = null, info = if (saveToCalendar) "Google Kalender geöffnet" else null) }
            return
        }
        _state.update { it.copy(meetingBusy = true, meetingError = null) }
        viewModelScope.launch {
            val err = withContext(Dispatchers.IO) {
                try {
                    val loc = java.util.Locale.GERMANY
                    val whenTxt = (if (allDay) java.text.DateFormat.getDateInstance(java.text.DateFormat.FULL, loc)
                        else java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.FULL, java.text.DateFormat.SHORT, loc)).format(java.util.Date(start))
                    val until = if (allDay) "" else "–" + java.text.SimpleDateFormat("HH:mm", loc).format(java.util.Date(end)) + " Uhr"
                    val meet = if (link.isNotEmpty()) de.simplemail.tablet.logic.Ics.meetingFromUrl(link) ?: de.simplemail.tablet.logic.Ics.Meeting("other", "Online-Meeting", link) else null
                    val text = listOf("Einladung: ${ev.summary}", "", "Wann: $whenTxt$until",
                        if (ev.location.isNotEmpty()) "Wo: ${ev.location}" else "",
                        if (meet != null) "Online-Meeting (${meet.name}): $link" else "",
                        "Organisator: ${if (acc.name.isNotEmpty()) "${acc.name} <${acc.email}>" else acc.email}",
                        "Teilnehmer: ${attendees.joinToString(", ") { it.name.ifEmpty { it.email } }}",
                        if (ev.description.isNotEmpty()) "\n${ev.description}" else "",
                    ).filterIndexed { i, x -> x.isNotEmpty() || i == 1 }.joinToString("\n")
                    val d = Draft(accountId = acc.id, to = to, subject = "Einladung: ${ev.summary} – $whenTxt", body = text,
                        icalEvent = de.simplemail.tablet.logic.Ics.buildRequest(ev, organizer, attendees), icalMethod = "REQUEST")
                    val sent = roleFolder(acc.id, FolderRole.SENT)
                        ?: runCatching { client(acc).folders().firstOrNull { it.role == FolderRole.SENT }?.path }.getOrNull()
                    val note = client(acc).send(d, sent)
                    if (note != null) de.simplemail.tablet.data.DiagLog.add("Einladung", null, note)
                    null
                } catch (e: Exception) { if (e is IllegalArgumentException) e.message else "Einladung nicht gesendet: " + message(e) }
            }
            if (err != null) _state.update { it.copy(meetingBusy = false, meetingError = err) }
            else {
                if (saveToCalendar) openUrl(calUrl)
                _state.update { it.copy(meetingBusy = false, meetingDialog = null,
                    info = "Einladung an ${attendees.size} Teilnehmer gesendet" + if (saveToCalendar) " – Google Kalender geöffnet" else "") }
            }
        }
    }

    fun isJunkMail(h: MailHeader) = _state.value.folders[h.accountId]?.firstOrNull { it.path == h.folder }?.role == FolderRole.JUNK

    fun askRiskyAttachment(a: AttachmentInfo?) = _state.update { it.copy(riskyAttachment = a) }

    fun cacheSize(): Long = cache.sizeBytes()

    fun clearCache() {
        cache.clearAll()
        _state.update { it.copy(prefsMsg = "Zwischenspeicher geleert.") }
        loadList(quiet = true)
    }

    /**
     * Konto in den Einstellungen speichern. Ändern sich Server, Benutzername oder Passwort, wird die
     * Verbindung vorher geprüft (wie Windows accounts:save).
     */
    fun saveAccountFull(a: Account, password: String) {
        val old = accountOf(a.id) ?: return
        val conn = { x: Account -> listOf(x.username, x.imapHost, x.imapPort, x.imapSecurity, x.smtpHost, x.smtpPort, x.smtpSecurity, x.allowInvalidCerts) }
        if (conn(old) == conn(a) && password.isEmpty()) { saveAccountSettings(a); return }
        if (_state.value.prefsBusy) return
        _state.update { it.copy(prefsBusy = true, prefsMsg = null) }
        viewModelScope.launch {
            val pw = password.ifEmpty { store.password(a.id) }
            val err = if (pw.isEmpty()) "Bitte das Passwort eingeben." else withContext(Dispatchers.IO) {
                val test = MailClient(a, pw)
                try { test.check(); null } catch (e: Exception) { message(e) } finally { test.close() }
            }
            if (err != null) {
                de.simplemail.tablet.data.DiagLog.add("Konto prüfen", null, "${a.imapHost}: $err")
                _state.update { it.copy(prefsBusy = false, prefsMsg = err) }
                return@launch
            }
            val now = System.currentTimeMillis()
            store.save(a.copy(updatedAt = now, fromSync = false,
                sigUpdatedAt = if (old.signature != a.signature) now else old.sigUpdatedAt,
                colorUpdatedAt = if (old.color != a.color) now else old.colorUpdatedAt), password.ifEmpty { null })
            synchronized(clients) { clients.remove(a.id)?.closeAsync() }
            _state.update { it.copy(accounts = store.load(), prefsBusy = false, prefsMsg = "Gespeichert – Verbindung geprüft.") }
            refreshAll()
            startPush()
            requestSync()
        }
    }

    fun saveAccountSettings(a: Account) {
        val old = accountOf(a.id) ?: return
        val now = System.currentTimeMillis()
        val updated = a.copy(
            updatedAt = now,
            sigUpdatedAt = if (old.signature != a.signature) now else old.sigUpdatedAt,
            colorUpdatedAt = if (old.color != a.color) now else old.colorUpdatedAt,
        )
        store.save(updated, null)
        _state.update { it.copy(accounts = store.load(), prefsMsg = "Gespeichert.") }
        synchronized(clients) { clients.remove(a.id)?.closeAsync() }
        startPush()
        requestSync()
    }

    fun removeAccount(id: String) {
        accountOf(id)?.let { syncState.markDeleted(it.email) }
        store.remove(id)
        cache.clearAccount(id)
        outbox.removeAccount(id)
        synchronized(clients) { clients.remove(id)?.closeAsync() }
        val left = store.load()
        _state.update {
            it.copy(accounts = left, folders = it.folders - id, settingsFor = left.firstOrNull()?.id,
                prefsTab = if (left.isEmpty()) null else it.prefsTab, selection = Selection.AllInboxes,
                headers = it.headers.filter { h -> h.accountId != id }, openMail = null, content = null, accountDialog = left.isEmpty())
        }
        startPush()
        requestSync()
    }

    fun showAccountDialog(show: Boolean) = _state.update { it.copy(accountDialog = show, accountError = null) }

    fun setAccountError(msg: String?) = _state.update { it.copy(accountError = msg) }

    /** Anmelden im ViewModel, damit ein Drehen des Tablets die Prüfung nicht abbricht */
    fun submitAccount(draft: Account, password: String) {
        if (_state.value.accountBusy) return
        _state.update { it.copy(accountBusy = true, accountError = null) }
        viewModelScope.launch {
            val err = addAccount(draft, password)
            _state.update { it.copy(accountBusy = false, accountError = err) }
        }
    }

    fun dismissError() = _state.update { it.copy(error = null) }

    private fun showError(msg: String) {
        de.simplemail.tablet.data.DiagLog.add("Meldung", null, msg)
        _state.update { it.copy(error = msg) }
    }

    fun openLog(show: Boolean) = _state.update { it.copy(logDialog = show) }

    /** Konto prüfen und speichern; liefert Fehlermeldung oder null */
    suspend fun addAccount(draft: Account, password: String): String? {
        val acc = draft.copy(id = draft.id.ifBlank { UUID.randomUUID().toString() }, updatedAt = System.currentTimeMillis())
        val test = MailClient(acc, password)
        val err = withContext(Dispatchers.IO) {
            try { test.check(); null } catch (e: Exception) { message(e) } finally { test.close() }
        }
        if (err != null) return err
        store.save(acc, password)
        syncState.unmarkDeleted(acc.email)
        synchronized(clients) { clients.remove(acc.id)?.closeAsync() }
        _state.update { it.copy(accounts = store.load(), accountDialog = false) }
        refreshAll()
        startPush()
        requestSync()
        return null
    }

    // ------------------------------------------------------------ Abgleich mit Mac/Windows

    /** Kontakte, „Später“, Kategorien je Absender aus den Sync-Daten */
    private fun loadKept() {
        val contacts = de.simplemail.tablet.logic.Contacts.live(syncState.section("contacts"))
        val sc = syncState.section("senderCats")
        val cats = sc.keys().asSequence().mapNotNull { k -> sc.optJSONObject(k)?.takeIf { !it.optBoolean("deleted") }?.let { k to it.optString("category") } }.toMap()
        val known = (contacts.flatMap { c -> c.emails.map { de.simplemail.tablet.logic.Smart.normAddr(it) } } +
            _state.value.accounts.map { de.simplemail.tablet.logic.Smart.normAddr(it.email) }).filter { it.contains('@') }.toSet()
        val tr = syncState.section("trusted")
        val trusted = tr.keys().asSequence().filter { k -> tr.optJSONObject(k)?.optBoolean("deleted") == false }.toSet()
        MailClient.ownAddresses = _state.value.accounts.map { it.email }
        _state.update { it.copy(contacts = contacts, senderCats = cats, known = known, trusted = trusted, keptGen = it.keptGen + 1,
            snoozes = de.simplemail.tablet.logic.Snoozes.entries(syncState.section("snoozes"))) }
    }

    private fun loadSyncState() {
        loadKept()
        val err = syncState.lastError
        val last = syncState.lastSync
        _state.update {
            it.copy(
                syncEnabled = syncState.enabled, syncAccount = syncState.accountEmail, syncHasPass = syncState.passphrase().isNotEmpty(),
                pending = syncState.pending(),
                syncStatus = when {
                    !syncState.enabled -> "Aus"
                    err.isNotEmpty() -> err
                    last > 0 -> "Zuletzt abgeglichen: " + shortDate(last)
                    else -> "Noch nicht abgeglichen"
                },
            )
        }
    }

    fun openSyncDialog(show: Boolean) = _state.update { it.copy(syncDialog = show) }

    fun configureSync(enabled: Boolean, accountEmail: String, passphrase: String?) {
        syncState.configure(enabled, accountEmail)
        if (passphrase != null) syncState.setPassphrase(passphrase)
        loadSyncState()
        if (enabled) runSync(quiet = false)
    }

    /** Nach einer Änderung: 3 s warten (weitere Änderungen sammeln), dann abgleichen – wie scheduleSync in Windows */
    private fun requestSync(delayMs: Long = SYNC_DEBOUNCE_MS) {
        if (!syncState.enabled) return
        syncTimer?.cancel()
        // Wartezeit in echter Zeit (Default), Abgleich dann wieder im Haupt-Thread
        syncTimer = viewModelScope.launch(Dispatchers.Default) {
            kotlinx.coroutines.delay(delayMs)
            withContext(Dispatchers.Main) { runSync(quiet = true) }
        }
    }
    private var syncTimer: Job? = null
    /** Änderung während eines laufenden Abgleichs: danach gleich noch einmal (wie syncAgain in Windows) */
    @Volatile private var syncAgain = false

    /** App kommt in den Vordergrund (wie powerMonitor resume in Windows): abgleichen und Liste auffrischen */
    fun onForeground() {
        // Der Push-Dienst kann inzwischen im Hintergrund abgeglichen haben: Konten und Sync-Daten neu lesen
        val accounts = store.load()
        if (accounts != _state.value.accounts) {
            synchronized(clients) { clients.values.forEach { it.closeAsync() }; clients.clear() }
            _state.update { s -> s.copy(accounts = accounts, folders = s.folders.filterKeys { k -> accounts.any { it.id == k } }) }
            refreshAll()
        }
        loadSyncState()
        if (_state.value.accounts.isEmpty()) return
        if (_state.value.outbox.isNotEmpty()) processOutbox()
        requestSync(500)
        loadList(quiet = true)
    }

    fun runSync(quiet: Boolean = false) {
        if (syncJob?.isActive == true) { syncAgain = true; return }
        syncJob = viewModelScope.launch {
            _state.update { it.copy(syncBusy = true) }
            val r = withContext(Dispatchers.IO) { engine.syncNow() }
            loadSyncState()
            _state.update { it.copy(syncBusy = false) }
            if (r.accountsChanged) {
                val accounts = store.load()
                synchronized(clients) { clients.values.forEach { it.closeAsync() }; clients.clear() }
                _state.update { s -> s.copy(accounts = accounts, folders = s.folders.filterKeys { k -> accounts.any { it.id == k } }) }
                refreshAll()
                startPush()
            }
            if (!quiet) _state.update { it.copy(info = r.message) }
            if (syncAgain) { syncAgain = false; requestSync(500) }
        }
    }

    /** Geänderte Serverdaten vom anderen Gerät übernehmen oder ablehnen */
    fun resolvePending(email: String, accept: Boolean) {
        val p = syncState.pending().firstOrNull { it.email == email } ?: return
        val a = store.load().firstOrNull { it.email.equals(email, true) } ?: return
        val updated = if (accept) SyncDoc.acceptPending(a, p) else a.copy(updatedAt = System.currentTimeMillis())
        store.save(updated, null)
        syncState.setPending(syncState.pending().filter { it.email != email })
        synchronized(clients) { clients.remove(a.id)?.closeAsync() }
        _state.update { it.copy(accounts = store.load()) }
        loadSyncState()
        if (accept) { refreshAll(); startPush() }
        requestSync()
    }

    fun askPassword(accountId: String?) = _state.update { it.copy(passwordFor = accountId, passwordError = null) }

    /** Passwort für ein übernommenes Konto prüfen und speichern */
    fun setPassword(accountId: String, password: String) {
        val a = accountOf(accountId) ?: return
        _state.update { it.copy(passwordBusy = true, passwordError = null) }
        viewModelScope.launch {
            val test = MailClient(a, password)
            val err = withContext(Dispatchers.IO) { try { test.check(); null } catch (e: Exception) { message(e) } finally { test.close() } }
            if (err != null) { _state.update { it.copy(passwordBusy = false, passwordError = err) }; return@launch }
            store.save(a.copy(fromSync = false), password)
            synchronized(clients) { clients.remove(a.id)?.closeAsync() }
            _state.update { it.copy(accounts = store.load(), passwordBusy = false, passwordFor = null) }
            refreshAll()
            startPush()
        }
    }

    // ------------------------------------------------------------ Alltag: Smart Inbox, Aktionen, Später, Suche, Regeln

    private fun emailOf(accountId: String) = accountOf(accountId)?.email?.lowercase().orEmpty()

    private fun isInboxMail(h: MailHeader, st: UiState = _state.value) =
        h.folder == (st.folders[h.accountId]?.firstOrNull { it.role == FolderRole.INBOX }?.path ?: "INBOX")

    fun snoozeOf(h: MailHeader, st: UiState = _state.value): de.simplemail.tablet.logic.Snoozes.Entry? {
        if (!isInboxMail(h, st)) return null
        val email = emailOf(h.accountId)
        return st.snoozes.firstOrNull { de.simplemail.tablet.logic.Snoozes.matches(it, h, email) }
    }

    /** Zurückgestellt bis (in der Zukunft) oder null */
    fun snoozedUntil(h: MailHeader, st: UiState = _state.value, now: Long = System.currentTimeMillis()): Long? =
        snoozeOf(h, st)?.until?.takeIf { it > now }

    /** Kategorie mit Kontakten, eigenen Konten und selbst gewählter Kategorie je Absender */
    fun categoryOf(h: MailHeader, st: UiState = _state.value) =
        de.simplemail.tablet.logic.Smart.personalCategory(h.category, h.fromAddress, st.known, st.senderCats)

    /** Zeilen der Mailliste in Anzeigereihenfolge (Smart Inbox wie Windows 3.2.28: Gruppen oben, darunter Persönlich) */
    fun items(st: UiState): List<ListItem> {
        val now = System.currentTimeMillis()
        fun sortKey(h: MailHeader): Long {
            val e = snoozeOf(h, st)
            return if (e != null && e.until in 1..now) maxOf(e.until, h.date) else h.date
        }
        var list: List<MailHeader> = st.searchResults ?: when (st.selection) {
            Selection.Snoozed -> st.headers.filter { snoozedUntil(it, st, now) != null }
            Selection.ContactList -> emptyList()
            else -> st.headers.filter { snoozedUntil(it, st, now) == null }
        }
        val q = st.search.trim().lowercase()
        if (q.isNotEmpty() && st.searchResults == null) list = list.filter {
            it.subject.lowercase().contains(q) || it.fromName.lowercase().contains(q) || it.fromAddress.lowercase().contains(q)
        }
        list = list.sortedByDescending { sortKey(it) }
        if (st.selection != Selection.AllInboxes || st.searchResults != null || q.isNotEmpty()) return list.map { ListItem.Mail(it) }
        val out = mutableListOf<ListItem>()
        val byCat = list.groupBy { categoryOf(it, st) }
        for (cat in listOf(de.simplemail.tablet.logic.Smart.NOTIFICATION, de.simplemail.tablet.logic.Smart.NEWSLETTER)) {
            val l = byCat[cat].orEmpty()
            if (l.isEmpty()) continue
            val exp = cat in st.expanded
            out += ListItem.Group(cat, l.size, l.count { !it.seen }, exp)
            if (exp) out += l.map { ListItem.Mail(it) }
        }
        out += byCat[de.simplemail.tablet.logic.Smart.PERSONAL].orEmpty().map { ListItem.Mail(it) }
        return out
    }

    fun toggleGroup(cat: String) {
        val exp = _state.value.expanded.let { if (cat in it) it - cat else it + cat }
        _state.update { it.copy(expanded = exp) }
        runCatching {
            val o = runCatching { org.json.JSONObject(localPrefs.readText()) }.getOrDefault(org.json.JSONObject())
            localPrefs.writeText(o.put("expandedGroups", org.json.JSONArray(exp.toList())).toString())
        }
    }

    // ---- Mehrfachauswahl
    fun toggleSelect(h: MailHeader) = _state.update { s -> s.copy(selected = if (h.key in s.selected) s.selected - h.key else s.selected + h.key) }
    fun startSelect() = _state.update { it.copy(selectMode = true) }

    /** Alle sichtbaren Mails (auch in eingeklappten Gruppen nicht – nur was in der Liste steht) */
    fun selectAll() = _state.update { st -> st.copy(selectMode = true, selected = items(st).filterIsInstance<ListItem.Mail>().map { it.h.key }.toSet()) }

    fun clearSelection() = _state.update { it.copy(selected = emptySet(), selectMode = false) }
    private fun headerByKey(k: String): MailHeader? = _state.value.let { st -> (st.searchResults.orEmpty() + st.headers).firstOrNull { it.key == k } }
    fun selectedHeaders(): List<MailHeader> = _state.value.selected.mapNotNull { headerByKey(it) }
    fun headersFor(keys: Collection<String>): List<MailHeader> = keys.mapNotNull { headerByKey(it) }

    /** Lokal sofort ausblenden; die nächste Mail öffnen, wenn die offene betroffen ist (wie selectNext) */
    private fun removeLocal(list: List<MailHeader>) {
        val keys = list.map { it.key }.toSet()
        val now = System.currentTimeMillis()
        keys.forEach { removed[it] = now }
        runCatching { de.simplemail.tablet.push.Notifier.cancel(getApplication(), list) }
        val st = _state.value
        val open = st.openMail
        var next: MailHeader? = null
        if (open != null && open.key in keys) {
            val shown = items(st).filterIsInstance<ListItem.Mail>().map { it.h }
            val i = shown.indexOfFirst { it.key == open.key }
            next = shown.drop(i + 1).firstOrNull { it.key !in keys } ?: shown.take(maxOf(i, 0)).lastOrNull { it.key !in keys }
        }
        _state.update { s ->
            s.copy(headers = s.headers.filter { it.key !in keys }, searchResults = s.searchResults?.filter { it.key !in keys },
                selected = s.selected - keys, selectMode = s.selectMode && (s.selected - keys).isNotEmpty(), openMail = if (open != null && open.key in keys) null else s.openMail,
                content = if (open != null && open.key in keys) null else s.content)
        }
        if (next != null) open(next)
        // „Später“-Einträge gelöschter/verschobener Mails entfernen (wie removeLocal in Windows)
        var changed = false
        for (h in list) {
            val e = snoozeOf(h, st) ?: continue
            syncState.putEntry("snoozes", e.key, syncState.section("snoozes").getJSONObject(e.key).put("deleted", true).put("updatedAt", now))
            changed = true
        }
        if (changed) { loadKept(); requestSync() }
    }

    /** Serveraktion je Konto und Ordner; bei Fehler Liste neu laden */
    /** Server hat die Flag-Änderung übernommen: ab dem nächsten Abruf gilt wieder der Server-Stand */
    private fun markDone(list: List<MailHeader>) {
        val t = System.currentTimeMillis()
        for (h in list) pendingFlags.computeIfPresent(h.key) { _, p -> p.copy(done = t) }
    }

    /** Aktion ohne Verbindung (wie pendingOps in Windows 3.2.25): gespeichert, beim nächsten Abruf nachgeholt */
    private data class QOp(val acc: String, val folder: String, val uids: List<Long>, val kind: String, val at: Long)
    private val opsFile = java.io.File(dataDir, "pending-ops.json")
    @Volatile private var flushingOps = false

    private fun readOps(): List<QOp> = synchronized(opsFile) {
        runCatching {
            val a = org.json.JSONArray(opsFile.readText())
            (0 until a.length()).map { i -> a.getJSONObject(i).let { o ->
                val u = o.getJSONArray("uids")
                QOp(o.getString("acc"), o.getString("folder"), (0 until u.length()).map { u.getLong(it) }, o.getString("kind"), o.getLong("at"))
            } }
        }.getOrDefault(emptyList())
    }

    private fun writeOps(list: List<QOp>) = synchronized(opsFile) {
        val a = org.json.JSONArray()
        list.forEach { o -> a.put(org.json.JSONObject().put("acc", o.acc).put("folder", o.folder).put("uids", org.json.JSONArray(o.uids))
            .put("kind", o.kind).put("at", o.at)) }
        runCatching { opsFile.writeText(a.toString()) }
    }

    private fun queueOp(op: QOp) = synchronized(opsFile) { writeOps(readOps() + op) }

    /** Gespeicherte Aktion ausführen: seen, unseen, flag, unflag, delete, archive, move:<Ordner> */
    private fun runOp(c: MailClient, a: Account, folder: String, uids: List<Long>, kind: String) {
        when {
            kind == "seen" || kind == "unseen" -> c.setFlags(folder, uids, jakarta.mail.Flags.Flag.SEEN, kind == "seen")
            kind == "flag" || kind == "unflag" -> c.setFlags(folder, uids, jakarta.mail.Flags.Flag.FLAGGED, kind == "flag")
            kind == "delete" -> c.delete(folder, uids, roleFolder(a.id, FolderRole.TRASH))
            kind == "archive" -> c.move(folder, uids, roleFolder(a.id, FolderRole.ARCHIVE) ?: throw IllegalStateException("Kein Archivordner"))
            kind.startsWith("move:") -> c.move(folder, uids, kind.removePrefix("move:"))
        }
    }

    /** Warteschlange abarbeiten; hört beim ersten Verbindungsfehler auf; älter als 7 Tage oder Konto weg → verwerfen */
    private fun flushOps() {
        if (flushingOps || !opsFile.exists()) return
        flushingOps = true
        try {
            val batch = synchronized(opsFile) { readOps().also { writeOps(emptyList()) } }
            val left = mutableListOf<QOp>()
            var online = true
            val now = System.currentTimeMillis()
            for (op in batch) {
                val a = accountOf(op.acc)
                if (a == null || now - op.at > 7 * 86_400_000L) continue
                if (!online) { left += op; continue }
                try { runOp(client(a), a, op.folder, op.uids, op.kind) } catch (e: Exception) {
                    if (isNetwork(e)) { online = false; left += op } else de.simplemail.tablet.data.DiagLog.add("Nachholen ${op.kind}", e)
                }
            }
            synchronized(opsFile) { writeOps(left + readOps()) }
        } finally { flushingOps = false }
    }

    /** Wartende Aktionen auf eine frisch geladene Liste anwenden (gelöschte/verschobene ausblenden, Flags setzen) */
    private fun applyQueued(list: List<MailHeader>): List<MailHeader> {
        val ops = readOps()
        if (ops.isEmpty()) return list
        val byKey = HashMap<String, MutableList<String>>()
        for (o in ops) for (u in o.uids) byKey.getOrPut("${o.acc}|${o.folder}|$u") { mutableListOf() } += o.kind
        return list.mapNotNull { h ->
            var x = h
            for (k in byKey[h.key].orEmpty()) when {
                k == "seen" -> x = x.copy(seen = true)
                k == "unseen" -> x = x.copy(seen = false)
                k == "flag" -> x = x.copy(flagged = true)
                k == "unflag" -> x = x.copy(flagged = false)
                else -> return@mapNotNull null
            }
            x
        }
    }

    private fun serverOp(list: List<MailHeader>, what: String, kind: String? = null, op: (MailClient, Account, String, List<Long>) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            for ((k, l) in list.groupBy { it.accountId to it.folder }) {
                val a = accountOf(k.first) ?: continue
                try { op(client(a), a, k.second, l.map { it.uid }); markDone(l) } catch (e: Exception) {
                    de.simplemail.tablet.data.DiagLog.add("$what ${a.imapHost} ${k.second}", e)
                    if (kind != null && isNetwork(e)) {
                        // Ohne Verbindung: merken und später nachholen, lokale Änderung bleibt sichtbar
                        queueOp(QOp(a.id, k.second, l.map { it.uid }, kind, System.currentTimeMillis()))
                        _state.update { it.copy(offline = true) }
                        continue
                    }
                    l.forEach { pendingFlags.remove(it.key) }
                    showError("$what: " + message(e)); withContext(Dispatchers.Main) { loadList(quiet = true) }
                }
            }
            refreshFolders(list.map { it.accountId }.toSet())
        }
    }

    private fun roleFolder(accountId: String, role: FolderRole): String? = _state.value.folders[accountId].orEmpty().let { fs ->
        (fs.firstOrNull { it.role == role && it.specialUse && it.depth == 0 } ?: fs.firstOrNull { it.role == role && it.specialUse }
            ?: fs.firstOrNull { it.role == role && it.depth == 0 } ?: fs.firstOrNull { it.role == role })?.path
    }

    fun archive(list: List<MailHeader>) {
        if (list.isEmpty()) return
        val missing = list.filter { roleFolder(it.accountId, FolderRole.ARCHIVE) == null }
        if (missing.isNotEmpty()) { showError("Kein Archivordner gefunden (${missing.map { emailOf(it.accountId) }.distinct().joinToString()})."); return }
        val ok = list.filter { roleFolder(it.accountId, FolderRole.ARCHIVE) != it.folder }
        removeLocal(ok)
        serverOp(ok, "Archivieren", "archive") { c, a, f, uids -> c.move(f, uids, roleFolder(a.id, FolderRole.ARCHIVE)!!) }
        _state.update { it.copy(info = if (ok.size == 1) "Archiviert" else "${ok.size} E-Mails archiviert") }
    }

    fun delete(list: List<MailHeader>) {
        if (list.isEmpty()) return
        removeLocal(list)
        serverOp(list, "Löschen", "delete") { c, a, f, uids -> c.delete(f, uids, roleFolder(a.id, FolderRole.TRASH)) }
        _state.update { it.copy(info = if (list.size == 1) "Gelöscht" else "${list.size} E-Mails gelöscht") }
    }

    fun askMove(list: List<MailHeader>) = _state.update { it.copy(moveFor = list.ifEmpty { null }) }

    /** Verschieben – auch in ein anderes Konto (laden, dort ablegen, erst dann hier löschen; wie mail:moveAcross) */
    fun moveTo(list: List<MailHeader>, target: MailFolder) {
        val l = list.filter { !(it.accountId == target.accountId && it.folder == target.path) }
        _state.update { it.copy(moveFor = null) }
        if (l.isEmpty()) return
        removeLocal(l)
        val dst = accountOf(target.accountId) ?: return
        serverOp(l, "Verschieben", if (l.all { it.accountId == dst.id }) "move:${target.path}" else null) { c, a, f, uids ->
            if (a.id == dst.id) c.move(f, uids, target.path)
            else for (h in l.filter { it.accountId == a.id && it.folder == f }) {
                val raw = c.raw(h) ?: continue
                client(dst).append(target.path, raw, h.seen)
                c.delete(f, listOf(h.uid), null)
            }
        }
        _state.update { it.copy(info = "Verschoben nach „${target.name}“") }
    }

    fun askSnooze(list: List<MailHeader>) {
        val l = list.filter { isInboxMail(it) }
        if (l.isEmpty()) { showError("Zurückstellen ist nur im Posteingang möglich."); return }
        _state.update { it.copy(snoozeFor = l) }
    }

    fun snooze(list: List<MailHeader>, until: Long) {
        _state.update { it.copy(snoozeFor = null) }
        val now = System.currentTimeMillis()
        val l = list.filter { isInboxMail(it) }
        for (h in l) {
            val email = emailOf(h.accountId)
            snoozeOf(h)?.let { old -> syncState.putEntry("snoozes", old.key, syncState.section("snoozes").getJSONObject(old.key).put("deleted", true).put("updatedAt", now)) }
            syncState.putEntry("snoozes", de.simplemail.tablet.logic.Snoozes.keyFor(email, h), de.simplemail.tablet.logic.Snoozes.newEntry(email, h, until, now))
        }
        val open = _state.value.openMail
        loadKept()
        _state.update { it.copy(selected = it.selected - l.map { h -> h.key }.toSet(), selectMode = it.selectMode && (it.selected - l.map { h -> h.key }.toSet()).isNotEmpty(),
            openMail = if (open != null && l.any { it.key == open.key }) null else it.openMail,
            content = if (open != null && l.any { it.key == open.key }) null else it.content,
            info = "Erinnerung am " + java.text.SimpleDateFormat("EEEE, d. MMMM, HH:mm 'Uhr'", java.util.Locale.GERMANY).format(java.util.Date(until))) }
        requestSync()
    }

    fun unsnooze(list: List<MailHeader>) {
        val now = System.currentTimeMillis()
        for (h in list) snoozeOf(h)?.let { e -> syncState.putEntry("snoozes", e.key, syncState.section("snoozes").getJSONObject(e.key).put("deleted", true).put("updatedAt", now)) }
        loadKept()
        val keys = list.map { it.key }.toSet()
        _state.update {
            val close = it.selection == Selection.Snoozed && it.openMail?.key in keys
            it.copy(selected = emptySet(), selectMode = false, info = "Zurück im Posteingang", openMail = if (close) null else it.openMail, content = if (close) null else it.content)
        }
        requestSync()
    }

    fun closeSnooze() = _state.update { it.copy(snoozeFor = null) }

    private fun updateLocal(list: List<MailHeader>, f: (MailHeader) -> MailHeader) {
        val keys = list.map { it.key }.toSet()
        val now = System.currentTimeMillis()
        for (h in list) {
            val n = f(h)
            val old = pendingFlags[h.key]
            pendingFlags[h.key] = Pending(if (n.seen != h.seen) n.seen else old?.seen, if (n.flagged != h.flagged) n.flagged else old?.flagged, now)
        }
        val changed = list.map(f)
        runCatching { de.simplemail.tablet.push.Notifier.cancel(getApplication(), changed.filter { it.seen }) }
        viewModelScope.launch(Dispatchers.IO) { runCatching { cache.updateFlags(changed) } }
        _state.update { s ->
            s.copy(headers = s.headers.map { if (it.key in keys) f(it) else it }, searchResults = s.searchResults?.map { if (it.key in keys) f(it) else it },
                openMail = s.openMail?.let { if (it.key in keys) f(it) else it })
        }
    }

    fun setRead(list: List<MailHeader>, read: Boolean) {
        val l = list.filter { it.seen != read }
        if (l.isEmpty()) return
        updateLocal(l) { it.copy(seen = read) }
        serverOp(l, "Gelesen", if (read) "seen" else "unseen") { c, _, f, uids -> c.setFlags(f, uids, jakarta.mail.Flags.Flag.SEEN, read) }
        _state.update { it.copy(selected = emptySet(), selectMode = false) }
    }

    fun setFlagged(list: List<MailHeader>, on: Boolean) {
        val l = list.filter { it.flagged != on }
        if (l.isEmpty()) return
        updateLocal(l) { it.copy(flagged = on) }
        serverOp(l, "Markieren", if (on) "flag" else "unflag") { c, _, f, uids -> c.setFlags(f, uids, jakarta.mail.Flags.Flag.FLAGGED, on) }
        _state.update { it.copy(selected = emptySet(), selectMode = false) }
    }

    /** Absender immer in dieser Kategorie einsortieren (synchronisiert, wie setSenderCategory in Windows) */
    fun setSenderCategory(list: List<MailHeader>, cat: String) {
        val now = System.currentTimeMillis()
        val addrs = list.map { de.simplemail.tablet.logic.Smart.normAddr(it.fromAddress) }.filter { it.contains('@') }.distinct()
        for (a in addrs) syncState.putEntry("senderCats", a, org.json.JSONObject().put("category", cat).put("updatedAt", now).put("deleted", false))
        loadKept()
        val title = de.simplemail.tablet.logic.Smart.title(cat)
        _state.update { it.copy(selected = emptySet(), selectMode = false, info = if (addrs.size == 1) "${addrs[0]} landet jetzt immer in „$title“" else "${addrs.size} Absender landen jetzt immer in „$title“") }
        requestSync()
    }

    // ---- Suche
    fun setSearch(q: String) = _state.update { it.copy(search = q, searchResults = if (q.isBlank()) null else it.searchResults) }

    /** Auf dem Server suchen (Betreff, Absender, Text) – im gewählten Ordner bzw. in allen Posteingängen */
    fun searchServer() {
        val q = _state.value.search.trim()
        if (q.length < 2) return
        _state.update { it.copy(searching = true) }
        viewModelScope.launch {
            val sel = _state.value.selection
            val targets: List<Pair<Account, String>> = when (sel) {
                is Selection.InFolder -> listOfNotNull(accountOf(sel.folder.accountId)?.let { it to sel.folder.path })
                else -> _state.value.accounts.filter { usable(it) }.map { it to inboxPath(it.id) }
            }
            val res = withContext(Dispatchers.IO) {
                targets.map { (a, p) -> async { try { client(a).search(p, q) } catch (e: Exception) { showError(message(e)); emptyList() } } }.awaitAll().flatten()
            }
            _state.update { it.copy(searching = false, searchResults = res.sortedByDescending { h -> h.date }) }
        }
    }

    fun clearSearch() = _state.update { it.copy(search = "", searchResults = null) }

    // ---- Regeln
    fun openRules(show: Boolean) = openPrefs(if (show) "rules" else null)

    fun rulesList() = de.simplemail.tablet.logic.Rules.all(syncState.section("rules"))

    /** Regeln jetzt auf die letzten 2000 Mails der Posteingänge anwenden (ohne Weiterleiten, wie rules:run) */
    fun runRulesNow() {
        _state.update { it.copy(rulesBusy = true, rulesReport = null) }
        viewModelScope.launch {
            val report = withContext(Dispatchers.IO) {
                _state.value.accounts.filter { usable(it) }.mapNotNull { a ->
                    try {
                        val path = inboxPath(a.id)
                        val list = client(a).page(path, 2000).headers
                        val r = rules.apply(client(a), a, _state.value.folders[a.id].orEmpty(), path, list, syncState.section("rules"), syncState.section("blocked"))
                        "${a.email}: ${list.size} Mails geprüft, ${r.hits} passend, ${r.moved.size} verschoben" + (if (r.blocked > 0) ", ${r.blocked} gesperrt" else "")
                    } catch (e: Exception) { "${a.email}: ${message(e)}" }
                }.joinToString("\n")
            }
            _state.update { it.copy(rulesBusy = false, rulesReport = report.ifBlank { "Kein Konto verbunden." }) }
            loadList(quiet = true)
            refreshFolders(_state.value.accounts.map { it.id }.toSet())
        }
    }

    // ---- Erinnerungen
    private fun tickSnoozes() {
        val due = de.simplemail.tablet.logic.SnoozeTicker.due(syncState)
        if (due.isEmpty()) return
        val st = _state.value
        for (e in due) {
            runCatching { de.simplemail.tablet.push.Notifier.reminder(getApplication(), e.sender, e.subject) }
            // Wieder als ungelesen markieren, damit sie oben auffällt (wie Windows)
            st.headers.firstOrNull { de.simplemail.tablet.logic.Snoozes.matches(e, it, emailOf(it.accountId)) && isInboxMail(it, st) && it.seen }
                ?.let { setRead(listOf(it), false) }
        }
        loadKept()
        requestSync()
    }

    // ---- Kontakte und Adressvorschläge
    fun suggestions(field: String): List<de.simplemail.tablet.logic.Contacts.Suggestion> {
        val st = _state.value
        val pool = de.simplemail.tablet.logic.Contacts.pool(st.contacts, st.headers, st.accounts.map { it.email.lowercase() }.toSet())
        return de.simplemail.tablet.logic.Contacts.suggestions(field, pool)
    }

    fun openContact(id: String?) = _state.update { it.copy(openContact = id, contactPrefill = null) }

    /** Neuer Kontakt (optional vorausgefüllt, z. B. aus einer Mail) – gespeichert wird erst mit „Speichern“ */
    fun newContact(name: String = "", email: String = "") {
        _state.update { it.copy(selection = Selection.ContactList, openMail = null, content = null, openContact = NEW_CONTACT,
            contactPrefill = name to email, search = "", searchResults = null) }
    }

    /** Kontakt speichern wie Windows (Format { id, name, company, emails, phones, street, zip, city, country, notes }); unbekannte Felder bleiben */
    fun saveContact(id: String?, name: String, company: String, emails: List<String>, phones: List<String>,
                    street: String, zip: String, city: String, country: String, notes: String): String {
        val key = id?.takeIf { it != NEW_CONTACT } ?: java.util.UUID.randomUUID().toString()
        val base = syncState.section("contacts").optJSONObject(key)?.let { org.json.JSONObject(it.toString()) } ?: org.json.JSONObject().put("color", "")
        base.put("id", key).put("name", name.trim()).put("company", company.trim())
            .put("emails", org.json.JSONArray(emails.map { it.trim() }.filter { it.isNotEmpty() }))
            .put("phones", org.json.JSONArray(phones.map { it.trim() }.filter { it.isNotEmpty() }))
            .put("street", street.trim()).put("zip", zip.trim()).put("city", city.trim()).put("country", country.trim())
            .put("notes", notes.trim()).put("deleted", false)
        putKept("contacts", key, base)
        _state.update { it.copy(openContact = key, contactPrefill = null, info = "Kontakt gespeichert") }
        return key
    }

    fun deleteContact(id: String) {
        removeKept("contacts", id)
        _state.update { it.copy(openContact = null, info = "Kontakt gelöscht") }
    }

    fun isKnownSender(address: String) = _state.value.contacts.any { c -> c.emails.any { it.equals(address, ignoreCase = true) } }

    /** 1.1.4: geteilte Internetseite bzw. mailto-Link als neue Mail; false = nicht übernommen (kein Konto / Editor offen) */
    fun composeShared(p: de.simplemail.tablet.logic.WebShare.Shared): Boolean {
        val st = _state.value
        if (st.accounts.isEmpty()) { _state.update { it.copy(info = "Bitte zuerst ein Konto einrichten.") }; return false }
        if (st.draft != null) { _state.update { it.copy(info = "Bitte zuerst die offene E-Mail senden oder verwerfen.") }; return false }
        compose(ComposeMode.NEW)
        val d = _state.value.draft ?: return false
        val acc = accountOf(d.accountId)
        _state.update { it.copy(draft = d.copy(to = p.to.joinToString(", "), cc = p.cc.joinToString(", "), subject = p.subject,
            body = p.body + (acc?.signatureBlock() ?: ""))) }
        return true
    }

    fun composeTo(address: String) {
        compose(ComposeMode.NEW)
        _state.value.draft?.let { d -> _state.update { it.copy(draft = d.copy(to = address)) } }
    }

    // ---- Ziehen auf einen Ordner (Stift/Finger, lange drücken und ziehen)
    fun drop(keys: List<String>, target: MailFolder) {
        val list = headersFor(keys)
        if (list.isNotEmpty()) moveTo(list, target)
    }

    override fun onCleared() {
        synchronized(clients) { clients.values.forEach { it.closeAsync() }; clients.clear() }
    }

    companion object {
        var SYNC_INTERVAL_MS = 5 * 60 * 1000L
        var SYNC_DEBOUNCE_MS = 3000L
        var OUTBOX_INTERVAL_MS = 30_000L
        const val NEW_CONTACT = "__neu__"

        fun isNetwork(e: Throwable): Boolean = generateSequence(e) { it.cause }.any {
            it is java.net.UnknownHostException || it is java.net.ConnectException || it is java.net.SocketTimeoutException ||
                it is java.net.NoRouteToHostException
        }

        fun message(e: Throwable): String {
            val chain = generateSequence(e) { it.cause }.toList()
            val text = chain.joinToString(" ") { (it.message ?: "") + " " + it.javaClass.simpleName }.lowercase()
            return when {
                "authenticationfailed" in text || "authentication failed" in text || "invalid credentials" in text || "login failed" in text ->
                    "Anmeldung abgelehnt – E-Mail-Adresse oder Passwort prüfen (ggf. App-Passwort nötig)."
                "unknownhost" in text -> "Server nicht gefunden – Servername prüfen."
                "connectexception" in text || "connection refused" in text -> "Keine Verbindung zum Server – Port und Verschlüsselung prüfen."
                "timeout" in text || "timed out" in text -> "Server antwortet nicht – Internetverbindung prüfen."
                "ssl" in text || "certificate" in text -> "Sichere Verbindung fehlgeschlagen – Verschlüsselung prüfen."
                else -> chain.lastOrNull { !it.message.isNullOrBlank() }?.message ?: "Unbekannter Fehler"
            }
        }
    }
}
