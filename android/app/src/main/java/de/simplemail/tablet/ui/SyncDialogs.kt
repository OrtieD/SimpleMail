package de.simplemail.tablet.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.simplemail.tablet.sync.SyncDoc

/** Abgleich mit Mac/Windows: Sync-Konto, Sync-Passwort, Status */
@Composable
fun SyncDialog(vm: AppViewModel, state: UiState) {
    Dialog(onDismissRequest = { vm.openSyncDialog(false) }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = MaterialTheme.shapes.extraLarge, modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth(0.9f).testTag("sync-dialog")) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("Abgleich mit Mac und Windows", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                SyncForm(vm, state, onClose = { vm.openSyncDialog(false) })
            }
        }
    }
}

/** Einstellungen des Abgleichs – im eigenen Fenster und im Reiter „Offline & Sync“ */
@Composable
fun SyncForm(vm: AppViewModel, state: UiState, onClose: (() -> Unit)?) {
    var enabled by rememberSaveable { mutableStateOf(state.syncEnabled || state.syncAccount.isBlank()) }
    var account by rememberSaveable { mutableStateOf(state.syncAccount.ifBlank { state.accounts.firstOrNull { !it.fromSync }?.email.orEmpty().lowercase() }) }
    var pass by rememberSaveable { mutableStateOf("") }
    var clearPass by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("Konten (ohne Passwörter), Signaturen, Farben, Regeln, Kontakte, Textbausteine und „Später“ werden über das " +
                    "gemeinsame Sync-Dokument geteilt. Die Einstellungen dieses Tablets bleiben nur hier.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Abgleich einschalten", Modifier.weight(1f))
                    Switch(enabled, { enabled = it }, modifier = Modifier.testTag("sync-enabled"))
                }
                Text("Postfach mit dem Sync-Dokument (dasselbe wie auf Mac/Windows)", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.accounts.filter { !it.fromSync }.forEach { a ->
                        FilterChip(selected = account == a.email.lowercase(), onClick = { account = a.email.lowercase() },
                            label = { Text(a.email) }, modifier = Modifier.heightIn(min = 48.dp).testTag("sync-acc-" + a.email.lowercase()))
                    }
                }
                OutlinedTextField(pass, { pass = it; clearPass = false },
                    label = { Text(if (state.syncHasPass) "Sync-Passwort (gesetzt – leer lassen = unverändert)" else "Sync-Passwort (wie auf Mac/Windows, falls dort gesetzt)") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth().testTag("sync-pass"))
                if (state.syncHasPass) {
                    TextButton(onClick = { clearPass = true; pass = "" }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(if (clearPass) "Sync-Passwort wird entfernt" else "Sync-Passwort entfernen")
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (state.syncBusy) { CircularProgressIndicator(Modifier.size(18.dp)); Spacer(Modifier.width(10.dp)) }
                    Text(state.syncStatus, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp, modifier = Modifier.testTag("sync-status"))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    if (onClose != null) TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp)) { Text("Schließen") }
                    else if (state.syncEnabled) TextButton(onClick = { vm.runSync(false) }, enabled = !state.syncBusy,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("sync-now")) { Text("Jetzt abgleichen") }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = { vm.configureSync(enabled, account, if (clearPass) "" else pass.ifEmpty { null }); pass = "" },
                        enabled = !state.syncBusy && account.isNotBlank(),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("sync-save"),
                    ) { Text(if (enabled) "Speichern und abgleichen" else "Speichern") }
                }
    }
}

/** Passwort für ein vom anderen Gerät übernommenes Konto */
@Composable
fun PasswordDialog(vm: AppViewModel, state: UiState, accountId: String) {
    val a = vm.accountOf(accountId) ?: return
    var pw by rememberSaveable(accountId) { mutableStateOf("") }
    Dialog(onDismissRequest = { if (!state.passwordBusy) vm.askPassword(null) }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = MaterialTheme.shapes.extraLarge, modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(0.9f).testTag("password-dialog")) {
            Column(Modifier.padding(28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("Passwort für ${a.email}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text("Dieses Konto kam vom Mac/Windows. Passwörter werden nie synchronisiert – bitte einmal hier eingeben.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                OutlinedTextField(pw, { pw = it }, label = { Text("Passwort bzw. App-Passwort") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth().testTag("pw-field"))
                state.passwordError?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("pw-error")) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    if (state.passwordBusy) { CircularProgressIndicator(Modifier.size(22.dp)); Spacer(Modifier.width(12.dp)) }
                    TextButton(onClick = { vm.askPassword(null) }, enabled = !state.passwordBusy, modifier = Modifier.heightIn(min = 48.dp)) { Text("Später") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = { vm.setPassword(a.id, pw) }, enabled = pw.isNotEmpty() && !state.passwordBusy,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("pw-save")) { Text("Anmelden") }
                }
            }
        }
    }
}

private val FIELD_NAMES = mapOf("username" to "Benutzername", "imapHost" to "IMAP-Server", "imapPort" to "IMAP-Port",
    "smtpHost" to "SMTP-Server", "smtpPort" to "SMTP-Port", "allowInvalidCerts" to "Zertifikatsprüfung")

/** Hinweis: Serverdaten wurden auf einem anderen Gerät geändert – nie automatisch übernommen */
@Composable
fun PendingBanner(vm: AppViewModel, p: SyncDoc.Pending) {
    Surface(color = Color(0xFFFFF3E0), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).testTag("pending-" + p.email)) {
        Column(Modifier.padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 4.dp)) {
            Text("Serverdaten für ${p.email} wurden auf einem anderen Gerät geändert:", color = Color(0xFF8A4B00), fontSize = 14.sp)
            p.current.forEach { (f, old) ->
                Text("${FIELD_NAMES[f] ?: f}: $old → ${p.proposed.opt(f)}", color = Color(0xFF8A4B00), fontSize = 13.sp)
            }
            Row {
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { vm.resolvePending(p.email, false) }, modifier = Modifier.heightIn(min = 48.dp).testTag("pending-no")) { Text("Ablehnen") }
                TextButton(onClick = { vm.resolvePending(p.email, true) }, modifier = Modifier.heightIn(min = 48.dp).testTag("pending-yes")) { Text("Übernehmen") }
            }
        }
    }
}
