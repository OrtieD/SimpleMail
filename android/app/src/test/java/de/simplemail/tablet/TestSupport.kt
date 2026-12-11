package de.simplemail.tablet

import de.simplemail.tablet.data.Secrets
import de.simplemail.tablet.model.Account
import de.simplemail.tablet.model.Security
import java.io.File
import java.util.Base64

/** Ersatz für den Android Keystore in Tests */
class MemorySecrets : Secrets {
    override fun encrypt(plain: String) = "t:" + Base64.getEncoder().encodeToString(plain.toByteArray())
    override fun decrypt(stored: String) = String(Base64.getDecoder().decode(stored.removePrefix("t:")))
}

/** hoodiecrow-Testserver wie bei Windows: IMAP 1143 / SMTP 2525, ortie@test.local / geheim */
object TestServer {
    val account = Account(
        id = "test-1", name = "Ortie Test", email = "ortie@test.local", username = "ortie@test.local",
        imapHost = "127.0.0.1", imapPort = 1143, imapSecurity = Security.NONE,
        smtpHost = "127.0.0.1", smtpPort = 2525, smtpSecurity = Security.NONE,
    )
    const val PASSWORD = "geheim"
}

/** Hilfen für Testmails direkt per IMAP (wie Windows-Tests per APPEND) */
object Imap {
    fun <T> withFolder(path: String, create: Boolean = false, block: (jakarta.mail.Folder) -> T): T {
        val store = jakarta.mail.Session.getInstance(java.util.Properties()).getStore("imap")
        store.connect("127.0.0.1", 1143, "ortie@test.local", TestServer.PASSWORD)
        try {
            val f = store.getFolder(path)
            if (create && !f.exists()) f.create(jakarta.mail.Folder.HOLDS_MESSAGES)
            f.open(jakarta.mail.Folder.READ_WRITE)
            try { return block(f) } finally { f.close(false) }
        } finally { store.close() }
    }

    fun append(path: String, raw: String, create: Boolean = false) = withFolder(path, create) { f ->
        val m = jakarta.mail.internet.MimeMessage(jakarta.mail.Session.getInstance(java.util.Properties().apply { put("mail.mime.allowutf8", "true") }), raw.byteInputStream())
        f.appendMessages(arrayOf(m))
    }

    /** HTML-Mail mit Textteil, eingebettetem Bild (cid) und PDF-Anhang */
    fun htmlMail(subject: String) = listOf(
        "From: Carla Conrad <carla@example.com>", "To: ortie@test.local", "Cc: dora@example.com, ortie@test.local",
        "Subject: $subject", "Date: Wed, 12 Nov 2026 08:30:00 +0100", "Message-ID: <html-1@example.com>",
        "MIME-Version: 1.0", "Content-Type: multipart/mixed; boundary=\"AAA\"", "",
        "--AAA", "Content-Type: multipart/related; boundary=\"BBB\"", "",
        "--BBB", "Content-Type: multipart/alternative; boundary=\"CCC\"", "",
        "--CCC", "Content-Type: text/plain; charset=utf-8", "", "Hallo Ortie, anbei die Rechnung.", "",
        "--CCC", "Content-Type: text/html; charset=utf-8", "",
        "<p>Hallo <b>Ortie</b>, anbei die Rechnung.</p><img src=\"cid:logo@x\"><img src=\"https://tracker.example/p.gif\"><script>alert(1)</script>", "",
        "--CCC--", "",
        "--BBB", "Content-Type: image/png", "Content-ID: <logo@x>", "Content-Transfer-Encoding: base64", "",
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==", "",
        "--BBB--", "",
        "--AAA", "Content-Type: application/pdf; name=\"rechnung.pdf\"", "Content-Disposition: attachment; filename=\"rechnung.pdf\"",
        "Content-Transfer-Encoding: base64", "", "JVBERi0xLjQKJeLjz9MK", "",
        "--AAA--", "",
    ).joinToString("\r\n")
}

/** Gegenstück zum Windows-Sync: Verschlüsselung per Node (Code aus main.js) und Sync-Mails im Ordner SimpleMail-Sync */
object WinSync {
    /** Windows-Verschlüsselung (test-server/win-crypto.js, Code wörtlich aus main.js) */
    fun node(mode: String, password: String, input: String): String {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "test-server/win-crypto.js").exists() }
        val p = ProcessBuilder("node", File(root, "test-server/win-crypto.js").path, mode, password).start()
        p.outputStream.use { it.write(input.toByteArray()) }
        val out = p.inputStream.readBytes().toString(Charsets.UTF_8)
        val err = p.errorStream.readBytes().toString(Charsets.UTF_8)
        if (p.waitFor() != 0) throw IllegalStateException(err)
        return out
    }

    /** Sync-Mail, wie Windows sie per APPEND ablegt */
    fun syncMail(json: String, from: String = "ortie@test.local", received: Boolean = false) = listOfNotNull(
        if (received) "Received: from evil.example by mx.test.local" else null,
        "From: $from", "To: ortie@test.local", "Subject: SimpleMail Sync – bitte nicht löschen",
        "Date: Wed, 10 Dec 2026 08:00:00 +0100", "MIME-Version: 1.0", "Content-Type: multipart/mixed; boundary=\"S\"", "",
        "--S", "Content-Type: text/plain; charset=utf-8", "", "Bitte nicht löschen.", "",
        "--S", "Content-Type: application/json; name=\"simplemail-sync.json\"", "Content-Disposition: attachment; filename=\"simplemail-sync.json\"",
        "Content-Transfer-Encoding: base64", "", java.util.Base64.getMimeEncoder().encodeToString(json.toByteArray()), "",
        "--S--", "",
    ).joinToString("\r\n")

    fun clearSyncFolder() = Imap.withFolder("SimpleMail-Sync", create = true) { f ->
        f.messages.forEach { it.setFlag(jakarta.mail.Flags.Flag.DELETED, true) }; f.expunge()
    }

    fun remoteDocs(): List<String> = Imap.withFolder("SimpleMail-Sync") { f ->
        f.messages.map { m ->
            val mm = m as jakarta.mail.internet.MimeMessage
            val mp = mm.content as jakarta.mail.Multipart
            (0 until mp.count).map { mp.getBodyPart(it) }.first { it.fileName == "simplemail-sync.json" }.inputStream.readBytes().toString(Charsets.UTF_8)
        }
    }

}
