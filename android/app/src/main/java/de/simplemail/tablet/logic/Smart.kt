package de.simplemail.tablet.logic

/** Smart-Inbox-Einteilung – gleiche Regeln wie categorize() in Windows main.js und Categorizer in Models.swift */
object Smart {
    const val PERSONAL = "personal"
    const val NOTIFICATION = "notification"
    const val NEWSLETTER = "newsletter"
    val CATEGORIES = listOf(PERSONAL to "Persönlich", NOTIFICATION to "Benachrichtigungen", NEWSLETTER to "Newsletter")
    fun title(cat: String) = CATEGORIES.firstOrNull { it.first == cat }?.second ?: cat

    private val AUTOMATED = Regex("(^|[._+-])(no[_-]?reply|do[_-]?not[_-]?reply|notifications?|notify|mailer-daemon|postmaster|alerts?|automated|bounces?|system|service|support|billing|invoice|rechnung|accounts?|security|versand|shipping|orders?|bestellung|calendar|kalender)([._+-]|\\d|$)")
    private val NEWSLETTER_RE = Regex("newsletter|(^|[._+-])(news|marketing|promo|angebote?|aktionen?|mailing)([._+-]|@)")
    private val TRANSACTIONAL = Regex("bestell|auftrag|rechnung|lieferung|versand|versendet|zustellung|sendung|paket|zahlung|kontoauszug|passwort|kennwort|anmeldung|sicherheitscode|bestätigungscode|verifizier|termin|erinnerung|buchung|reservierung|ticket|order|invoice|receipt|shipped|shipping|delivery|payment|password|sign-in|sign in|login|verification|security alert|your account|ihr konto|dein konto|reminder|booking|reservation")

    /** Kopfzeilen, die für Einteilung und Regeln geholt werden (wie FETCH_QUERY in Windows) */
    val HEADERS = listOf("List-Unsubscribe", "List-Id", "Precedence", "Auto-Submitted", "Delivered-To", "X-Original-To",
        "Envelope-To", "X-Envelope-To", "Resent-To", "List-Post",
        // Spamfilter (wie FETCH_QUERY in Windows)
        "Authentication-Results", "X-Spam-Flag", "X-Spam-Status", "X-Spam")
    val RECIPIENT_HEADERS = listOf("delivered-to", "x-original-to", "envelope-to", "x-envelope-to", "resent-to", "list-post", "list-id")

    /** h: Kopfzeile (klein geschrieben) → Wert oder null, wenn nicht vorhanden */
    fun categorize(h: (String) -> String?, address: String, subject: String): String {
        val addr = address.lowercase()
        val local = addr.substringBefore('@')
        val prec = h("precedence").orEmpty().lowercase().trim()
        val auto = h("auto-submitted").orEmpty().lowercase().trim()
        if (auto.isNotEmpty() && auto != "no") return NOTIFICATION
        if (NEWSLETTER_RE.containsMatchIn(addr)) return NEWSLETTER
        if (AUTOMATED.containsMatchIn(local)) return NOTIFICATION
        val isList = h("list-id") != null || prec == "list"
        val isBulk = isList || prec == "bulk" || prec == "junk" || h("list-unsubscribe") != null
        if (isBulk) {
            if (!isList && TRANSACTIONAL.containsMatchIn(subject.lowercase())) return NOTIFICATION
            return NEWSLETTER
        }
        return PERSONAL
    }

    /** Gmail und Googlemail sind dieselbe Adresse */
    fun normAddr(a: String): String {
        val x = a.trim().lowercase()
        return if (x.endsWith("@googlemail.com")) x.removeSuffix("googlemail.com") + "gmail.com" else x
    }

    /**
     * Wie personalize() in Windows: Absender aus dem Adressbuch und eigene Konten → Persönlich;
     * selbst gewählte Kategorie je Absender (senderCats) hat Vorrang.
     */
    fun personalCategory(category: String, from: String, known: Set<String>, senderCats: Map<String, String>): String {
        val a = normAddr(from)
        senderCats[a]?.let { c -> if (CATEGORIES.any { it.first == c }) return c }
        return if (category != PERSONAL && a in known) PERSONAL else category
    }
}
