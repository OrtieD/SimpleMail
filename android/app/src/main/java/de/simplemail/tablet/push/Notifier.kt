package de.simplemail.tablet.push

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import de.simplemail.tablet.MainActivity
import de.simplemail.tablet.R
import de.simplemail.tablet.model.MailHeader

object Notifier {
    const val CH_NEW = "neue_mails"
    const val CH_SERVICE = "push_dienst"

    fun channels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_NEW, "Neue E-Mails", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_SERVICE, "Push-Verbindung", NotificationManager.IMPORTANCE_MIN).apply {
            description = "Hält die Verbindung für sofortige Benachrichtigungen. Kann in den Android-Einstellungen ausgeblendet werden."
        })
    }

    fun openApp(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun serviceNotification(ctx: Context, accounts: Int) = NotificationCompat.Builder(ctx, CH_SERVICE)
        .setSmallIcon(R.drawable.ic_stat_mail)
        .setContentTitle("SimpleMail")
        .setContentText(if (accounts == 1) "Wartet auf neue E-Mails" else "Wartet auf neue E-Mails ($accounts Konten)")
        .setOngoing(true).setSilent(true)
        .setPriority(NotificationCompat.PRIORITY_MIN)
        .setContentIntent(openApp(ctx))
        .build()

    private fun publicVersion(ctx: Context, text: String) = NotificationCompat.Builder(ctx, CH_NEW)
        .setSmallIcon(R.drawable.ic_stat_mail).setContentTitle("SimpleMail").setContentText(text).build()

    fun newMail(ctx: Context, list: List<MailHeader>) {
        if (list.isEmpty()) return
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = NotificationManagerCompat.from(ctx)
        for (h in list.filter { !it.seen }.take(5)) {
            val n = NotificationCompat.Builder(ctx, CH_NEW)
                .setSmallIcon(R.drawable.ic_stat_mail)
                .setContentTitle(h.sender)
                .setContentText(h.subject)
                .setAutoCancel(true)
                .setGroup("mails")
                .setContentIntent(openApp(ctx))
                // Sperrbildschirm: nur „Neue E-Mail“, ohne Absender und Betreff
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(publicVersion(ctx, "Neue E-Mail"))
                .build()
            nm.notify(h.key.hashCode(), n)
        }
    }

    /** Benachrichtigungen gelesener/gelöschter Mails entfernen (sonst bleibt der Punkt am App-Symbol) */
    fun cancel(ctx: Context, list: List<MailHeader>) {
        val nm = NotificationManagerCompat.from(ctx)
        for (h in list) runCatching { nm.cancel(h.key.hashCode()) }
    }

    /** Erinnerung für eine zurückgestellte Mail („Später“) */
    fun reminder(ctx: Context, sender: String, subject: String) {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val n = NotificationCompat.Builder(ctx, CH_NEW)
            .setSmallIcon(R.drawable.ic_stat_mail)
            .setContentTitle("Erinnerung: $sender")
            .setContentText(subject.ifBlank { "(Kein Betreff)" })
            .setAutoCancel(true)
            .setContentIntent(openApp(ctx))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion(ctx, "Erinnerung an eine E-Mail"))
            .build()
        NotificationManagerCompat.from(ctx).notify(("snooze|$sender|$subject").hashCode(), n)
    }
}
