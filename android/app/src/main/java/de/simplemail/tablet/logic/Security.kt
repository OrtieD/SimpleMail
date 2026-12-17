package de.simplemail.tablet.logic

/**
 * Spam-, Phishing- und Tracking-Schutz – Übertragung von Windows security.js (gleiche Listen, Punkte und Texte,
 * damit Mac, Windows und Tablet gleich entscheiden). Gegenprobe im Test mit dem Windows-Code (test-server/win-security.js).
 */
object Security {
    private data class Brand(val name: String, val words: List<String>, val domains: List<String>, val ownWord: Boolean = false)

    private val BRANDS = listOf(
        Brand("PayPal", listOf("paypal"), listOf("paypal.com", "paypal.de", "paypal-communication.com", "e.paypal.de", "paypal.co.uk")),
        Brand("Amazon", listOf("amazon"), listOf("amazon.de", "amazon.com", "amazon.co.uk", "amazonses.com", "amazon.fr", "amazon.it", "amazon.es", "amazon.nl", "amazon.at", "amazonaws.com")),
        Brand("Apple", listOf("apple", "icloud", "itunes"), listOf("apple.com", "icloud.com", "me.com", "mac.com", "itunes.com", "email.apple.com", "insideapple.apple.com")),
        Brand("Microsoft", listOf("microsoft", "outlook", "office 365", "office365", "onedrive"), listOf("microsoft.com", "outlook.com", "office.com", "live.com", "hotmail.com", "microsoftonline.com", "onedrive.com", "sharepoint.com", "email.microsoft.com")),
        Brand("Google", listOf("google", "gmail"), listOf("google.com", "gmail.com", "googlemail.com", "accounts.google.com", "youtube.com")),
        Brand("DHL", listOf("dhl"), listOf("dhl.de", "dhl.com", "deutschepost.de", "dpdhl.com")),
        Brand("Deutsche Post", listOf("deutsche post"), listOf("deutschepost.de", "dhl.de", "dpdhl.com")),
        Brand("DPD", listOf("dpd"), listOf("dpd.de", "dpd.com")),
        Brand("Hermes", listOf("hermes"), listOf("myhermes.de", "hermesworld.com", "hermes-europe.eu")),
        Brand("UPS", listOf("ups"), listOf("ups.com")),
        Brand("Netflix", listOf("netflix"), listOf("netflix.com", "mailer.netflix.com")),
        Brand("eBay", listOf("ebay"), listOf("ebay.de", "ebay.com", "reply.ebay.de", "ebay.co.uk")),
        Brand("Telekom", listOf("telekom"), listOf("telekom.de", "t-online.de", "telekom.com")),
        Brand("Vodafone", listOf("vodafone"), listOf("vodafone.de", "vodafone.com", "kabeldeutschland.de")),
        Brand("WEB.DE", listOf("web.de"), listOf("web.de", "webde.de", "mail.web.de")),
        Brand("GMX", listOf("gmx"), listOf("gmx.de", "gmx.net", "gmx.at", "gmx.ch")),
        Brand("Elster/Finanzamt", listOf("elster", "finanzamt", "bundeszentralamt"), listOf("elster.de", "bzst.de", "bund.de")),
        Brand("Sparkasse", listOf("sparkasse"), emptyList(), ownWord = true),
        Brand("Volksbank", listOf("volksbank", "raiffeisenbank"), emptyList(), ownWord = true),
        Brand("Commerzbank", listOf("commerzbank"), listOf("commerzbank.de", "commerzbank.com", "comdirect.de")),
        Brand("Deutsche Bank", listOf("deutsche bank"), listOf("db.com", "deutsche-bank.de", "deutschebank.de")),
        Brand("Postbank", listOf("postbank"), listOf("postbank.de")),
        Brand("ING", listOf("ing-diba", "ing diba"), listOf("ing.de", "ing-diba.de", "ing.com")),
        Brand("DKB", listOf("dkb"), listOf("dkb.de")),
        Brand("N26", listOf("n26"), listOf("n26.com")),
    )

    fun domainOf(addr: String) = addr.lowercase().split('@').last().trim()
    private fun belongs(domain: String, list: List<String>) = list.any { domain == it || domain.endsWith(".$it") }
    private fun wordIn(text: String, w: String) = Regex("(^|[^a-z0-9])${Regex.escape(w)}($|[^a-z0-9])", RegexOption.IGNORE_CASE).containsMatchIn(text)

    /** grob die „registrierbare“ Domain: letzte zwei Teile (bei co.uk usw. drei) */
    fun baseDomain(host: String): String {
        val parts = host.lowercase().removePrefix("www.").split('.').filter { it.isNotEmpty() }
        if (parts.size <= 2) return parts.joinToString(".")
        val two = parts.takeLast(2).joinToString(".")
        if (Regex("^(co|com|org|net|gov|ac)\\.[a-z]{2}$").matches(two)) return parts.takeLast(3).joinToString(".")
        return two
    }

    /** Rechnername einer Adresse (wie new URL(x).hostname) */
    fun hostOf(url: String): String {
        val u = if (url.startsWith("//")) "https:$url" else url
        val m = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://(?:[^@/?#]*@)?(\\[[^\\]]*\\]|[^:/?#]*)").find(u) ?: return ""
        return m.groupValues[1].lowercase().trimEnd('.')
    }

    data class Auth(val spf: String?, val dkim: String?, val dmarc: String?)

    private fun authGet(v: String, k: String) = Regex("\\b$k=([a-z]+)").find(v)?.groupValues?.get(1)

    /** SPF/DKIM/DMARC aus der obersten Authentication-Results-Zeile */
    fun authResults(value: String?): Auth? {
        if (value == null) return null
        val v = value.lowercase()
        return Auth(authGet(v, "spf"), authGet(v, "dkim"), authGet(v, "dmarc"))
    }

    data class Unsubscribe(val url: String?, val mailto: String?, val oneClick: Boolean)

    /** List-Unsubscribe: https-Link, mailto und ob One-Click (RFC 8058) möglich ist */
    fun unsubscribeInfo(listUnsubscribe: String?, listUnsubscribePost: String?): Unsubscribe? {
        if (listUnsubscribe == null) return null
        val items = Regex("<([^>]+)>").findAll(listUnsubscribe).map { it.groupValues[1].trim() }.toList()
        val url = items.firstOrNull { Regex("^https://", RegexOption.IGNORE_CASE).containsMatchIn(it) }
        val mailto = items.firstOrNull { Regex("^mailto:", RegexOption.IGNORE_CASE).containsMatchIn(it) }
        val oneClick = url != null && listUnsubscribePost != null && Regex("one-click", RegexOption.IGNORE_CASE).containsMatchIn(listUnsubscribePost)
        if (url == null && mailto == null) return null
        return Unsubscribe(url, mailto, oneClick)
    }

    data class Mismatch(val shown: String, val real: String)

    /** Links, deren sichtbarer Text eine andere Adresse zeigt als das Ziel */
    fun linkMismatches(html: String): List<Mismatch> {
        val out = mutableListOf<Mismatch>()
        val re = Regex("<a\\b[^>]*href\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>([\\s\\S]*?)</a>", RegexOption.IGNORE_CASE)
        for (m in re.findAll(html)) {
            if (out.size >= 3) break
            val href = m.groupValues[1].trim()
            if (!Regex("^https?:", RegexOption.IGNORE_CASE).containsMatchIn(href)) continue
            val text = m.groupValues[2].replace(Regex("<[^>]+>"), "").replace("&nbsp;", " ").replace("&amp;", "&").trim()
            if (!Regex("^(https?://)?(www\\.)?([a-z0-9-]+\\.)+[a-z]{2,}(/\\S*)?$", RegexOption.IGNORE_CASE).matches(text)) continue
            val withScheme = if (Regex("^https?:", RegexOption.IGNORE_CASE).containsMatchIn(text)) text else "https://$text"
            val shown = baseDomain(hostOf(withScheme))
            val real = baseDomain(hostOf(href))
            if (shown.isNotEmpty() && real.isNotEmpty() && shown != real) {
                out += Mismatch(text.replace(Regex("^https?://", RegexOption.IGNORE_CASE), "").split('/')[0], hostOf(href))
            }
        }
        return out
    }

    data class Analysis(val warnings: List<String>, val unsubscribe: Unsubscribe?)

    /** Warnungen für den Hinweis in der Leseansicht (wie analyze() in Windows) */
    fun analyze(fromName: String, fromAddress: String, html: String, authResults: String?, listUnsubscribe: String?,
                listUnsubscribePost: String?, ownAddresses: List<String> = emptyList()): Analysis {
        val warnings = mutableListOf<String>()
        val domain = domainOf(fromAddress)
        val name = fromName.lowercase()
        val unsubscribe = unsubscribeInfo(listUnsubscribe, listUnsubscribePost)

        // 1. Anzeigename enthält eine andere E-Mail-Adresse
        Regex("[a-z0-9._%+-]+@[a-z0-9.-]+\\.[a-z]{2,}", RegexOption.IGNORE_CASE).find(fromName)?.value?.let { shown ->
            if (Smart.normAddr(shown) != Smart.normAddr(fromAddress)) {
                warnings += "Der Absendername zeigt „$shown“, die Mail kommt aber von „$fromAddress“."
            }
        }
        // 2. Markenname im Absender, aber fremde Domain
        if (domain.isNotEmpty() && ownAddresses.none { it.equals(fromAddress, true) }) {
            for (b in BRANDS) {
                val inName = b.words.any { wordIn(name, it) }
                val tokens = domain.split(Regex("[.-]"))
                val inDomain = b.words.any { w ->
                    val flat = w.replace(Regex("[^a-z0-9]"), "")
                    flat in tokens || (flat.length >= 6 && domain.replace(Regex("[^a-z0-9]"), "").contains(flat))
                }
                val official = if (b.ownWord) inDomain else belongs(domain, b.domains)
                if (official) continue
                if (inName) { warnings += "Der Absender nennt sich „$fromName“, die Adresse $domain gehört aber nicht zu ${b.name}."; break }
                if (inDomain && !b.ownWord) { warnings += "Die Absender-Domain $domain ahmt ${b.name} nach – sie gehört nicht zu ${b.name}."; break }
            }
        }
        // 3. Server-Prüfung des Absenders
        authResults(authResults)?.let { a ->
            if (a.dmarc == "fail") warnings += "Der Mailserver konnte nicht bestätigen, dass die Mail wirklich von $domain stammt (DMARC fehlgeschlagen)."
            else if (a.dmarc == null && (a.spf == "fail" || a.dkim == "fail")) {
                warnings += "Die Absenderprüfung des Mailservers ist fehlgeschlagen (${if (a.spf == "fail") "SPF" else "DKIM"}) – Absender evtl. gefälscht."
            }
        }
        // 4. Irreführende Links (bei Newslettern mit Abmelde-Link nicht)
        if (unsubscribe == null) for (l in linkMismatches(html)) warnings += "Ein Link zeigt „${l.shown}“, führt aber zu „${l.real}“."
        return Analysis(warnings, unsubscribe)
    }

    // ---------------------------------------------------------------- Automatischer Spamfilter

    val SPAM_LEVELS = mapOf("low" to 6, "medium" to 4, "high" to 3)
    private val SPAM_WORDS = listOf("viagra", "cialis", "casino", "lotto", "lottery", "gewinnspiel", "sie haben gewonnen", "you have won",
        "you won", "erbschaft", "inheritance", "bitcoin", "krypto", "crypto", "abnehmen", "potenz", "sexy", "dating",
        "konto gesperrt", "konto wurde gesperrt", "account suspended", "verify your account", "bestätigen sie ihr konto",
        "kredit ohne schufa", "millionen euro", "million dollars", "wire transfer", "rolex", "replica")

    data class Score(val score: Int, val reasons: List<String>)

    /** Punkte nur aus den Kopfzeilen; h: Name klein geschrieben → Wert */
    fun spamScore(fromName: String, fromAddress: String, subject: String, h: (String) -> String?): Score {
        val reasons = mutableListOf<String>()
        var score = 0
        fun add(n: Int, why: String) { score += n; reasons += why }
        val flag = h("x-spam-flag").orEmpty().trim().lowercase()
        val status = (h("x-spam-status") ?: h("x-spam")).orEmpty().trim().lowercase()
        if (flag == "yes" || flag == "true" || Regex("^yes\\b").containsMatchIn(status)) add(5, "vom Mailserver als Spam markiert")
        val ar = h("authentication-results").orEmpty().lowercase()
        if (ar.isNotEmpty()) {
            if (authGet(ar, "dmarc") == "fail") {
                if (Regex("\\b(p|dis)=none\\b").containsMatchIn(ar)) add(2, "DMARC fehlgeschlagen (ohne Sperr-Richtlinie)")
                else add(4, "DMARC fehlgeschlagen")
            } else if (authGet(ar, "spf") == "fail") add(2, "SPF fehlgeschlagen")
            else if (authGet(ar, "dkim") == "fail") add(1, "DKIM fehlgeschlagen")
        }
        val warn = analyze(fromName, fromAddress, "", null, null, null).warnings
        if (warn.any { Regex("gehört aber nicht zu|ahmt .* nach").containsMatchIn(it) }) add(4, "Absender gibt sich als bekannte Firma aus")
        else if (warn.any { it.contains("Absendername zeigt") }) add(3, "Absendername zeigt eine andere Adresse")
        val low = subject.lowercase()
        if (SPAM_WORDS.any { Regex("(^|[^a-z0-9äöüß])${Regex.escape(it)}($|[^a-z0-9äöüß])").containsMatchIn(low) }) add(2, "typische Spam-Wörter im Betreff")
        val letters = subject.replace(Regex("[^A-Za-zÄÖÜäöüß]"), "")
        if (letters.length >= 10 && letters.replace(Regex("[^A-ZÄÖÜ]"), "").length.toDouble() / letters.length > 0.7) add(1, "Betreff in Großbuchstaben")
        if (Regex("!!!|\\$\\$\\$|€€€").containsMatchIn(subject)) add(1, "auffällige Zeichen im Betreff")
        if (!fromAddress.contains('@')) add(1, "keine gültige Absenderadresse")
        return Score(score, reasons)
    }

    /** DMARC fehlgeschlagen oder (ohne DMARC) SPF fehlgeschlagen – der Absender ist womöglich gefälscht */
    /** Warnung nur wegen fehlgeschlagener Absenderprüfung (DMARC/SPF/DKIM) – lässt sich per „Kein Spam“ ausblenden (1.1.3) */
    fun isAuthWarning(w: String): Boolean = w.contains("(DMARC fehlgeschlagen)") || w.contains("(SPF)") || w.contains("(DKIM)")

    /** Bei Absendern, die als „Kein Spam“ markiert sind, keine rote Warnung nur wegen der Absenderprüfung.
     *  Warnungen zu nachgeahmten Firmen, falschen Absendernamen oder irreführenden Links bleiben immer. */
    fun visibleWarnings(fromAddress: String, all: List<String>, trusted: Set<String>): List<String> =
        if (fromAddress.trim().lowercase() in trusted) all.filterNot { isAuthWarning(it) } else all

    fun authFailed(authResults: String?): Boolean {
        val ar = authResults.orEmpty().lowercase()
        if (ar.isEmpty()) return false
        val dmarc = authGet(ar, "dmarc")
        return dmarc == "fail" || (dmarc == null && authGet(ar, "spf") == "fail")
    }

    /** Eigene Adressen/Kontakte/vertrauenswürdige nie aussortieren – außer die Absenderprüfung schlägt fehl */
    fun isSpam(fromAddress: String, score: Int, authFailed: Boolean, level: String, own: Set<String>, known: Set<String>): Boolean {
        val a = Smart.normAddr(fromAddress)
        if (a.isNotEmpty() && !authFailed && (a in own || a in known || "@" + domainOf(a) in known)) return false
        return score >= (SPAM_LEVELS[level] ?: SPAM_LEVELS.getValue("medium"))
    }

    // ---------------------------------------------------------------- Tracking-Schutz

    private val TRACKER_HOSTS = listOf(
        "list-manage.com", "mandrillapp.com", "mcsv.net", "sendgrid.net", "mailgun.org", "hubspotemail.net", "hubspotlinks.com",
        "hs-analytics.net", "track.hubspot.com", "awstrack.me", "mjt.lu", "sendibt2.com", "sendibt3.com", "sendibw.com",
        "klclick.com", "klclick1.com", "cmail19.com", "cmail20.com", "rs6.net", "exct.net", "customeriomail.com",
        "track.customer.io", "pstmrk.it", "via.intercom.io", "mailtrack.io", "t.yesware.com", "mailfoogae.appspot.com",
        "getnotify.com", "bananatag.com", "track.mixmax.com", "r.superhuman.com", "sidekickopen01.com", "acemlna.com",
        "acemlnb.com", "acemlnc.com", "acemlnd.com", "crsend.com", "mlsend.com", "zcsend.net", "dripemail2.com",
        "doubleclick.net", "google-analytics.com", "googletagmanager.com", "pixel.wp.com", "mathtag.com", "emltrk.com",
        "returnpath.net", "nl-tracking.com", "pippio.com", "liadm.com", "mi-msg.com", "eccmp.com", "emailopen.net",
    )
    private val TRACKER_PATH = Regex("(/track(ing)?/(open|o)\\b|/open\\.(php|aspx|gif|jsp)|/wf/open|/e/o/|/oo/|/o\\.gif|/on\\.jsp|/trk/|/pixel(\\.gif|\\.png|/|\\?|$)|/beacon\\b|/openrate|/imp\\?|/t\\.gif|/tr\\?|/mpss/o/|/ss/o/)", RegexOption.IGNORE_CASE)

    /** Liegt die Adresse auf einer bekannten Tracking-Domain oder hat sie einen typischen Pixel-Pfad? */
    fun isTrackerUrl(url: String): Boolean {
        val host = hostOf(url)
        if (host.isEmpty()) return false
        if (TRACKER_HOSTS.any { host == it || host.endsWith(".$it") }) return true
        val u = if (url.startsWith("//")) "https:$url" else url
        val rest = u.substringAfter("://").let { r -> r.indexOfAny(charArrayOf('/', '?', '#')).let { if (it < 0) "/" else r.substring(it) } }
        val path = rest.substringBefore('#').let { if (it.startsWith("?")) "/$it" else it }
        return TRACKER_PATH.containsMatchIn(path)
    }

    private val TRACKING_PARAMS = setOf("fbclid", "gclid", "gclsrc", "dclid", "gbraid", "wbraid", "msclkid", "yclid", "twclid", "ttclid", "li_fat_id",
        "mc_cid", "mc_eid", "_hsenc", "_hsmi", "__hssc", "__hstc", "__hsfp", "hsctatracking", "mkt_tok", "oly_anon_id", "oly_enc_id",
        "vero_conv", "vero_id", "wickedid", "igshid", "_ke", "ck_subscriber_id", "ml_subscriber", "ml_subscriber_hash", "sc_cid", "s_cid",
        "ecid", "ncid", "trk_contact", "trk_msg", "trk_module", "trk_sid", "sfmc_id", "sfmc_activityid", "et_rid", "et_cid", "cmpid", "mbid")

    /** Link ohne Tracking-Parameter (utm_* und bekannte Kennungen); andere Parameter bleiben unverändert */
    fun cleanLinkUrl(url: String): String {
        if (!Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(url)) return url
        val hashAt = url.indexOf('#')
        val frag = if (hashAt >= 0) url.substring(hashAt) else ""
        val noFrag = if (hashAt >= 0) url.substring(0, hashAt) else url
        val q = noFrag.indexOf('?')
        if (q < 0) return url
        val params = noFrag.substring(q + 1).split('&').filter { it.isNotEmpty() }
        val keep = params.filter { p ->
            val k = runCatching { java.net.URLDecoder.decode(p.substringBefore('='), "UTF-8") }.getOrDefault(p.substringBefore('=')).lowercase()
            !(k.startsWith("utm_") || k in TRACKING_PARAMS)
        }
        if (keep.size == params.size) return url
        return noFrag.substring(0, q) + (if (keep.isEmpty()) "" else "?" + keep.joinToString("&")) + frag
    }

    // ---------------------------------------------------------------- Anhänge (wie fileRisk/cleanFileName in Windows main.js)

    // 1.1.2: gemeinsame Liste für Android, Windows und Mac (u. a. .rdp, .wsb, .jnlp, .dll, .mobileconfig neu)
    private val BLOCKED_EXT = setOf("exe", "msi", "msp", "mst", "msix", "msixbundle", "appx", "appxbundle", "appinstaller", "bat", "cmd",
        "com", "scr", "pif", "cpl", "vb", "vbs", "vbe", "js", "jse", "ws", "wsf", "wsc", "wsh", "sct", "ps1", "ps1xml", "ps2", "ps2xml",
        "psc1", "psc2", "psd1", "psm1", "msh", "msh1", "msh2", "mshxml", "msh1xml", "msh2xml", "hta", "chm", "hlp", "jar", "jnlp", "lnk",
        "url", "website", "scf", "reg", "msc", "inf", "gadget", "application", "appref-ms", "xbap", "vsto", "settingcontent-ms",
        "library-ms", "search-ms", "searchconnector-ms", "diagcab", "cab", "xll", "shs", "rdp", "wsb", "iqy", "slk", "dll", "ocx", "sys",
        "drv", "app", "pkg", "mpkg", "command", "tool", "sh", "py", "pyw", "pyc", "pl", "rb", "workflow", "action", "terminal",
        "scpt", "scptd", "applescript", "webloc", "inetloc", "fileloc", "prefpane", "kext", "plugin", "osax", "mobileconfig", "dylib",
        "bundle", "apk", "apks", "xapk", "apkm", "aab", "dex")
    private val DANGEROUS_EXT = setOf("iso", "img", "vhd", "vhdx", "udf", "dmg", "docm", "dotm", "xlsm", "xltm", "xlam", "xla", "xlm",
        "pptm", "potm", "ppam", "ppsm", "sldm", "one", "onepkg", "accde", "accdb", "mdb", "mde", "ade", "adp", "html", "htm", "xhtml",
        "mht", "mhtml", "svg", "shtml", "xml", "zip", "7z", "rar")

    /** Dateiname ohne Steuer-/Richtungszeichen, ohne verbotene Zeichen und ohne Punkte/Leerzeichen an den Enden */
    fun cleanFileName(n: String): String {
        var s = java.text.Normalizer.normalize(n, java.text.Normalizer.Form.NFC)
            .replace(Regex("[\\u0000-\\u001f\\u007f-\\u009f\\u200b-\\u200f\\u202a-\\u202e\\u2066-\\u2069\\ufeff]"), "")
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .replace(Regex("[. \\u00a0]+$"), "").replace(Regex("^[. \\u00a0]+"), "")
        if (Regex("^(con|prn|aux|nul|com[0-9]|lpt[0-9])(\\.|$)", RegexOption.IGNORE_CASE).containsMatchIn(s)) s = "_$s"
        if (s.length > 180) {
            val dot = s.lastIndexOf('.')
            val ext = if (dot > 0) s.substring(dot).take(20) else ""
            s = s.take(180 - ext.length) + ext
        }
        return s.ifEmpty { "anhang" }
    }

    fun extOf(name: String): String { val n = cleanFileName(name); val i = n.lastIndexOf('.'); return if (i > 0) n.substring(i + 1).lowercase() else "" }

    /** "blocked" (Programm/App), "dangerous" (Makros, Archive, HTML …) oder "" */
    fun fileRisk(name: String): String = extOf(name).let { if (it in BLOCKED_EXT) "blocked" else if (it in DANGEROUS_EXT) "dangerous" else "" }

    const val BLOCKED_MSG = "Programme, Apps und Skripte werden aus Sicherheitsgründen nicht aus SimpleMail geöffnet."
}
