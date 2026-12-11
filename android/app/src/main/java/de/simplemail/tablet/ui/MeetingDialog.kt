package de.simplemail.tablet.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Anbieter wie MEETING_CHOICES (Windows) */
val MEETING_CHOICES = listOf(
    "none" to "Kein Online-Meeting", "teams" to "Microsoft Teams", "zoom" to "Zoom", "meet" to "Google Meet",
    "webex" to "Webex", "jitsi" to "Jitsi Meet (Link automatisch, ohne Konto)", "other" to "Anderer Link",
)
private val MEETING_SITES = mapOf(
    "teams" to "https://teams.microsoft.com/v2/", "zoom" to "https://zoom.us/meeting/schedule",
    "webex" to "https://signin.webex.com/", "meet" to "https://meet.google.com/",
)
private val HINTS = mapOf(
    "teams" to "Teams-Link einfügen (Teams → Kalender → „Neue Besprechung“ → Link kopieren). „Anlegen …“ öffnet Teams.",
    "zoom" to "Zoom-Link einfügen – z. B. dein persönlicher Meetingraum (zoom.us/j/…).",
    "webex" to "Webex-Link einfügen – z. B. dein persönlicher Raum (firma.webex.com/meet/name).",
    "meet" to "Meet-Link einfügen (meet.google.com → „Neue Videokonferenz“ → Link kopieren).",
    "jitsi" to "Leer lassen: SimpleMail erzeugt einen Jitsi-Raum (meet.jit.si) – Teilnehmer brauchen kein Konto.",
    "other" to "Beliebiger https-Link zum Meeting.",
)
private val DURATIONS = listOf("15" to "15 Minuten", "30" to "30 Minuten", "45" to "45 Minuten", "60" to "1 Stunde",
    "90" to "1,5 Stunden", "120" to "2 Stunden", "240" to "4 Stunden", "allday" to "ganztägig")

/** Neuer Termin / Online-Meeting mit Einladung (wie openEventDialog in Windows) */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MeetingDialog(vm: AppViewModel, state: UiState, pre: AppViewModel.MeetingPrefill) {
    val ctx = LocalContext.current
    val deLoc = Locale.GERMANY
    var title by rememberSaveable { mutableStateOf(pre.title) }
    var startMs by rememberSaveable {
        mutableStateOf(Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 10); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis)
    }
    var dur by rememberSaveable { mutableStateOf("60") }
    var provider by rememberSaveable { mutableStateOf(pre.provider.ifEmpty { "jitsi" }) }
    var link by rememberSaveable { mutableStateOf(pre.link) }
    var from by rememberSaveable { mutableStateOf(pre.accountId ?: state.accounts.firstOrNull()?.id.orEmpty()) }
    var to by rememberSaveable { mutableStateOf(pre.to) }
    var loc by rememberSaveable { mutableStateOf("") }
    var notes by rememberSaveable { mutableStateOf(pre.notes) }
    var saveCal by rememberSaveable { mutableStateOf(false) }
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    var toFocused by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = { vm.openMeeting(null) }, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Surface(Modifier.widthIn(max = 720.dp).fillMaxWidth(0.94f).fillMaxSize(0.94f).imePadding().testTag("meeting-dialog"), shape = MaterialTheme.shapes.extraLarge) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Online-Meeting / Termin", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    TextButton(onClick = { vm.openMeeting(null) }, modifier = Modifier.heightIn(min = 48.dp).testTag("mt-cancel")) { Text("Abbrechen") }
                    if (state.meetingBusy) CircularProgressIndicator(Modifier.size(24.dp).padding(horizontal = 4.dp))
                    Button(onClick = {
                        val allDay = dur == "allday"
                        val s = if (allDay) Calendar.getInstance().apply { timeInMillis = startMs; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0) }.timeInMillis else startMs
                        val e = if (allDay) s + 86_400_000L else s + dur.toLong() * 60_000L
                        vm.sendMeeting(from, to, title, s, e, allDay, loc, notes, provider, link, saveCal) { url -> openMeeting(ctx, url) }
                    }, enabled = !state.meetingBusy, modifier = Modifier.heightIn(min = 48.dp).testTag("mt-ok")) {
                        Text(if (to.isNotBlank()) "Einladung senden" else "In Google Kalender öffnen")
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    state.meetingError?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("mt-error")) }
                    OutlinedTextField(title, { title = it }, label = { Text("Titel") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("mt-title"))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Beginn", Modifier.widthIn(min = 96.dp))
                        OutlinedButton(onClick = { pickDate = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("mt-date")) {
                            Text(SimpleDateFormat("EEE, d. MMM yyyy", deLoc).format(Date(startMs)))
                        }
                        if (dur != "allday") OutlinedButton(onClick = { pickTime = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("mt-time")) {
                            Text(SimpleDateFormat("HH:mm", deLoc).format(Date(startMs)) + " Uhr")
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Dauer", Modifier.widthIn(min = 96.dp))
                        Picker(DURATIONS, dur, "mt-dur") { dur = it }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Online", Modifier.widthIn(min = 96.dp))
                        Picker(MEETING_CHOICES, provider, "mt-prov") { provider = it; link = "" }
                    }
                    if (provider != "none") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(link, { link = it.trim() }, label = { Text("Meeting-Link") }, singleLine = true,
                                placeholder = { Text(if (provider == "jitsi") "wird automatisch erzeugt" else "https://…") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.weight(1f).testTag("mt-link"))
                            MEETING_SITES[provider]?.let { site ->
                                OutlinedButton(onClick = { openMeeting(ctx, site) }, modifier = Modifier.heightIn(min = 48.dp).testTag("mt-site")) { Text("Anlegen …") }
                            }
                        }
                        HINTS[provider]?.let { Text(it, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    if (state.accounts.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Von", Modifier.widthIn(min = 96.dp))
                        Picker(state.accounts.map { it.id to (if (it.name.isNotBlank()) "${it.name} <${it.email}>" else it.email) }, from, "mt-from") { from = it }
                    }
                    OutlinedTextField(to, { to = it }, label = { Text("Teilnehmer") }, placeholder = { Text("leer = nur in meinen Kalender") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        modifier = Modifier.fillMaxWidth().testTag("mt-to").onFocusChanged { toFocused = it.isFocused })
                    if (toFocused) vm.suggestions(to).forEach { sg ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { to = de.simplemail.tablet.logic.Contacts.complete(to, sg) }
                            .padding(start = 16.dp).testTag("mt-sugg-" + sg.email), verticalAlignment = Alignment.CenterVertically) {
                            if (sg.name.isNotBlank()) Text(sg.name, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(end = 10.dp))
                            Text(sg.email, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    OutlinedTextField(loc, { loc = it }, label = { Text("Ort (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("mt-loc"))
                    OutlinedTextField(notes, { notes = it }, label = { Text("Notiz") }, minLines = 3, modifier = Modifier.fillMaxWidth().testTag("mt-notes"))
                    Row(Modifier.heightIn(min = 48.dp).clickable { saveCal = !saveCal }.testTag("mt-save"), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(saveCal, null)
                        Spacer(Modifier.width(4.dp))
                        Text("Auch in Google Kalender eintragen (öffnet den Browser)")
                    }
                    Text("Die Teilnehmer bekommen eine Einladung mit Zusagen/Absagen, wie aus Outlook oder Google.",
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    if (pickDate) {
        // DatePicker arbeitet in UTC-Mitternacht
        val cal = Calendar.getInstance().apply { timeInMillis = startMs }
        val utc = Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
            clear(); set(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)) }.timeInMillis
        val ds = rememberDatePickerState(initialSelectedDateMillis = utc)
        DatePickerDialog(onDismissRequest = { pickDate = false },
            confirmButton = { TextButton(onClick = {
                ds.selectedDateMillis?.let { sel ->
                    val u = Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = sel }
                    startMs = Calendar.getInstance().apply { timeInMillis = startMs
                        set(u.get(Calendar.YEAR), u.get(Calendar.MONTH), u.get(Calendar.DAY_OF_MONTH)) }.timeInMillis
                }
                pickDate = false
            }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("Abbrechen") } }) { DatePicker(ds) }
    }
    if (pickTime) {
        val cal = Calendar.getInstance().apply { timeInMillis = startMs }
        val ts = rememberTimePickerState(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), is24Hour = true)
        AlertDialog(onDismissRequest = { pickTime = false }, title = { Text("Uhrzeit") }, text = { TimePicker(ts) },
            confirmButton = { TextButton(onClick = {
                startMs = Calendar.getInstance().apply { timeInMillis = startMs; set(Calendar.HOUR_OF_DAY, ts.hour); set(Calendar.MINUTE, ts.minute) }.timeInMillis
                pickTime = false
            }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { pickTime = false }) { Text("Abbrechen") } })
    }
}

