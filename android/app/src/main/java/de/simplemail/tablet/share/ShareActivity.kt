package de.simplemail.tablet.share

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import de.simplemail.tablet.MainActivity
import de.simplemail.tablet.logic.WebShare
import kotlinx.coroutines.flow.MutableStateFlow

/** Wartet, bis das Hauptfenster den geteilten Inhalt als neue Mail öffnet */
object SharedInbox {
    val pending = MutableStateFlow<WebShare.Shared?>(null)
}

/**
 * Nimmt „Teilen“ aus dem Browser, mailto:- und simplemail:-Links an (ohne eigenes Fenster),
 * merkt den Inhalt und holt das SimpleMail-Hauptfenster nach vorn – dort öffnet sich der Editor.
 */
class ShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        parse(intent)?.let { SharedInbox.pending.value = it }
        startActivity(Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }

    companion object {
        fun parse(i: Intent?): WebShare.Shared? {
            i ?: return null
            return when (i.action) {
                Intent.ACTION_SEND -> WebShare.fromSend(i.getStringExtra(Intent.EXTRA_SUBJECT) ?: i.getStringExtra(Intent.EXTRA_TITLE),
                    i.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString())
                Intent.ACTION_SENDTO, Intent.ACTION_VIEW -> {
                    val s = i.dataString ?: return null
                    when {
                        s.startsWith("mailto:", true) -> WebShare.fromMailto(s)?.let { m ->
                            // manche Apps geben Betreff/Text zusätzlich als Extra mit
                            val sub = i.getStringExtra(Intent.EXTRA_SUBJECT)
                            val txt = i.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
                            m.copy(subject = m.subject.ifEmpty { sub?.trim()?.take(300).orEmpty() },
                                body = m.body.ifEmpty { txt?.trim()?.take(6000)?.let { if (it.isEmpty()) "" else "$it\n" }.orEmpty() })
                        }
                        s.startsWith("simplemail:", true) -> WebShare.fromWebLink(s)
                        else -> null
                    }
                }
                else -> null
            }
        }
    }
}
