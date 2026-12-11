package de.simplemail.tablet.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.simplemail.tablet.logic.Snoozes
import de.simplemail.tablet.model.FolderRole
import de.simplemail.tablet.model.MailHeader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
private fun DialogFrame(tag: String, onDismiss: () -> Unit, maxW: Int = 520, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = MaterialTheme.shapes.extraLarge, modifier = Modifier.widthIn(max = maxW.dp).fillMaxWidth(0.9f).testTag(tag)) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
        }
    }
}

/** „Später“ – Auswahl wie snoozeOptions() unter Windows */
@Composable
fun SnoozeDialog(vm: AppViewModel, list: List<MailHeader>) {
    val fmt = SimpleDateFormat("EEE, d. MMM, HH:mm", Locale.GERMANY)
    DialogFrame("snooze-dialog", { vm.closeSnooze() }) {
        Text(if (list.size == 1) "Später erinnern" else "${list.size} E-Mails später erinnern", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.heightIn(min = 4.dp))
        Snoozes.options().forEachIndexed { i, (title, t) ->
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { vm.snooze(list, t) }.padding(horizontal = 8.dp).testTag("snooze-$i"),
                verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), fontSize = 17.sp)
                Text(fmt.format(Date(t)), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { vm.closeSnooze() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Abbrechen") }
        }
    }
}

/** Zielordner wählen – alle Konten (Verschieben in ein anderes Konto möglich) */
@Composable
fun MoveDialog(vm: AppViewModel, state: UiState, list: List<MailHeader>) {
    DialogFrame("move-dialog", { vm.askMove(emptyList()) }, maxW = 560) {
        Text(if (list.size == 1) "Verschieben nach …" else "${list.size} E-Mails verschieben nach …", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        LazyColumn(Modifier.heightIn(max = 520.dp)) {
            state.accounts.filter { state.folders[it.id] != null }.forEach { a ->
                item(key = "h-" + a.id) {
                    Text(a.name.ifBlank { a.email }, Modifier.padding(top = 12.dp, bottom = 4.dp, start = 8.dp), style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(state.folders[a.id].orEmpty().filter { it.selectable && it.role != FolderRole.DRAFTS && it.role != FolderRole.SENT }, key = { it.key }) { f ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { vm.moveTo(list, f) }
                        .padding(start = (8 + (if (f.role == FolderRole.NONE) f.depth else 0) * 16).dp).testTag("move-" + f.path),
                        verticalAlignment = Alignment.CenterVertically) { Text(f.name, fontSize = 16.sp) }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { vm.askMove(emptyList()) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Abbrechen") }
        }
    }
}


/** Regeln aus dem Abgleich anzeigen und jetzt anwenden (bearbeitet werden sie auf Mac/Windows) */
/** Fehlerprotokoll ansehen und per Mail/Messenger teilen */
@Composable
fun LogDialog(vm: AppViewModel) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val text = remember { de.simplemail.tablet.data.DiagLog.read().ifBlank { "Keine Einträge." } }
    DialogFrame("log-dialog", { vm.openLog(false) }, maxW = 760) {
        Text("Protokoll", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Text("Technische Meldungen ohne Passwörter und Mailinhalte – zum Weitergeben bei Problemen.", fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        androidx.compose.foundation.text.selection.SelectionContainer {
            Text(text.takeLast(20_000), Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()).testTag("log-text"), fontSize = 12.sp)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { de.simplemail.tablet.data.DiagLog.clear(); vm.openLog(false) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Leeren") }
            TextButton(onClick = {
                val i = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(android.content.Intent.EXTRA_SUBJECT, "SimpleMail Tablet – Protokoll").putExtra(android.content.Intent.EXTRA_TEXT, text.takeLast(50_000))
                runCatching { ctx.startActivity(android.content.Intent.createChooser(i, "Protokoll teilen")) }
            }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Teilen") }
            TextButton(onClick = { vm.openLog(false) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Schließen") }
        }
    }
}
