package de.simplemail.tablet.model

/** Verbindungsart wie unter Windows/Mac: SSL/TLS, STARTTLS oder unverschlüsselt (nur Testserver) */
enum class Security(val label: String) { SSL("SSL/TLS"), STARTTLS("STARTTLS"), NONE("Keine") }

/** Konto – Feldnamen wie im gemeinsamen Sync-Dokument (accounts) */
data class Account(
    val id: String,
    val name: String,
    val email: String,
    val username: String,
    val imapHost: String,
    val imapPort: Int,
    val imapSecurity: Security,
    val smtpHost: String,
    val smtpPort: Int,
    val smtpSecurity: Security,
    val color: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    /** Signatur als Text (Sync-Feld signature); HTML-Signatur (signatureHtml) bleibt für Mac/Windows erhalten */
    val signature: String = "",
    val signatureHtml: String = "",
    val sigUpdatedAt: Long = 0,
    val colorUpdatedAt: Long = 0,
    /** Vom anderen Gerät per Sync übernommen – Passwort muss hier einmal eingegeben werden */
    val fromSync: Boolean = false,
    val allowInvalidCerts: Boolean = false,
) {
    /** Signaturblock wie Windows: Leerzeile, „-- “, Signatur */
    fun signatureBlock(): String = signature.trim().let { if (it.isEmpty()) "" else "\n\n-- \n$it" }
}

enum class FolderRole { INBOX, SENT, DRAFTS, TRASH, JUNK, ARCHIVE, ALL, NONE }

data class MailFolder(
    val accountId: String,
    val path: String,
    val name: String,
    val depth: Int,
    val role: FolderRole,
    val specialUse: Boolean,
    val selectable: Boolean = true,
    val unread: Int = 0,
) {
    /** Eindeutig über alle Konten (wie FolderEntry auf dem Mac) */
    val key: String get() = "$accountId|$path"
}

data class MailHeader(
    val accountId: String,
    val folder: String,
    val uid: Long,
    val subject: String,
    val fromName: String,
    val fromAddress: String,
    val date: Long,
    val seen: Boolean,
    val flagged: Boolean,
    val messageId: String = "",
    /** Smart Inbox: personal / notification / newsletter (wie categorize in Windows/Mac) */
    val category: String = "personal",
    /** Empfänger für die Anzeige („An“) */
    val to: String = "",
    /** Alle Empfänger-Angaben für Regeln: An, Kopie, Delivered-To, List-Id … (wie recipients in Windows) */
    val recipients: String = "",
    /** Spam-Punkte aus den Kopfzeilen (security.spamScore) und ob die Absenderprüfung fehlschlug */
    val spamScore: Int = 0,
    val authFailed: Boolean = false,
) {
    val key: String get() = "$accountId|$folder|$uid"
    val sender: String get() = fromName.ifBlank { fromAddress }
}

data class AttachmentInfo(
    /** Teilpfad im MIME-Baum, z. B. "2" oder "1.2" */
    val part: String,
    val name: String,
    val mime: String,
    val size: Long,
    val inline: Boolean,
    val contentId: String = "",
)

data class MailContent(
    val header: MailHeader,
    val to: String,
    val cc: String,
    val text: String,
    val html: String = "",
    val attachments: List<AttachmentInfo> = emptyList(),
    /** Adressen ohne Namen, für „Allen antworten“ */
    val toAddresses: List<String> = emptyList(),
    val ccAddresses: List<String> = emptyList(),
    val replyTo: String = "",
    val references: String = "",
    /** Warnungen (Phishing, Absenderprüfung, irreführende Links) wie in Windows/Mac */
    val warnings: List<String> = emptyList(),
    val unsubscribe: de.simplemail.tablet.logic.Security.Unsubscribe? = null,
    val authFailed: Boolean = false,
    /** Termin-Einladung (text/calendar) und Online-Meeting-Link wie Windows */
    val invite: de.simplemail.tablet.logic.Ics.Invite? = null,
    val meeting: de.simplemail.tablet.logic.Ics.Meeting? = null,
) {
    val hasRemoteContent: Boolean get() = Regex("(?i)(src|background)\\s*=\\s*[\"']?https?:").containsMatchIn(html) ||
        Regex("(?i)url\\(\\s*['\"]?https?:").containsMatchIn(html)
}

/** Anhang einer neuen Mail; die Bytes werden erst beim Senden geholt */
data class DraftAttachment(val name: String, val mime: String, val size: Long, val load: () -> ByteArray)

enum class ComposeMode { NEW, REPLY, REPLY_ALL, FORWARD }

data class Draft(
    val accountId: String,
    val to: String = "",
    val cc: String = "",
    val bcc: String = "",
    val subject: String = "",
    val body: String = "",
    val inReplyTo: String = "",
    val references: String = "",
    val attachments: List<DraftAttachment> = emptyList(),
    val mode: ComposeMode = ComposeMode.NEW,
    /** iMIP-Teil (text/calendar), z. B. Antwort auf eine Einladung */
    val icalEvent: String = "",
    val icalMethod: String = "REPLY",
    /** Gespeicherter Entwurf im Entwürfe-Ordner (wird beim Senden bzw. neuen Speichern gelöscht) */
    val draftRef: DraftRef? = null,
)

data class DraftRef(val accountId: String, val folder: String, val uid: Long?, val messageId: String)

/** Feste Farben wie COLOR_CHOICES (Windows) / ColorChoices (Mac) */
object AccountColors {
    val choices = listOf(
        "#0a84ff" to "Blau", "#ff3b30" to "Rot", "#34c759" to "Grün", "#ff9500" to "Orange", "#af52de" to "Lila",
        "#ff2d55" to "Pink", "#30b0c7" to "Türkis", "#5856d6" to "Indigo", "#a2845e" to "Braun", "#8e8e93" to "Grau",
    )
    private val valid = Regex("^#[0-9a-fA-F]{6}$")

    /** Gewählte Farbe oder automatisch aus der Adresse (gleiche Rechnung wie Mac und Windows) */
    fun of(account: Account?): String {
        if (account == null) return choices[9].first
        if (valid.matches(account.color)) return account.color.lowercase()
        var h = 0L
        val mail = account.email.lowercase()
        var i = 0
        while (i < mail.length) {
            val cp = mail.codePointAt(i)
            h = (h * 31 + cp) and 0xFFFFFFFFL
            i += Character.charCount(cp)
        }
        return choices[(h % choices.size).toInt()].first
    }
}
