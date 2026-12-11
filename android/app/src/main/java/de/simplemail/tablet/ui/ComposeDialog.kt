package de.simplemail.tablet.ui

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.simplemail.tablet.model.AccountColors
import de.simplemail.tablet.model.ComposeMode
import de.simplemail.tablet.model.Draft
import de.simplemail.tablet.model.DraftAttachment

/** Schreibfenster: auf dem Tablet bildschirmfüllend, große Felder für Finger, Stift und Handschrift */
@Composable
fun ComposeDialog(vm: AppViewModel, state: UiState) {
    val d = state.draft ?: return
    val ctx = LocalContext.current
    val initial = remember(d.mode, d.inReplyTo, d.draftRef) { d }
    var showCc by rememberSaveable { mutableStateOf(d.cc.isNotBlank() || d.bcc.isNotBlank()) }
    var askDiscard by remember { mutableStateOf(false) }
    var fromMenu by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        val cur = vm.state.value.draft ?: return@rememberLauncherForActivityResult
        val added = uris.map { uri ->
            var name = "anhang"; var size = -1L
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) { name = c.getString(0) ?: name; size = if (c.isNull(1)) -1 else c.getLong(1) }
            }
            val mime = ctx.contentResolver.getType(uri) ?: "application/octet-stream"
            DraftAttachment(name, mime, size) { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0) }
        }
        vm.updateDraft(cur.copy(attachments = cur.attachments + added))
    }
    fun close() {
        val changed = d.to != initial.to || d.cc != initial.cc || d.bcc != initial.bcc || d.subject != initial.subject || d.body != initial.body ||
            d.attachments.size != initial.attachments.size || d.accountId != initial.accountId
        if (changed && !state.sending) askDiscard = true else vm.closeDraft()
    }
    val title = when (d.mode) {
        ComposeMode.NEW -> if (d.draftRef != null) "Entwurf" else "Neue E-Mail"
        ComposeMode.REPLY, ComposeMode.REPLY_ALL -> "Antworten"
        ComposeMode.FORWARD -> "Weiterleiten"
    }
    Dialog(onDismissRequest = { close() }, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Surface(Modifier.fillMaxWidth(0.94f).fillMaxSize(0.94f).imePadding().testTag("composer"), shape = MaterialTheme.shapes.extraLarge) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { close() }, modifier = Modifier.testTag("compose-close")) { Icon(Icons.Filled.Close, "Schließen") }
                    Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f).padding(start = 8.dp))
                    SnippetButton(vm) { text ->
                        val cut = d.body.indexOf("\n\n-- \n")
                        vm.updateDraft(d.copy(body = if (cut >= 0) d.body.substring(0, cut).trimEnd() + "\n" + text + d.body.substring(cut)
                            else d.body.trimEnd().let { if (it.isEmpty()) text else it + "\n" + text }))
                    }
                    TextButton(onClick = { picker.launch(arrayOf("*/*")) }, modifier = Modifier.heightIn(min = 48.dp).testTag("compose-attach")) { Text("Anhang") }
                    TextButton(onClick = { vm.saveDraft(close = false) }, enabled = !state.sending,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("compose-save")) { Text("Entwurf speichern") }
                    Spacer(Modifier.width(8.dp))
                    if (state.sending) CircularProgressIndicator(Modifier.size(24.dp).padding(end = 8.dp))
                    Button(onClick = { vm.send() }, enabled = !state.sending, modifier = Modifier.heightIn(min = 48.dp).padding(end = 8.dp).testTag("compose-send")) {
                        Text("Senden")
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                if (state.accounts.size > 1) {
                    val acc = state.accounts.firstOrNull { it.id == d.accountId }
                    Box {
                        FieldRow("Von") {
                            TextButton(onClick = { fromMenu = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text(acc?.let { if (it.name.isNotBlank()) "${it.name} <${it.email}>" else it.email } ?: "")
                            }
                        }
                        DropdownMenu(expanded = fromMenu, onDismissRequest = { fromMenu = false }) {
                            state.accounts.forEach { a ->
                                DropdownMenuItem(text = { Text(if (a.name.isNotBlank()) "${a.name} <${a.email}>" else a.email) }, onClick = {
                                    fromMenu = false
                                    // Signatur des neuen Kontos übernehmen
                                    val old = state.accounts.firstOrNull { it.id == d.accountId }?.signatureBlock().orEmpty()
                                    val body = if (old.isNotEmpty() && d.body.contains(old)) d.body.replace(old, a.signatureBlock()) else d.body
                                    vm.updateDraft(d.copy(accountId = a.id, body = body))
                                }, leadingIcon = { Box(Modifier.size(10.dp).padding(0.dp)) { androidx.compose.foundation.Canvas(Modifier.size(10.dp)) { drawCircle(parseColor(AccountColors.of(a))) } } })
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                }
                AddressField(vm, "An", d.to, "compose-to") { vm.updateDraft(d.copy(to = it)) }
                if (showCc) {
                    AddressField(vm, "Cc", d.cc, "compose-cc") { vm.updateDraft(d.copy(cc = it)) }
                    AddressField(vm, "Bcc", d.bcc, "compose-bcc") { vm.updateDraft(d.copy(bcc = it)) }
                } else {
                    TextButton(onClick = { showCc = true }, modifier = Modifier.padding(start = 12.dp).heightIn(min = 48.dp)) { Text("Cc/Bcc hinzufügen") }
                }
                FieldRow("Betreff") {
                    PlainField(d.subject, { vm.updateDraft(d.copy(subject = it)) }, Modifier.weight(1f).testTag("compose-subject"))
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                if (d.attachments.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        d.attachments.forEachIndexed { i, a ->
                            InputChip(selected = false, onClick = {}, label = { Text(a.name + if (a.size > 0) " · " + sizeText(a.size) else "") },
                                trailingIcon = {
                                    IconButton(onClick = { vm.updateDraft(d.copy(attachments = d.attachments.filterIndexed { j, _ -> j != i })) }, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Filled.Close, "Entfernen", Modifier.size(16.dp))
                                    }
                                }, modifier = Modifier.heightIn(min = 48.dp).testTag("compose-att-" + a.name))
                        }
                    }
                }
                PlainField(d.body, { vm.updateDraft(d.copy(body = it)) }, Modifier.fillMaxWidth().weight(1f).padding(horizontal = 8.dp).testTag("compose-body"), singleLine = false)
            }
        }
    }
    if (askDiscard) {
        // Wie Windows: Verwerfen / Abbrechen / Speichern
        AlertDialog(
            onDismissRequest = { askDiscard = false },
            title = { Text("Als Entwurf speichern?") },
            text = { Text(if (d.draftRef != null) "Der Entwurf wurde geändert. Sollen die Änderungen gespeichert werden?"
                else "Die E-Mail wurde noch nicht gesendet. Im Ordner „Entwürfe“ speichern, um sie später weiterzuschreiben?") },
            confirmButton = { Button(onClick = { askDiscard = false; vm.saveDraft(close = true) }, modifier = Modifier.heightIn(min = 48.dp).testTag("discard-save")) { Text("Speichern") } },
            dismissButton = {
                Row {
                    TextButton(onClick = { askDiscard = false; vm.closeDraft() }, modifier = Modifier.heightIn(min = 48.dp).testTag("discard-yes")) {
                        Text(if (d.draftRef != null) "Änderungen verwerfen" else "Verwerfen", color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = { askDiscard = false }, modifier = Modifier.heightIn(min = 48.dp).testTag("discard-cancel")) { Text("Abbrechen") }
                }
            },
        )
    }
}

@Composable
private fun FieldRow(label: String, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.widthIn(min = 72.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        content()
    }
}

/** Adressfeld mit Vorschlägen aus Kontakten und bekannten Absendern (wie Windows) */
@Composable
private fun AddressField(vm: AppViewModel, label: String, value: String, tag: String, onChange: (String) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    FieldRow(label) {
        PlainField(value, onChange, Modifier.weight(1f).testTag(tag).onFocusChanged { focused = it.isFocused }, keyboard = KeyboardType.Email)
    }
    val sugg = if (focused) remember(value) { vm.suggestions(value) } else emptyList()
    sugg.forEach { sg ->
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { onChange(de.simplemail.tablet.logic.Contacts.complete(value, sg)) }
            .padding(start = 96.dp, end = 16.dp).testTag("sugg-" + sg.email), verticalAlignment = Alignment.CenterVertically) {
            if (sg.name.isNotBlank()) Text(sg.name, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(end = 10.dp))
            Text(sg.email, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
}

@Composable
private fun PlainField(value: String, onChange: (String) -> Unit, modifier: Modifier, singleLine: Boolean = true, keyboard: KeyboardType = KeyboardType.Text) {
    TextField(
        value = value, onValueChange = onChange, modifier = modifier, singleLine = singleLine,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
        ),
    )
}


/** Textbaustein einfügen (wie Windows: Bausteine aus den Einstellungen) */
@Composable
private fun SnippetButton(vm: AppViewModel, onPick: (String) -> Unit) {
    val list = remember { vm.section("snippets").let { o -> o.keys().asSequence().mapNotNull { o.optJSONObject(it) }.filter { !it.optBoolean("deleted") }
        .sortedBy { it.optString("title").lowercase() }.toList() } }
    if (list.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("compose-snippet")) { Text("Baustein") }
        androidx.compose.material3.DropdownMenu(open, { open = false }) {
            list.forEach { s ->
                androidx.compose.material3.DropdownMenuItem(text = { Text(s.optString("title").ifBlank { "(ohne Titel)" }) },
                    onClick = { open = false; onPick(s.optString("text")) }, modifier = Modifier.testTag("snip-" + s.optString("id")))
            }
        }
    }
}
