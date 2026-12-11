package de.simplemail.tablet.mail

import de.simplemail.tablet.model.Account
import de.simplemail.tablet.model.ComposeMode
import de.simplemail.tablet.model.Draft
import de.simplemail.tablet.model.DraftAttachment
import de.simplemail.tablet.model.MailContent
import de.simplemail.tablet.model.MailHeader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Antwort-/Weiterleitungs-Entwürfe – gleicher Aufbau wie replyDraft/forwardDraft unter Windows */
object Drafts {
    private fun full(ms: Long) = SimpleDateFormat("d. MMMM yyyy 'um' HH:mm", Locale.GERMANY).format(Date(ms))

    fun reply(mode: ComposeMode, acc: Account, h: MailHeader, c: MailContent, bytes: (String) -> ByteArray?): Draft {
        val own = acc.email.lowercase()
        val sender = h.sender
        return when (mode) {
            ComposeMode.FORWARD -> Draft(
                accountId = acc.id,
                subject = if (Regex("^(fwd|wg):", RegexOption.IGNORE_CASE).containsMatchIn(h.subject)) h.subject else "WG: ${h.subject}",
                body = "${acc.signatureBlock()}\n\n---------- Weitergeleitete Nachricht ----------\n" +
                    "Von: $sender <${h.fromAddress}>\nDatum: ${full(h.date)}\nBetreff: ${h.subject}\nAn: ${c.to}\n\n${c.text}",
                attachments = c.attachments.filter { !it.inline }.map { a ->
                    DraftAttachment(a.name, a.mime, a.size) { bytes(a.part) ?: ByteArray(0) }
                },
                mode = mode,
            )
            else -> {
                val target = c.replyTo.ifBlank { h.fromAddress }
                val cc = if (mode == ComposeMode.REPLY_ALL) {
                    (c.toAddresses + c.ccAddresses).filter { it != own && it != h.fromAddress.lowercase() && it != target.lowercase() }
                        .distinct().joinToString(", ")
                } else ""
                val quoted = c.text.trimEnd().lines().joinToString("\n") { "> $it" }
                Draft(
                    accountId = acc.id,
                    to = target, cc = cc,
                    subject = if (Regex("^(re|aw):", RegexOption.IGNORE_CASE).containsMatchIn(h.subject)) h.subject else "Re: ${h.subject}",
                    body = "${acc.signatureBlock()}\n\nAm ${full(h.date)} schrieb $sender:\n$quoted",
                    inReplyTo = h.messageId,
                    references = "${c.references} ${h.messageId}".trim(),
                    mode = mode,
                )
            }
        }
    }
}
