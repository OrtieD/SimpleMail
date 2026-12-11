package de.simplemail.tablet.push

import de.simplemail.tablet.model.MailHeader
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Neue Mails aus dem Hintergrunddienst an die offene Oberfläche melden */
object MailEvents {
    private val _newMail = MutableSharedFlow<List<MailHeader>>(extraBufferCapacity = 16)
    val newMail: SharedFlow<List<MailHeader>> = _newMail.asSharedFlow()
    fun emit(list: List<MailHeader>) { _newMail.tryEmit(list) }

    /** true, solange die App im Vordergrund ist (dann keine Benachrichtigung nötig) */
    @Volatile var appVisible = false
}
