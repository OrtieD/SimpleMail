package de.simplemail.tablet.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Kontakte (synchronisiert mit Mac/Windows, auf dem Tablet bearbeitbar) */
@Composable
fun ContactListPane(vm: AppViewModel, state: UiState, onMenu: (() -> Unit)?) {
    var q by rememberSaveable { mutableStateOf("") }
    val list = state.contacts.filter { c ->
        q.isBlank() || c.name.contains(q, true) || c.company.contains(q, true) || c.emails.any { it.contains(q, true) }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onMenu != null) IconButton(onClick = onMenu) { Icon(Icons.Filled.Menu, "Ordner") }
            Text("Kontakte", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f).padding(start = 12.dp))
            Text("${state.contacts.size}", Modifier.padding(end = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            androidx.compose.material3.Button(onClick = { vm.newContact() }, modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 8.dp).testTag("contact-new")) {
                Text("Neu")
            }
        }
        OutlinedTextField(q, { q = it }, singleLine = true, placeholder = { Text("Kontakt suchen") },
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 8.dp).testTag("contact-search"))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        if (list.isEmpty()) Text(if (state.contacts.isEmpty()) "Noch keine Kontakte – „Neu“ oder per Abgleich vom Mac/PC." else "Kein Treffer",
            Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(Modifier.fillMaxSize().testTag("contactlist")) {
            items(list, key = { it.id }) { c ->
                val sel = state.openContact == c.id
                Column(Modifier.fillMaxWidth().heightIn(min = 64.dp)
                    .background(if (sel) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surface)
                    .clickable { vm.openContact(c.id) }.padding(horizontal = 20.dp, vertical = 10.dp).testTag("contact-" + c.id)) {
                    Text(c.name.ifBlank { c.company.ifBlank { c.emails.firstOrNull().orEmpty() } }, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val sub = listOfNotNull(c.company.takeIf { it.isNotBlank() && c.name.isNotBlank() }, c.emails.firstOrNull()).joinToString(" · ")
                    if (sub.isNotEmpty()) Text(sub, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                HorizontalDivider(Modifier.padding(start = 20.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            }
        }
    }
}

@Composable
fun ContactDetail(vm: AppViewModel, state: UiState) {
    val isNew = state.openContact == AppViewModel.NEW_CONTACT
    val c = state.contacts.firstOrNull { it.id == state.openContact }
    if (c == null && !isNew) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLow), contentAlignment = Alignment.Center) {
            Text("Kein Kontakt ausgewählt", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    var editing by rememberSaveable(state.openContact) { mutableStateOf(isNew) }
    if (editing) { ContactEditor(vm, state, c, onDone = { editing = false }); return }
    c!!
    var askDelete by remember(c.id) { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(28.dp).testTag("contact-detail"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(c.name.ifBlank { c.company }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            TextButton(onClick = { editing = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("contact-edit")) { Text("Bearbeiten") }
            TextButton(onClick = { askDelete = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("contact-delete")) {
                Text("Löschen", color = MaterialTheme.colorScheme.error)
            }
        }
        if (c.company.isNotBlank() && c.name.isNotBlank()) Text(c.company, color = MaterialTheme.colorScheme.onSurfaceVariant)
        c.emails.forEach { e ->
            TextButton(onClick = { vm.composeTo(if (c.name.isBlank()) e else "${c.name} <$e>") }, modifier = Modifier.heightIn(min = 48.dp).testTag("contact-mail-$e")) {
                Text("✉ $e", fontSize = 16.sp)
            }
        }
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                c.phones.forEach { Text("☎ $it", fontSize = 16.sp) }
                val addr = listOf(c.street, listOf(c.zip, c.city).filter { it.isNotBlank() }.joinToString(" "), c.country).filter { it.isNotBlank() }
                if (addr.isNotEmpty()) Text(addr.joinToString("\n"), fontSize = 16.sp)
                if (c.notes.isNotBlank()) Text(c.notes, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (askDelete) androidx.compose.material3.AlertDialog(
        onDismissRequest = { askDelete = false },
        title = { Text("Kontakt löschen?") },
        text = { Text("„${c.name.ifBlank { c.company.ifBlank { c.emails.firstOrNull().orEmpty() } }}“ wird auch auf Mac und Windows gelöscht.") },
        confirmButton = { TextButton(onClick = { askDelete = false; vm.deleteContact(c.id) }, modifier = Modifier.testTag("contact-delete-yes")) {
            Text("Löschen", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { askDelete = false }) { Text("Abbrechen") } },
    )
}

/** Bearbeiten wie das Kontaktformular unter Windows (E-Mails/Telefone eine pro Zeile) */
@Composable
private fun ContactEditor(vm: AppViewModel, state: UiState, c: de.simplemail.tablet.logic.Contacts.Contact?, onDone: () -> Unit) {
    val pre = state.contactPrefill
    var name by rememberSaveable { mutableStateOf(c?.name ?: pre?.first.orEmpty()) }
    var company by rememberSaveable { mutableStateOf(c?.company.orEmpty()) }
    var emails by rememberSaveable { mutableStateOf(c?.emails?.joinToString("\n") ?: pre?.second.orEmpty()) }
    var phones by rememberSaveable { mutableStateOf(c?.phones?.joinToString("\n").orEmpty()) }
    var street by rememberSaveable { mutableStateOf(c?.street.orEmpty()) }
    var zip by rememberSaveable { mutableStateOf(c?.zip.orEmpty()) }
    var city by rememberSaveable { mutableStateOf(c?.city.orEmpty()) }
    var country by rememberSaveable { mutableStateOf(c?.country.orEmpty()) }
    var notes by rememberSaveable { mutableStateOf(c?.notes.orEmpty()) }
    val ok = name.isNotBlank() || company.isNotBlank() || emails.isNotBlank()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(28.dp).testTag("contact-editor"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (c == null) "Neuer Kontakt" else "Kontakt bearbeiten", style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            TextButton(onClick = { if (c == null) vm.openContact(null) else onDone() }, modifier = Modifier.heightIn(min = 48.dp).testTag("ce-cancel")) { Text("Abbrechen") }
            androidx.compose.material3.Button(onClick = {
                vm.saveContact(c?.id, name, company, emails.split('\n', ','), phones.split('\n'), street, zip, city, country, notes)
                onDone()
            }, enabled = ok, modifier = Modifier.heightIn(min = 48.dp).testTag("ce-save")) { Text("Speichern") }
        }
        OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("ce-name"))
        OutlinedTextField(company, { company = it }, label = { Text("Firma") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("ce-company"))
        OutlinedTextField(emails, { emails = it }, label = { Text("E-Mail (eine pro Zeile)") }, minLines = 2, modifier = Modifier.fillMaxWidth().testTag("ce-emails"),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Email))
        OutlinedTextField(phones, { phones = it }, label = { Text("Telefon (eine pro Zeile)") }, minLines = 2, modifier = Modifier.fillMaxWidth().testTag("ce-phones"),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Phone))
        OutlinedTextField(street, { street = it }, label = { Text("Straße") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("ce-street"))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(zip, { zip = it }, label = { Text("PLZ") }, singleLine = true, modifier = Modifier.weight(0.35f).testTag("ce-zip"))
            OutlinedTextField(city, { city = it }, label = { Text("Ort") }, singleLine = true, modifier = Modifier.weight(0.65f).testTag("ce-city"))
        }
        OutlinedTextField(country, { country = it }, label = { Text("Land") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("ce-country"))
        OutlinedTextField(notes, { notes = it }, label = { Text("Notiz") }, minLines = 3, modifier = Modifier.fillMaxWidth().testTag("ce-notes"))
        Text("Änderungen werden mit deinen anderen Geräten synchronisiert.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
