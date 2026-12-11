package de.simplemail.tablet.mail

import de.simplemail.tablet.model.AttachmentInfo
import jakarta.mail.Multipart
import jakarta.mail.Part
import jakarta.mail.internet.MimeUtility
import java.io.ByteArrayOutputStream

/** Zerlegt eine Mail in Text, HTML und Anhänge (Teilpfade wie "1.2") */
object MimeParser {
    data class Parsed(val text: String, val html: String, val attachments: List<AttachmentInfo>)

    fun parse(root: Part): Parsed {
        val texts = mutableListOf<String>()
        val htmls = mutableListOf<String>()
        val atts = mutableListOf<AttachmentInfo>()
        walk(root, "", texts, htmls, atts, inAlternative = false)
        val html = htmls.joinToString("<hr>")
        val text = texts.joinToString("\n\n").ifBlank { if (html.isNotBlank()) MailClient.htmlToText(html) else "" }
        return Parsed(text, html, atts)
    }

    private fun fileName(p: Part): String = runCatching { p.fileName?.let { MimeUtility.decodeText(it) } }.getOrNull().orEmpty()

    private fun walk(p: Part, path: String, texts: MutableList<String>, htmls: MutableList<String>, atts: MutableList<AttachmentInfo>, inAlternative: Boolean) {
        val disp = runCatching { p.disposition }.getOrNull()
        val name = fileName(p)
        val isAttachment = Part.ATTACHMENT.equals(disp, true) || (name.isNotEmpty() && !p.isMimeType("text/plain") && !p.isMimeType("text/html"))
        when {
            p.isMimeType("multipart/*") -> {
                val mp = p.content as Multipart
                val alt = p.isMimeType("multipart/alternative")
                if (alt) {
                    // Nur die beste Fassung: HTML bevorzugt, Text zusätzlich für Antworten
                    for (i in 0 until mp.count) {
                        val bp = mp.getBodyPart(i)
                        val sub = if (path.isEmpty()) "${i + 1}" else "$path.${i + 1}"
                        walk(bp, sub, texts, htmls, atts, inAlternative = true)
                    }
                } else {
                    for (i in 0 until mp.count) {
                        val sub = if (path.isEmpty()) "${i + 1}" else "$path.${i + 1}"
                        walk(mp.getBodyPart(i), sub, texts, htmls, atts, inAlternative)
                    }
                }
            }
            p.isMimeType("message/rfc822") && !Part.ATTACHMENT.equals(disp, true) -> walk(p.content as Part, path, texts, htmls, atts, inAlternative)
            !isAttachment && p.isMimeType("text/plain") -> texts += p.content?.toString().orEmpty()
            !isAttachment && p.isMimeType("text/html") -> htmls += p.content?.toString().orEmpty()
            else -> {
                val cid = runCatching { p.getHeader("Content-ID")?.firstOrNull() }.getOrNull().orEmpty().trim().removePrefix("<").removeSuffix(">")
                val inline = cid.isNotEmpty() && !Part.ATTACHMENT.equals(disp, true)
                val mime = runCatching { p.contentType.substringBefore(';').trim().lowercase() }.getOrDefault("application/octet-stream")
                atts += AttachmentInfo(
                    part = path.ifEmpty { "1" },
                    name = name.ifEmpty { if (inline) "bild" else "anhang" },
                    mime = mime, size = runCatching { p.size.toLong() }.getOrDefault(-1L).coerceAtLeast(-1L),
                    inline = inline, contentId = cid,
                )
            }
        }
    }

    /** Bytes eines Teils über seinen Pfad */
    fun partBytes(root: Part, path: String): ByteArray? {
        var cur: Part = root
        if (cur.isMimeType("message/rfc822")) cur = cur.content as Part
        for (seg in path.split('.')) {
            val idx = seg.toIntOrNull() ?: return null
            if (!cur.isMimeType("multipart/*")) return if (idx == 1) read(cur) else null
            val mp = cur.content as Multipart
            if (idx < 1 || idx > mp.count) return null
            cur = mp.getBodyPart(idx - 1)
            if (cur.isMimeType("message/rfc822") && !Part.ATTACHMENT.equals(cur.disposition, true)) cur = cur.content as Part
        }
        return read(cur)
    }

    private fun read(p: Part): ByteArray = p.inputStream.use { input ->
        val out = ByteArrayOutputStream()
        input.copyTo(out)
        out.toByteArray()
    }
}
