package de.simplemail.tablet.data

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Fehlerprotokoll (ohne Passwörter/Inhalte) – in der App unter „Protokoll“ ansehbar und teilbar */
object DiagLog {
    @Volatile var dir: File? = null
    private const val MAX = 200_000L

    @Synchronized
    fun add(where: String, e: Throwable? = null, text: String = "") {
        val d = dir ?: return
        runCatching {
            val f = File(d, "protokoll.txt")
            if (f.exists() && f.length() > MAX) f.writeText(f.readText().takeLast((MAX / 2).toInt()))
            val chain = generateSequence(e) { it.cause }.take(6).joinToString(" ← ") { "${it.javaClass.simpleName}: ${it.message.orEmpty().take(300)}" }
            val at = e?.stackTrace?.firstOrNull { it.className.startsWith("de.simplemail") }?.let { " @${it.fileName}:${it.lineNumber}" }.orEmpty()
            f.appendText("${SimpleDateFormat("dd.MM. HH:mm:ss", Locale.GERMANY).format(Date())} $where $text $chain$at\n")
        }
    }

    fun read(): String = dir?.let { File(it, "protokoll.txt") }?.takeIf { it.exists() }?.readText().orEmpty()
    fun clear() { dir?.let { File(it, "protokoll.txt").delete() } }
}
