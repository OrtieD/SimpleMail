package de.simplemail.tablet.logic

/**
 * Internetseite aus dem Browser mailen (1.1.4, wie Windows 3.2.50 / Mac 2.55):
 * – Browser „Teilen“ → SimpleMail (ACTION_SEND text/plain: EXTRA_SUBJECT = Seitentitel, EXTRA_TEXT = Link bzw. markierter Text + Link)
 * – mailto:-Links (ACTION_SENDTO / ACTION_VIEW)
 * – Lesezeichen „Seite mailen“: simplemail://mail?url=…&title=…&text=…
 * Ergebnis ist immer nur ein Entwurf im Editor, gesendet wird nichts. Nur http(s)-Adressen, Längen begrenzt.
 */
object WebShare {
    data class Shared(val to: List<String> = emptyList(), val cc: List<String> = emptyList(), val subject: String = "", val body: String = "")

    private const val MAX_TITLE = 300
    private const val MAX_TEXT = 2000
    private const val MAX_URL = 4000
    private val URL_RE = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

    /** Gleicher Mailtext wie Windows webMailBody: Titel, Link, markierter Text als Zitat */
    fun body(title: String, url: String, text: String): String =
        (if (title.isNotEmpty()) "$title\n" else "") + "$url\n" + (if (text.isNotEmpty()) "\n„$text“\n" else "")

    private fun clean(v: String?, max: Int): String =
        (v ?: "").replace(Regex("[\\u0000-\\u0008\\u000b-\\u001f\\u007f]"), "").replace("\r\n", "\n").replace('\r', '\n').trim().take(max)

    private fun oneLine(v: String) = v.replace(Regex("\\s+"), " ").trim()

    private fun host(url: String) = runCatching { java.net.URI(url).host.orEmpty() }.getOrDefault("")

    private fun okUrl(url: String) = url.length <= MAX_URL && Regex("""^https?://[^\s]+$""", RegexOption.IGNORE_CASE).matches(url)

    /** ACTION_SEND aus dem Browser (oder einer anderen App) */
    fun fromSend(subject: String?, text: String?): Shared? {
        val raw = clean(text, MAX_TEXT + MAX_URL)
        val title = oneLine(clean(subject, MAX_TITLE))
        if (raw.isEmpty() && title.isEmpty()) return null
        val m = URL_RE.find(raw)
        if (m == null || !okUrl(m.value)) return Shared(subject = title, body = if (raw.isNotEmpty()) "$raw\n" else "")
        val url = m.value
        // Rest = markierter Text (Chrome: „"Zitat" https://…#:~:text=…“), ohne Anführungszeichen und ohne doppelten Titel
        var rest = (raw.substring(0, m.range.first) + raw.substring(m.range.last + 1)).trim()
        if (rest.length >= 2 && rest.first() == '"' && rest.last() == '"') rest = rest.substring(1, rest.length - 1).trim()
        if (oneLine(rest) == title) rest = ""
        rest = rest.take(MAX_TEXT)
        return Shared(subject = title.ifEmpty { host(url) }, body = body(title, url, rest))
    }

    /** Lesezeichen „Seite mailen“: simplemail://mail?url=…&title=…&text=… */
    fun fromWebLink(link: String): Shared? {
        if (link.length > 12000 || !link.startsWith("simplemail:", ignoreCase = true)) return null
        val q = query(link)
        val url = (q["url"] ?: "").trim()
        if (!okUrl(url)) return null
        val title = oneLine(clean(q["title"], MAX_TITLE))
        val text = clean(q["text"], MAX_TEXT)
        return Shared(subject = title.ifEmpty { host(url) }, body = body(title, url, text))
    }

    /** mailto:-Link (RFC 6068) wie parseMailto in Windows: An, Cc/Bcc (→ Cc), Betreff, Text */
    fun fromMailto(link: String): Shared? {
        if (link.length > 8000 || !link.startsWith("mailto:", ignoreCase = true)) return null
        val raw = link.substring(7)
        val qi = raw.indexOf('?')
        val list = { v: String -> v.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() } }
        val to = list(dec(if (qi < 0) raw else raw.substring(0, qi))).toMutableList()
        val cc = mutableListOf<String>()
        var subject = ""; var body = ""
        if (qi >= 0) for (part in raw.substring(qi + 1).split('&')) {
            val i = part.indexOf('=')
            val k = (if (i < 0) part else part.substring(0, i)).lowercase()
            val v = if (i < 0) "" else dec(part.substring(i + 1))
            when (k) {
                "to" -> to += list(v)
                "cc", "bcc" -> cc += list(v)
                "subject" -> subject = oneLine(clean(v, MAX_TITLE))
                "body" -> body = clean(v, MAX_TEXT + MAX_URL)
            }
        }
        return Shared(to, cc, subject, if (body.isNotEmpty()) "$body\n" else "")
    }

    private fun query(link: String): Map<String, String> {
        val qi = link.indexOf('?')
        if (qi < 0) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (part in link.substring(qi + 1).substringBefore('#').split('&')) {
            val i = part.indexOf('=')
            if (i <= 0) continue
            out.putIfAbsent(dec(part.substring(0, i)), dec(part.substring(i + 1)).let { v -> v })
        }
        return out
    }

    /** Prozent-Kodierung lösen; „+“ bleibt „+“ (wie encodeURIComponent im Lesezeichen) */
    private fun dec(v: String): String = runCatching { java.net.URLDecoder.decode(v.replace("+", "%2B"), "UTF-8") }.getOrDefault(v)
}
