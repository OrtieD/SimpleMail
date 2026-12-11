package de.simplemail.tablet.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.simplemail.tablet.logic.Ics
import de.simplemail.tablet.model.MailContent
import de.simplemail.tablet.model.MailHeader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val DE = Locale.GERMANY
private fun longDay(ms: Long) = SimpleDateFormat("EEEE, d. MMMM yyyy", DE).format(Date(ms))
private fun hm(ms: Long) = SimpleDateFormat("HH:mm", DE).format(Date(ms))
private fun sameDay(a: Long, b: Long) = SimpleDateFormat("yyyyMMdd", DE).let { it.format(Date(a)) == it.format(Date(b)) }

/** Zeitraum wie eventWhen (Windows) */
fun eventWhen(ev: Ics.Event): String {
    val s = ev.start ?: return ""
    val e = ev.end ?: s
    if (ev.allDay) {
        val last = e - 1
        return if (sameDay(s, last)) "${longDay(s)}, ganztägig" else "${longDay(s)} – ${longDay(last)}"
    }
    return if (sameDay(s, e)) "${longDay(s)}, ${hm(s)}–${hm(e)} Uhr" else "${longDay(s)}, ${hm(s)} – ${longDay(e)}, ${hm(e)} Uhr"
}

/** Meeting-Link öffnen: nur https; die Teams-/Zoom-App übernimmt, falls installiert */
fun openMeeting(ctx: Context, url: String) {
    if (!url.startsWith("https://", ignoreCase = true)) return
    runCatching {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Toast.makeText(ctx, "Meeting wird geöffnet …", Toast.LENGTH_SHORT).show()
    }
}

fun copyLink(ctx: Context, url: String) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("Meeting-Link", url))
    Toast.makeText(ctx, "Link kopiert", Toast.LENGTH_SHORT).show()
}

/** „🎥 Microsoft Teams  [Beitreten] [Link kopieren]“ */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MeetingLine(meet: Ics.Meeting) {
    val ctx = LocalContext.current
    // umbrechend, damit im Hochformat nichts abgeschnitten wird
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("🎥 ${meet.name}", fontWeight = FontWeight.Medium, modifier = Modifier.align(Alignment.CenterVertically).testTag("meet-name"))
        Button(onClick = { openMeeting(ctx, meet.url) }, modifier = Modifier.heightIn(min = 48.dp).testTag("meet-join")) { Text("Beitreten") }
        OutlinedButton(onClick = { copyLink(ctx, meet.url) }, modifier = Modifier.heightIn(min = 48.dp).testTag("meet-copy")) { Text("Link kopieren") }
    }
}

/** Mail ohne Einladung, aber mit Meeting-Link im Text */
@Composable
fun MeetingBanner(c: MailContent, onPlan: () -> Unit = {}) {
    val meet = c.meeting ?: return
    if (c.invite?.event?.start != null) return
    Spacer(Modifier.height(12.dp))
    Surface(color = Color(0xFFE3F2FD), shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth().testTag("meet-banner")) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
            Text("Online-Meeting-Link in dieser E-Mail", color = Color(0xFF0D47A1), fontSize = 14.sp)
            MeetingLine(meet)
            androidx.compose.material3.TextButton(onClick = onPlan, modifier = Modifier.heightIn(min = 48.dp).testTag("meet-plan")) { Text("Termin anlegen / einladen") }
        }
    }
}

private val WORD = mapOf("ACCEPTED" to "zugesagt", "TENTATIVE" to "mit Vorbehalt zugesagt", "DECLINED" to "abgelehnt")

/** Karte für Einladungen (wie inviteCard in Windows) */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InviteCard(vm: AppViewModel, state: UiState, h: MailHeader, c: MailContent) {
    val inv = c.invite ?: return
    val ev = inv.event
    val start = ev.start ?: return
    val ctx = LocalContext.current
    val method = inv.method
    val mine = state.accounts.map { it.email.lowercase() }
    val meAtt = ev.attendees.firstOrNull { it.email.lowercase() in mine }
    val answered = state.inviteAnswers[h.key] ?: meAtt?.partstat?.takeIf { it != "NEEDS-ACTION" }.orEmpty()
    val cancelled = method == "CANCEL"
    val head = when {
        cancelled -> "Termin abgesagt"
        method == "REPLY" -> ev.attendees.firstOrNull()?.let { a -> "${a.name.ifEmpty { a.email }} hat ${WORD[a.partstat] ?: "geantwortet"}" }
            ?: "Antwort auf Einladung"
        else -> "Einladung"
    }
    val meet = if (!cancelled) ev.meeting else null
    Spacer(Modifier.height(12.dp))
    Surface(color = if (cancelled) Color(0xFFFDECEA) else Color(0xFFF1F5FB), shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth().testTag("invite-card")) {
        Row(Modifier.padding(14.dp)) {
            Column(Modifier.width(56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(SimpleDateFormat("MMM", DE).format(Date(start)).uppercase(), color = Color(0xFFD32F2F), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(SimpleDateFormat("d", DE).format(Date(start)), fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(head, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, modifier = Modifier.testTag("inv-kind"))
                Text(ev.summary, fontWeight = FontWeight.SemiBold, fontSize = 17.sp,
                    textDecoration = if (cancelled) TextDecoration.LineThrough else null, modifier = Modifier.testTag("inv-title"))
                Text(eventWhen(ev), fontSize = 14.sp, modifier = Modifier.testTag("inv-when"))
                if (ev.location.isNotEmpty() && !(meet != null && ev.location.contains(meet.url))) Text("📍 ${ev.location}", fontSize = 14.sp)
                if (meet != null) MeetingLine(meet)
                ev.organizer?.takeIf { it.email.isNotEmpty() }?.let { Text("Organisator: ${it.name.ifEmpty { it.email }}", fontSize = 14.sp) }
                val people = ev.attendees.take(8).joinToString(", ") { it.name.ifEmpty { it.email } }
                if (people.isNotEmpty()) Text("Teilnehmer: $people${if (ev.attendees.size > 8) " …" else ""}", fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (method == "REQUEST" && !ev.organizer?.email.isNullOrEmpty()) {
                        listOf(Triple("ACCEPTED", "✓ Zusagen", "inv-accept"), Triple("TENTATIVE", "? Vielleicht", "inv-tentative"),
                            Triple("DECLINED", "✕ Absagen", "inv-decline")).forEach { (ps, label, tag) ->
                            val chosen = answered == ps
                            if (chosen) Button(onClick = { vm.respondInvite(h, ev, ps) }, enabled = !state.inviteBusy,
                                modifier = Modifier.heightIn(min = 48.dp).testTag(tag)) { Text(label) }
                            else OutlinedButton(onClick = { vm.respondInvite(h, ev, ps) }, enabled = !state.inviteBusy,
                                modifier = Modifier.heightIn(min = 48.dp).testTag(tag)) { Text(label) }
                        }
                    }
                    if (!cancelled) OutlinedButton(onClick = { openMeeting(ctx, Ics.googleTemplateUrl(ev)) },
                        colors = ButtonDefaults.outlinedButtonColors(), modifier = Modifier.heightIn(min = 48.dp).testTag("inv-google")) {
                        Text("In Google Kalender")
                    }
                }
                if (answered.isNotEmpty() && method == "REQUEST") Text("Du hast ${WORD[answered] ?: answered}.", fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("inv-state"))
            }
        }
    }
}

/** Postausgang: wartende Mails mit „Jetzt senden“ und „Löschen“ */
@Composable
fun OutboxDialog(vm: AppViewModel, state: UiState) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { vm.showOutbox(false) },
        title = { Text("Postausgang") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.testTag("outbox")) {
                Text("Diese E-Mails werden gesendet, sobald wieder eine Verbindung besteht (Versuch alle 30 Sekunden).",
                    fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                state.outbox.forEach { o ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().testTag("outbox-" + o.id)) {
                        Column(Modifier.weight(1f)) {
                            Text(o.subject.ifBlank { "(Kein Betreff)" }, fontWeight = FontWeight.Medium)
                            Text("An: ${o.to}", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (o.lastError.isNotEmpty()) Text(o.lastError, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                        }
                        androidx.compose.material3.TextButton(onClick = { vm.removeOutbox(o.id) }, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Löschen", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { vm.processOutbox() }, modifier = Modifier.heightIn(min = 48.dp).testTag("outbox-send")) { Text("Jetzt senden") } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { vm.showOutbox(false) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Schließen") } },
    )
}
