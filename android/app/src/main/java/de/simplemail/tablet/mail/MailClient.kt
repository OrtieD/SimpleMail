package de.simplemail.tablet.mail

import de.simplemail.tablet.model.Account
import de.simplemail.tablet.model.FolderRole
import de.simplemail.tablet.model.MailContent
import de.simplemail.tablet.model.MailFolder
import de.simplemail.tablet.model.MailHeader
import de.simplemail.tablet.model.Security
import jakarta.mail.FetchProfile
import jakarta.mail.Flags
import jakarta.mail.Folder
import jakarta.mail.Message
import jakarta.mail.Multipart
import jakarta.mail.Part
import jakarta.mail.Session
import jakarta.mail.Store
import jakarta.mail.UIDFolder
import jakarta.mail.internet.InternetAddress
import jakarta.mail.internet.MimeBodyPart
import jakarta.mail.internet.MimeMessage
import jakarta.mail.internet.MimeMultipart
import jakarta.mail.internet.MimeUtility
import de.simplemail.tablet.model.Draft
import de.simplemail.tablet.model.DraftAttachment
import de.simplemail.tablet.model.DraftRef
import java.io.ByteArrayInputStream
import org.eclipse.angus.mail.imap.IMAPFolder
import java.util.Properties

/** IMAP/SMTP über Jakarta Mail (Angus). Eine Verbindung je Konto, Zugriffe nacheinander. */
class MailClient(private val account: Account, private val password: String) {
    private val lock = Any()
    private var store: Store? = null

    private fun props(): Properties = Properties().apply {
        val p = "mail.imap"
        put("$p.host", account.imapHost)
        put("$p.port", account.imapPort.toString())
        put("$p.connectiontimeout", "20000")
        put("$p.timeout", "60000")
        put("$p.ssl.enable", (account.imapSecurity == Security.SSL).toString())
        put("$p.ssl.checkserveridentity", (!account.allowInvalidCerts).toString())
        if (account.allowInvalidCerts) put("$p.ssl.trust", "*")
        if (account.imapSecurity == Security.STARTTLS) {
            put("$p.starttls.enable", "true"); put("$p.starttls.required", "true")
        }
        put("$p.partialfetch", "false")
        put("$p.peek", "true")
        // Kopfzeilen mit rohem UTF-8 (RFC 6532) richtig lesen statt als Latin-1
        put("mail.mime.allowutf8", "true")
        val s = "mail.smtp"
        put("$s.host", account.smtpHost)
        put("$s.port", account.smtpPort.toString())
        put("$s.auth", "true")
        put("$s.connectiontimeout", "20000")
        put("$s.timeout", "30000")
        put("$s.ssl.enable", (account.smtpSecurity == Security.SSL).toString())
        put("$s.ssl.checkserveridentity", (!account.allowInvalidCerts).toString())
        if (account.allowInvalidCerts) put("$s.ssl.trust", "*")
        if (account.smtpSecurity == Security.STARTTLS) {
            put("$s.starttls.enable", "true"); put("$s.starttls.required", "true")
        }
    }

    private val session: Session by lazy {
        // Unverschlüsselt nur zum lokalen Testserver (wie Windows: STARTTLS Pflicht außer Loopback)
        if ((account.imapSecurity == Security.NONE && !isLoopback(account.imapHost)) || (account.smtpSecurity == Security.NONE && !isLoopback(account.smtpHost))) {
            throw jakarta.mail.MessagingException(NO_PLAIN)
        }
        Session.getInstance(props())
    }

    private fun connected(): Store {
        val s = store
        if (s != null && s.isConnected) return s
        val n = session.getStore("imap")
        n.connect(account.imapHost, account.imapPort, account.username, password)
        store = n
        return n
    }

    fun close() = synchronized(lock) {
        runCatching { store?.close() }
        store = null
    }

    /** Anmeldung an IMAP und SMTP prüfen (beim Anlegen eines Kontos) */
    fun check() = synchronized(lock) {
        connected()
        val t = session.getTransport("smtp")
        try { t.connect(account.smtpHost, account.smtpPort, account.username, password) } finally { runCatching { t.close() } }
    }

    fun folders(): List<MailFolder> = synchronized(lock) {
        val s = connected()
        val all = s.defaultFolder.list("*")
        val out = all.mapNotNull { f ->
            val attrs = (f as? IMAPFolder)?.attributes?.map { it.lowercase() }.orEmpty()
            if (attrs.contains("\\nonexistent")) return@mapNotNull null
            if (f.name == SYNC_FOLDER) return@mapNotNull null
            val selectable = !attrs.contains("\\noselect") && (f.type and Folder.HOLDS_MESSAGES) != 0
            val sep = runCatching { f.separator }.getOrDefault('/')
            val depth = f.fullName.count { it == sep }
            val special = roleFromAttributes(attrs)
            val role = if (f.fullName.equals("INBOX", true)) FolderRole.INBOX else special ?: roleFromName(f.name)
            val unread = if (selectable) runCatching { f.unreadMessageCount }.getOrDefault(0) else 0
            MailFolder(account.id, f.fullName, displayName(f.name, role), depth, role, special != null, selectable, unread)
        }
        sortFolders(out)
    }

    data class FolderPage(val uidValidity: Long, val headers: List<MailHeader>)

    fun headers(path: String, limit: Int = 200): List<MailHeader> = page(path, limit).headers

    fun page(path: String, limit: Int = 200): FolderPage = synchronized(lock) {
        val f = connected().getFolder(path) as IMAPFolder
        f.open(Folder.READ_ONLY)
        try {
            val n = f.messageCount
            if (n == 0) return FolderPage(f.uidValidity, emptyList())
            val msgs = f.getMessages(maxOf(1, n - limit + 1), n)
            try {
                f.fetch(msgs, listProfile())
            } catch (e: jakarta.mail.MessagingException) {
                // Ausweichweg: manche Server mögen die Kopfzeilen-Abfrage nicht – dann nur Umschlag (ohne Smart-Inbox-Kopfzeilen)
                de.simplemail.tablet.data.DiagLog.add("page($path) mit Kopfzeilen", e)
                if (!f.isOpen) f.open(Folder.READ_ONLY)
                f.fetch(msgs, FetchProfile().apply { add(FetchProfile.Item.ENVELOPE); add(FetchProfile.Item.FLAGS); add(UIDFolder.FetchProfileItem.UID) })
            }
            val list = msgs.mapNotNull { m -> runCatching { header(f, path, m) }.onFailure { de.simplemail.tablet.data.DiagLog.add("header($path)", it) }.getOrNull() }
            de.simplemail.tablet.data.DiagLog.add("page", null, "${account.imapHost} $path: $n Mails im Ordner, ${list.size} geladen")
            FolderPage(f.uidValidity, list.sortedByDescending { it.date })
        } finally {
            runCatching { f.close(false) }
        }
    }

    /** Mailtext holen und als gelesen markieren (wie überall) */
    fun content(h: MailHeader): MailContent? {
        val raw = raw(h) ?: return null
        if (!h.seen) setSeen(h, true)
        return contentOf(h.copy(seen = true), raw)
    }

    /** Ganze Mail als Rohdaten (BODY.PEEK, ändert nichts am Server) */
    fun raw(h: MailHeader): ByteArray? = synchronized(lock) {
        val f = connected().getFolder(h.folder) as IMAPFolder
        f.open(Folder.READ_ONLY)
        try {
            val m = f.getMessageByUID(h.uid) ?: return null
            val out = java.io.ByteArrayOutputStream()
            m.writeTo(out)
            out.toByteArray()
        } finally {
            runCatching { f.close(false) }
        }
    }

    fun setSeen(h: MailHeader, seen: Boolean) = synchronized(lock) {
        val f = connected().getFolder(h.folder) as IMAPFolder
        f.open(Folder.READ_WRITE)
        try {
            f.getMessageByUID(h.uid)?.setFlag(Flags.Flag.SEEN, seen)
        } finally {
            runCatching { f.close(false) }
        }
    }

    private fun <T> withOpen(path: String, mode: Int, block: (IMAPFolder) -> T): T = synchronized(lock) {
        val f = connected().getFolder(path) as IMAPFolder
        f.open(mode)
        try { block(f) } finally { runCatching { f.close(false) } }
    }

    private fun byUids(f: IMAPFolder, uids: List<Long>): Array<Message> = f.getMessagesByUID(uids.toLongArray()).filterNotNull().toTypedArray()

    fun setFlags(path: String, uids: List<Long>, flag: Flags.Flag, on: Boolean) {
        if (uids.isEmpty()) return
        withOpen(path, Folder.READ_WRITE) { f -> f.setFlags(byUids(f, uids), Flags(flag), on) }
    }

    /** Spam-Ordner anlegen, wenn das Konto keinen hat (wie ensureJunk in Windows); liefert den Pfad */
    fun createJunk(): String = synchronized(lock) {
        val s = connected()
        val sep = runCatching { s.defaultFolder.separator }.getOrDefault('/')
        var last: Exception? = null
        for (p in listOf("Spam", "INBOX${sep}Spam")) {
            try {
                val f = s.getFolder(p)
                if (!f.exists()) f.create(Folder.HOLDS_MESSAGES)
                runCatching { f.isSubscribed = true }
                return p
            } catch (e: Exception) { last = e }
        }
        throw last ?: IllegalStateException("Spam-Ordner konnte nicht angelegt werden")
    }

    /** Entwürfe-Ordner anlegen, wenn das Konto keinen hat (wie draftsFolder in Windows) */
    fun createDrafts(): String = synchronized(lock) {
        val s = connected()
        val f = s.getFolder("Drafts")
        if (!f.exists()) f.create(Folder.HOLDS_MESSAGES)
        runCatching { f.isSubscribed = true }
        "Drafts"
    }

    /** Entwurf als Mail (Flags \\Draft, \\Seen) im Entwürfe-Ordner ablegen; liefert die Fundstelle */
    fun saveDraft(d: Draft, folder: String): DraftRef {
        val msg = buildMessage(session, account, d)
        val mid = msg.messageID.orEmpty()
        val uid = synchronized(lock) {
            val f = connected().getFolder(folder) as IMAPFolder
            msg.setFlags(Flags().apply { add(Flags.Flag.DRAFT); add(Flags.Flag.SEEN) }, true)
            val r = runCatching { f.appendUIDMessages(arrayOf(msg)) }.getOrNull()?.firstOrNull()?.uid
            if (r != null && r > 0) r else {
                if (r == null) runCatching { f.appendMessages(arrayOf(msg)) }.getOrElse { throw it }
                // Server ohne UIDPLUS: per Message-ID suchen
                f.open(Folder.READ_ONLY)
                try {
                    f.search(jakarta.mail.search.MessageIDTerm(mid)).lastOrNull()?.let { f.getUID(it) }
                } finally { runCatching { f.close(false) } }
            }
        }
        return DraftRef(account.id, folder, uid, mid)
    }

    fun deleteDraft(ref: DraftRef) {
        withOpen(ref.folder, Folder.READ_WRITE) { f ->
            val msgs = if (ref.uid != null) byUids(f, listOf(ref.uid)) else f.search(jakarta.mail.search.MessageIDTerm(ref.messageId))
            if (msgs.isEmpty()) return@withOpen
            f.setFlags(msgs, Flags(Flags.Flag.DELETED), true)
            f.expunge(msgs)
        }
    }

    /** In einen anderen Ordner desselben Kontos verschieben (MOVE, sonst Kopieren + Löschen) */
    fun move(path: String, uids: List<Long>, target: String) {
        if (uids.isEmpty() || target == path) return
        withOpen(path, Folder.READ_WRITE) { f ->
            val msgs = byUids(f, uids)
            if (msgs.isEmpty()) return@withOpen
            val dest = connected().getFolder(target)
            if (!dest.exists()) throw IllegalStateException("Ordner „$target“ gibt es in diesem Konto nicht.")
            try { f.moveMessages(msgs, dest) } catch (e: jakarta.mail.MessagingException) {
                f.copyMessages(msgs, dest)
                f.setFlags(msgs, Flags(Flags.Flag.DELETED), true)
                f.expunge(msgs)
            }
        }
    }

    /** Löschen wie Windows: in den Papierkorb, im Papierkorb endgültig */
    fun delete(path: String, uids: List<Long>, trash: String?) {
        if (uids.isEmpty()) return
        if (trash != null && trash != path) return move(path, uids, trash)
        withOpen(path, Folder.READ_WRITE) { f ->
            val msgs = byUids(f, uids)
            f.setFlags(msgs, Flags(Flags.Flag.DELETED), true)
            f.expunge(msgs)
        }
    }

    /** Server-Suche in Betreff, Absender und Text (wie mail:search in Windows), höchstens 150 Treffer */
    fun search(path: String, query: String): List<MailHeader> = withOpen(path, Folder.READ_ONLY) { f ->
        val term = jakarta.mail.search.OrTerm(arrayOf(
            jakarta.mail.search.SubjectTerm(query), jakarta.mail.search.FromStringTerm(query), jakarta.mail.search.BodyTerm(query),
        ))
        val found = f.search(term)
        val pick = found.sortedBy { it.messageNumber }.takeLast(150).toTypedArray()
        if (pick.isEmpty()) return@withOpen emptyList()
        f.fetch(pick, listProfile())
        pick.map { header(f, path, it) }.sortedByDescending { it.date }
    }

    /** Rohe Mail in einen Ordner legen (Verschieben in ein anderes Konto) */
    fun append(path: String, raw: ByteArray, seen: Boolean) = synchronized(lock) {
        val m = MimeMessage(plainSession, ByteArrayInputStream(raw))
        if (seen) m.setFlag(Flags.Flag.SEEN, true)
        (connected().getFolder(path) as IMAPFolder).appendMessages(arrayOf(m))
    }

    /** UIDVALIDITY eines Ordners (für „nur neue Mails“ bei Regeln) */
    fun uidValidity(path: String): Long = withOpen(path, Folder.READ_ONLY) { it.uidValidity }

    /** Mail senden; danach Kopie in „Gesendet“ (außer Google legt sie selbst ab). Liefert einen Hinweis bei Problemen. */
    fun send(draft: Draft, sentFolder: String?): String? = sendMessage(buildMessage(session, account, draft), sentFolder)

    /** Fertige Mail aus dem Postausgang zustellen (Datum auf jetzt wie withCurrentDate in Windows) */
    fun sendRaw(raw: ByteArray, sentFolder: String?): String? {
        val msg = object : MimeMessage(session, ByteArrayInputStream(raw)) {
            // Message-ID behalten (sonst erzeugt saveChanges eine neue)
            override fun updateMessageID() { if (getHeader("Message-ID") == null) super.updateMessageID() }
        }
        msg.sentDate = java.util.Date()
        msg.saveChanges()
        return sendMessage(msg, sentFolder)
    }

    private fun sendMessage(msg: MimeMessage, sentFolder: String?): String? {
        if (msg.allRecipients.isNullOrEmpty()) throw IllegalArgumentException("Kein gültiger Empfänger angegeben.")
        synchronized(lock) {
            val t = session.getTransport("smtp")
            try {
                t.connect(account.smtpHost, account.smtpPort, account.username, password)
                t.sendMessage(msg, msg.allRecipients)
            } finally { runCatching { t.close() } }
        }
        if (isGoogleSmtp(account.smtpHost)) return null
        if (sentFolder == null) return "Gesendet, aber kein Gesendet-Ordner gefunden – keine Kopie abgelegt."
        return try {
            synchronized(lock) {
                val f = connected().getFolder(sentFolder)
                msg.setFlag(Flags.Flag.SEEN, true)
                f.appendMessages(arrayOf(msg))
            }
            null
        } catch (e: Exception) {
            "Gesendet, aber nicht in „Gesendet“ abgelegt: ${e.message}"
        }
    }

    /**
     * Wartet per IMAP IDLE auf neue Mails im Ordner, bis running() false wird.
     * Ruft onNew mit den neuen Kopfzeilen auf. Alle 9 Minuten wird IDLE erneuert (Server trennen nach ~29 min).
     */
    fun watch(path: String, running: () -> Boolean, onNew: (List<MailHeader>) -> Unit) {
        val f = synchronized(lock) { connected().getFolder(path) as IMAPFolder }
        f.open(Folder.READ_ONLY)
        f.addMessageCountListener(object : jakarta.mail.event.MessageCountAdapter() {
            override fun messagesAdded(e: jakarta.mail.event.MessageCountEvent) {
                val msgs = e.messages
                val fp = listProfile()
                runCatching { f.fetch(msgs, fp) }
                onNew(msgs.map { header(f, path, it) })
            }
        })
        val keepAlive = java.util.Timer(true)
        keepAlive.schedule(object : java.util.TimerTask() {
            override fun run() { runCatching { f.messageCount } }
        }, IDLE_RENEW_MS, IDLE_RENEW_MS)
        try {
            while (running() && f.isOpen) f.idle(false)
        } finally {
            keepAlive.cancel()
            runCatching { f.close(false) }
        }
    }

    // ------------------------------------------------------------ Sync-Postfach (wie Windows syncFolderPath/pullDoc/pushDoc)

    /** Ordner „SimpleMail-Sync“ suchen oder anlegen (notfalls unter INBOX) */
    fun syncFolderPath(): String = synchronized(lock) {
        val s = connected()
        val all = s.defaultFolder.list("*")
        all.firstOrNull { it.name == SYNC_FOLDER }?.let { return it.fullName }
        val inbox = all.firstOrNull { it.fullName.equals("INBOX", true) }
        val candidates = mutableListOf(SYNC_FOLDER)
        runCatching { inbox?.separator }.getOrNull()?.let { candidates += "INBOX$it$SYNC_FOLDER" }
        var last: Exception? = null
        for (p in candidates) {
            try {
                val f = s.getFolder(p)
                if (f.exists() || f.create(Folder.HOLDS_MESSAGES)) return p
            } catch (e: Exception) { last = e }
        }
        throw IllegalStateException("Sync-Ordner konnte nicht angelegt werden: ${last?.message ?: ""}")
    }

    /**
     * Neuestes Sync-Dokument (Anhang simplemail-sync.json) aus den letzten 10 Mails.
     * Sicherheit wie Windows: nur Mails ohne „Received:“ (nie per SMTP zugestellt) und von der eigenen Adresse.
     */
    fun pullSyncJson(folder: String): String? = synchronized(lock) {
        val f = connected().getFolder(folder) as IMAPFolder
        f.open(Folder.READ_ONLY)
        try {
            val n = f.messageCount
            if (n == 0) return null
            val own = account.email.lowercase()
            for (m in f.getMessages(maxOf(1, n - 9), n).reversed()) {
                val raw = java.io.ByteArrayOutputStream().also { m.writeTo(it) }.toByteArray()
                val mm = MimeMessage(plainSession, ByteArrayInputStream(raw))
                val from = (mm.from?.firstOrNull() as? InternetAddress)?.address?.lowercase().orEmpty()
                if (mm.getHeader("Received") != null || from != own) continue
                val parsed = MimeParser.parse(mm)
                val att = parsed.attachments.firstOrNull { it.name.lowercase().endsWith("simplemail-sync.json") } ?: continue
                val bytes = MimeParser.partBytes(mm, att.part) ?: continue
                return String(bytes, Charsets.UTF_8)
            }
            null
        } finally { runCatching { f.close(false) } }
    }

    /** Neuen Stand ablegen und ältere Stände entfernen */
    fun pushSyncJson(folder: String, json: String) = synchronized(lock) {
        val msg = MimeMessage(session)
        msg.setFrom(InternetAddress(account.email))
        msg.setRecipient(Message.RecipientType.TO, InternetAddress(account.email))
        msg.setSubject(SYNC_SUBJECT, "UTF-8")
        msg.sentDate = java.util.Date()
        val mp = MimeMultipart("mixed")
        mp.addBodyPart(MimeBodyPart().apply {
            setText("Diese Nachricht enthält die Einstellungen von SimpleMail (Konten ohne Passwörter, Signaturen, Textbausteine, Erinnerungen).\nBitte nicht löschen – sie wird automatisch aktualisiert.", "UTF-8")
        })
        mp.addBodyPart(MimeBodyPart().apply {
            dataHandler = jakarta.activation.DataHandler(jakarta.mail.util.ByteArrayDataSource(json.toByteArray(Charsets.UTF_8), "application/json"))
            fileName = "simplemail-sync.json"
            disposition = Part.ATTACHMENT
        })
        msg.setContent(mp)
        msg.setFlag(Flags.Flag.SEEN, true)
        msg.saveChanges()
        val f = connected().getFolder(folder) as IMAPFolder
        f.appendMessages(arrayOf(msg))
        f.open(Folder.READ_WRITE)
        try {
            val msgs = f.messages
            if (msgs.size > 1) {
                val uids = msgs.map { f.getUID(it) }
                val max = uids.max()
                msgs.filter { f.getUID(it) != max }.forEach { it.setFlag(Flags.Flag.DELETED, true) }
                f.expunge()
            }
        } finally { runCatching { f.close(false) } }
    }

    /** Beendet ein laufendes watch() sofort (Verbindung schließen) */
    /** Push beenden: Verbindung im Hintergrund trennen (nie im Vordergrund – sonst „App reagiert nicht“) */
    fun stopWatch() = closeAsync()

    /** Trennen in einem eigenen Thread: close() wartet auf laufende Abrufe und das LOGOUT beim Server */
    fun closeAsync() { Thread({ close() }, "imap-close").apply { isDaemon = true }.start() }

    /** Umschlag, Flags, UID und die Kopfzeilen für Smart Inbox und Regeln (wie FETCH_QUERY in Windows) */
    private fun listProfile() = FetchProfile().apply {
        add(FetchProfile.Item.ENVELOPE); add(FetchProfile.Item.FLAGS); add(UIDFolder.FetchProfileItem.UID)
        de.simplemail.tablet.logic.Smart.HEADERS.forEach { add(it) }
    }

    private fun header(f: IMAPFolder, path: String, m: Message): MailHeader {
        val from = m.from?.firstOrNull() as? InternetAddress
        val hv = { name: String -> runCatching { m.getHeader(name)?.firstOrNull() }.getOrNull() }
        val subject = fixUtf8(m.subject.orEmpty())
        val to = fmtList(runCatching { m.getRecipients(Message.RecipientType.TO) }.getOrNull())
        val cc = fmtList(runCatching { m.getRecipients(Message.RecipientType.CC) }.getOrNull())
        val recipients = (listOf(to, cc) + de.simplemail.tablet.logic.Smart.RECIPIENT_HEADERS.map { hv(it).orEmpty() })
            .filter { it.isNotBlank() }.joinToString(" ")
        return MailHeader(
            accountId = account.id, folder = path, uid = f.getUID(m),
            subject = subject.ifBlank { "(kein Betreff)" },
            fromName = fixUtf8(from?.personal.orEmpty()), fromAddress = from?.address.orEmpty(),
            date = (m.sentDate ?: m.receivedDate)?.time ?: 0L,
            seen = m.isSet(Flags.Flag.SEEN), flagged = m.isSet(Flags.Flag.FLAGGED),
            messageId = runCatching { (m as? MimeMessage)?.messageID }.getOrNull().orEmpty(),
            category = de.simplemail.tablet.logic.Smart.categorize(hv, from?.address.orEmpty(), subject),
            to = fixUtf8(to), recipients = fixUtf8(recipients),
            spamScore = de.simplemail.tablet.logic.Security.spamScore(fixUtf8(from?.personal.orEmpty()), from?.address.orEmpty(), subject) { hv(it) }.score,
            authFailed = de.simplemail.tablet.logic.Security.authFailed(hv("authentication-results")),
        )
    }

    companion object {
        const val SYNC_FOLDER = "SimpleMail-Sync"
        const val NO_PLAIN = "Unverschlüsselte Verbindungen sind nur für einen Testserver auf diesem Gerät erlaubt – bitte SSL/TLS oder STARTTLS wählen."
        fun isLoopback(host: String) = host.trim().lowercase().let { it == "localhost" || it == "::1" || it == "[::1]" || it.startsWith("127.") }
        const val SYNC_SUBJECT = "SimpleMail Sync – bitte nicht löschen"
        var IDLE_RENEW_MS = 9 * 60 * 1000L
        val USER_AGENT = "SimpleMail/${de.simplemail.tablet.BuildConfig.VERSION_NAME} (Android)"
        private val plainSession: Session by lazy { Session.getInstance(Properties().apply { put("mail.mime.allowutf8", "true") }) }

        /** Rohes UTF-8 in Kopfzeilen, das als Latin-1 gelesen wurde („MÃ¤rz“), zurückwandeln */
        fun fixUtf8(s: String): String {
            if (s.none { it.code in 0xC2..0xF4 }) return s
            if (s.any { it.code > 0xFF }) return s
            return try {
                java.nio.charset.StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    .decode(java.nio.ByteBuffer.wrap(s.toByteArray(Charsets.ISO_8859_1))).toString()
            } catch (e: java.nio.charset.CharacterCodingException) { s }
        }

        fun isGoogleSmtp(host: String) = host.lowercase().let { it.endsWith("gmail.com") || it.endsWith("googlemail.com") }

        fun addresses(a: Array<jakarta.mail.Address>?): List<String> =
            a.orEmpty().mapNotNull { (it as? InternetAddress)?.address?.lowercase() }

        /** Mail aus Rohdaten (Server oder Cache) lesen */
        /** Eigene Adressen (keine Marken-Warnung für eigene Mails) – setzt die App */
        @Volatile var ownAddresses: List<String> = emptyList()

        fun contentOf(h: MailHeader, raw: ByteArray): MailContent {
            val m = MimeMessage(plainSession, ByteArrayInputStream(raw))
            val parsed = MimeParser.parse(m)
            return MailContent(
                header = h,
                to = addressList(m.getRecipients(Message.RecipientType.TO)),
                cc = addressList(m.getRecipients(Message.RecipientType.CC)),
                text = parsed.text, html = parsed.html, attachments = parsed.attachments,
                toAddresses = addresses(m.getRecipients(Message.RecipientType.TO)),
                ccAddresses = addresses(m.getRecipients(Message.RecipientType.CC)),
                replyTo = (m.replyTo?.firstOrNull() as? InternetAddress)?.address.orEmpty(),
                references = runCatching { m.getHeader("References", " ") }.getOrNull().orEmpty(),
            ).let { c ->
                val hv = { n: String -> runCatching { m.getHeader(n)?.firstOrNull() }.getOrNull() }
                val from = m.from?.firstOrNull() as? InternetAddress
                val an = de.simplemail.tablet.logic.Security.analyze(fixUtf8(from?.personal.orEmpty()), from?.address.orEmpty(), parsed.html,
                    hv("Authentication-Results"), hv("List-Unsubscribe"), hv("List-Unsubscribe-Post"), ownAddresses)
                val cal = parsed.attachments.firstOrNull {
                    it.mime == "text/calendar" || it.mime == "application/ics" || it.name.lowercase().endsWith(".ics")
                }
                val invite = cal?.let { a ->
                    runCatching { MimeParser.partBytes(m, a.part)?.toString(Charsets.UTF_8) }.getOrNull()
                        ?.let { de.simplemail.tablet.logic.Ics.invite(it) }
                }
                val meeting = invite?.event?.meeting ?: de.simplemail.tablet.logic.Ics.findMeeting(parsed.text, parsed.html)
                c.copy(warnings = an.warnings, unsubscribe = an.unsubscribe,
                    authFailed = de.simplemail.tablet.logic.Security.authFailed(hv("Authentication-Results")),
                    invite = invite, meeting = meeting)
            }
        }

        /** Gespeicherte Mail zum Weiterschreiben laden (Entwurf bzw. „Erneut senden“) wie loadDraft in Windows */
        fun draftFrom(raw: ByteArray, accountId: String, ref: DraftRef?): Draft {
            val m = MimeMessage(plainSession, ByteArrayInputStream(raw))
            val parsed = MimeParser.parse(m)
            val hv = { n: String -> runCatching { m.getHeader(n, " ") }.getOrNull().orEmpty().trim() }
            val list = { t: Message.RecipientType -> runCatching { m.getRecipients(t) }.getOrNull()?.joinToString(", ") { a ->
                (a as? InternetAddress)?.let { ia -> if (!ia.personal.isNullOrBlank()) "\"${fixUtf8(ia.personal)}\" <${ia.address}>" else ia.address } ?: a.toString()
            }.orEmpty() }
            return Draft(
                accountId = accountId, to = list(Message.RecipientType.TO), cc = list(Message.RecipientType.CC), bcc = list(Message.RecipientType.BCC),
                subject = fixUtf8(runCatching { m.subject }.getOrNull().orEmpty()),
                body = parsed.text.replace("\r\n", "\n"),
                inReplyTo = hv("In-Reply-To"), references = hv("References"),
                attachments = parsed.attachments.filter { !it.inline }.map { a ->
                    val bytes = attachmentBytes(raw, a.part) ?: ByteArray(0)
                    DraftAttachment(a.name, a.mime, bytes.size.toLong()) { bytes }
                },
                draftRef = ref,
            )
        }

        fun attachmentBytes(raw: ByteArray, part: String): ByteArray? =
            MimeParser.partBytes(MimeMessage(plainSession, ByteArrayInputStream(raw)), part)

        /** Mail für den Versand bauen (Text, Anhänge, Antwort-Bezug) */
        fun buildMessage(session: Session, account: Account, d: Draft): MimeMessage {
            val msg = MimeMessage(session)
            msg.setFrom(if (account.name.isNotBlank()) InternetAddress(account.email, account.name, "UTF-8") else InternetAddress(account.email))
            if (d.to.isNotBlank()) msg.setRecipients(Message.RecipientType.TO, parseAddresses(d.to))
            if (d.cc.isNotBlank()) msg.setRecipients(Message.RecipientType.CC, parseAddresses(d.cc))
            if (d.bcc.isNotBlank()) msg.setRecipients(Message.RecipientType.BCC, parseAddresses(d.bcc))
            msg.setSubject(d.subject, "UTF-8")
            msg.sentDate = java.util.Date()
            msg.setHeader("User-Agent", USER_AGENT)
            if (d.inReplyTo.isNotBlank()) msg.setHeader("In-Reply-To", d.inReplyTo)
            if (d.references.isNotBlank()) msg.setHeader("References", d.references)
            if (d.icalEvent.isNotEmpty()) {
                // wie nodemailer icalEvent: Text + text/calendar als Alternativen
                val alt = MimeMultipart("alternative")
                alt.addBodyPart(MimeBodyPart().apply { setText(d.body, "UTF-8") })
                alt.addBodyPart(MimeBodyPart().apply {
                    setContent(d.icalEvent, "text/calendar; charset=UTF-8; method=${d.icalMethod}")
                    setHeader("Content-Transfer-Encoding", "7bit".takeIf { d.icalEvent.all { it.code < 128 } } ?: "quoted-printable")
                })
                msg.setContent(alt)
            } else if (d.attachments.isEmpty()) {
                msg.setText(d.body, "UTF-8")
            } else {
                val mp = MimeMultipart("mixed")
                mp.addBodyPart(MimeBodyPart().apply { setText(d.body, "UTF-8") })
                var total = 0L
                for (a in d.attachments) {
                    val bytes = a.load()
                    total += bytes.size
                    if (total > MAX_ATTACH_BYTES) throw IllegalArgumentException("Anhänge zu groß (max. ca. 20 MB insgesamt).")
                    mp.addBodyPart(MimeBodyPart().apply {
                        dataHandler = jakarta.activation.DataHandler(jakarta.mail.util.ByteArrayDataSource(bytes, a.mime.ifBlank { "application/octet-stream" }))
                        fileName = MimeUtility.encodeText(a.name, "UTF-8", null)
                        disposition = Part.ATTACHMENT
                    })
                }
                msg.setContent(mp)
            }
            msg.saveChanges()
            return msg
        }

        const val MAX_ATTACH_BYTES = 20L * 1024 * 1024

        /** „Name <a@b>, c@d; e@f“ → Adressen; ungültige → verständlicher Fehler */
        fun parseAddresses(s: String): Array<InternetAddress> {
            val clean = s.replace(';', ',').trim().trim(',')
            val list = try { InternetAddress.parse(clean, true) } catch (e: Exception) {
                throw IllegalArgumentException("Ungültige Adresse: ${(e as? jakarta.mail.internet.AddressException)?.ref ?: clean}")
            }
            list.forEach { if (!it.address.contains('@')) throw IllegalArgumentException("Ungültige Adresse: ${it.address}") }
            return list
        }

        /** „Name <adresse>“ wie fmtAddr in Windows */
        fun fmtList(a: Array<jakarta.mail.Address>?): String = a.orEmpty().joinToString(", ") { x ->
            (x as? InternetAddress)?.let { if (it.personal.isNullOrBlank()) it.address else "${it.personal} <${it.address}>" } ?: x.toString()
        }

        fun addressList(a: Array<jakarta.mail.Address>?): String =
            a.orEmpty().joinToString(", ") { x -> (x as? InternetAddress)?.let { it.personal ?: it.address } ?: x.toString() }

        fun roleFromAttributes(attrs: List<String>): FolderRole? = when {
            "\\sent" in attrs -> FolderRole.SENT
            "\\drafts" in attrs -> FolderRole.DRAFTS
            "\\trash" in attrs -> FolderRole.TRASH
            "\\junk" in attrs -> FolderRole.JUNK
            "\\archive" in attrs -> FolderRole.ARCHIVE
            "\\all" in attrs -> FolderRole.ALL
            else -> null
        }

        fun roleFromName(name: String): FolderRole = when (name.lowercase()) {
            "sent", "sent items", "sent messages", "gesendet", "gesendete objekte", "gesendete elemente" -> FolderRole.SENT
            "drafts", "entwürfe", "entwurf" -> FolderRole.DRAFTS
            "trash", "papierkorb", "deleted items", "gelöschte elemente", "deleted messages" -> FolderRole.TRASH
            "spam", "junk", "junk e-mail", "spamverdacht", "unbekannt" -> FolderRole.JUNK
            "archive", "archiv" -> FolderRole.ARCHIVE
            else -> FolderRole.NONE
        }

        fun displayName(name: String, role: FolderRole): String = when (role) {
            FolderRole.INBOX -> "Posteingang"
            FolderRole.SENT -> "Gesendet"
            FolderRole.DRAFTS -> "Entwürfe"
            FolderRole.TRASH -> "Papierkorb"
            FolderRole.JUNK -> "Spam"
            FolderRole.ARCHIVE -> "Archiv"
            else -> name
        }

        private val order = listOf(FolderRole.INBOX, FolderRole.DRAFTS, FolderRole.SENT, FolderRole.ARCHIVE, FolderRole.JUNK, FolderRole.TRASH, FolderRole.ALL)

        /** Rollenordner zuerst (vom Server markierter vor gleichnamigem), danach alphabetisch */
        fun sortFolders(list: List<MailFolder>): List<MailFolder> {
            val roles = order.mapNotNull { r ->
                list.filter { it.role == r }.sortedWith(compareBy({ !it.specialUse }, { it.depth }, { it.path.lowercase() })).firstOrNull()
            }
            val rest = list.filter { it !in roles }.map { if (it.role != FolderRole.NONE) it.copy(role = FolderRole.NONE, name = it.path.substringAfterLast('/')) else it }
            return roles + rest.sortedBy { it.path.lowercase() }
        }

        /** Klartext aus der Mail; HTML wird in 0.1 nur grob in Text umgewandelt (sichere HTML-Anzeige folgt in 0.2) */
        fun textOf(p: Part): String {
            if (p.isMimeType("text/plain")) return p.content?.toString().orEmpty()
            if (p.isMimeType("text/html")) return htmlToText(p.content?.toString().orEmpty())
            if (p.isMimeType("multipart/alternative")) {
                val mp = p.content as Multipart
                for (i in 0 until mp.count) if (mp.getBodyPart(i).isMimeType("text/plain")) return textOf(mp.getBodyPart(i))
                for (i in 0 until mp.count) { val t = textOf(mp.getBodyPart(i)); if (t.isNotBlank()) return t }
                return ""
            }
            if (p.isMimeType("multipart/*")) {
                val mp = p.content as Multipart
                for (i in 0 until mp.count) {
                    val bp = mp.getBodyPart(i)
                    if (Part.ATTACHMENT.equals(bp.disposition, true)) continue
                    val t = textOf(bp)
                    if (t.isNotBlank()) return t
                }
                return ""
            }
            if (p.isMimeType("message/rfc822")) return textOf(p.content as Part)
            return ""
        }

        fun htmlToText(html: String): String = html
            .replace(Regex("(?is)<(script|style|head)[^>]*>.*?</\\1>"), "")
            .replace(Regex("(?i)<br\\s*/?>"), "\n")
            .replace(Regex("(?i)</(p|div|tr|li|h[1-6])>"), "\n")
            .replace(Regex("<[^>]+>"), "")
            .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }
}
