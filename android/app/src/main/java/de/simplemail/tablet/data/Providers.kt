package de.simplemail.tablet.data

import de.simplemail.tablet.model.Security

/** Servervorschläge für bekannte Anbieter; sonst imap./smtp. + Domain */
data class ServerGuess(
    val imapHost: String, val imapPort: Int, val imapSecurity: Security,
    val smtpHost: String, val smtpPort: Int, val smtpSecurity: Security,
)

object Providers {
    private val known = mapOf(
        "web.de" to ServerGuess("imap.web.de", 993, Security.SSL, "smtp.web.de", 587, Security.STARTTLS),
        "gmx.de" to ServerGuess("imap.gmx.net", 993, Security.SSL, "mail.gmx.net", 587, Security.STARTTLS),
        "gmx.net" to ServerGuess("imap.gmx.net", 993, Security.SSL, "mail.gmx.net", 587, Security.STARTTLS),
        "gmail.com" to ServerGuess("imap.gmail.com", 993, Security.SSL, "smtp.gmail.com", 465, Security.SSL),
        "googlemail.com" to ServerGuess("imap.gmail.com", 993, Security.SSL, "smtp.gmail.com", 465, Security.SSL),
        "t-online.de" to ServerGuess("secureimap.t-online.de", 993, Security.SSL, "securesmtp.t-online.de", 465, Security.SSL),
        "outlook.com" to ServerGuess("outlook.office365.com", 993, Security.SSL, "smtp-mail.outlook.com", 587, Security.STARTTLS),
        "hotmail.com" to ServerGuess("outlook.office365.com", 993, Security.SSL, "smtp-mail.outlook.com", 587, Security.STARTTLS),
        "icloud.com" to ServerGuess("imap.mail.me.com", 993, Security.SSL, "smtp.mail.me.com", 587, Security.STARTTLS),
        "posteo.de" to ServerGuess("posteo.de", 993, Security.SSL, "posteo.de", 465, Security.SSL),
        "strato.de" to ServerGuess("imap.strato.de", 993, Security.SSL, "smtp.strato.de", 465, Security.SSL),
        "ionos.de" to ServerGuess("imap.ionos.de", 993, Security.SSL, "smtp.ionos.de", 465, Security.SSL),
        "me.com" to ServerGuess("imap.mail.me.com", 993, Security.SSL, "smtp.mail.me.com", 587, Security.STARTTLS),
        "live.de" to ServerGuess("outlook.office365.com", 993, Security.SSL, "smtp-mail.outlook.com", 587, Security.STARTTLS),
        "mailbox.org" to ServerGuess("imap.mailbox.org", 993, Security.SSL, "smtp.mailbox.org", 465, Security.SSL),
    )

    /** Vorlagen wie unter Windows (Konto-Dialog „Vorlage“) */
    val presets = listOf(
        "Gmail" to ServerGuess("imap.gmail.com", 993, Security.SSL, "smtp.gmail.com", 465, Security.SSL),
        "WEB.DE" to ServerGuess("imap.web.de", 993, Security.SSL, "smtp.web.de", 587, Security.STARTTLS),
        "GMX" to ServerGuess("imap.gmx.net", 993, Security.SSL, "mail.gmx.net", 465, Security.SSL),
        "Outlook.com" to ServerGuess("outlook.office365.com", 993, Security.SSL, "smtp.office365.com", 587, Security.STARTTLS),
        "iCloud" to ServerGuess("imap.mail.me.com", 993, Security.SSL, "smtp.mail.me.com", 587, Security.STARTTLS),
        "IONOS" to ServerGuess("imap.ionos.de", 993, Security.SSL, "smtp.ionos.de", 465, Security.SSL),
        "T-Online" to ServerGuess("secureimap.t-online.de", 993, Security.SSL, "securesmtp.t-online.de", 465, Security.SSL),
        "Strato" to ServerGuess("imap.strato.de", 993, Security.SSL, "smtp.strato.de", 465, Security.SSL),
    )

    fun guess(email: String): ServerGuess? {
        val domain = email.substringAfter('@', "").trim().lowercase()
        if (domain.isBlank() || !domain.contains('.')) return null
        return known[domain] ?: ServerGuess("imap.$domain", 993, Security.SSL, "smtp.$domain", 465, Security.SSL)
    }
}
