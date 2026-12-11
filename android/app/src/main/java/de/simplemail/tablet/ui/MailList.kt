package de.simplemail.tablet.ui

import android.content.ClipData
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.draganddrop.dragAndDropSource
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropTransferData
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.simplemail.tablet.logic.Smart
import de.simplemail.tablet.model.AccountColors
import de.simplemail.tablet.model.ComposeMode
import de.simplemail.tablet.model.MailHeader

/** Kennung für gezogene Mails (lange drücken und auf einen Ordner ziehen) */
const val DRAG_LABEL = "simplemail-mails"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListPane(vm: AppViewModel, state: UiState, onMenu: (() -> Unit)?) {
    if (state.selection == Selection.ContactList) { ContactListPane(vm, state, onMenu); return }
    val title = when (val s = state.selection) {
        Selection.AllInboxes -> "Alle Posteingänge"
        Selection.Snoozed -> "Später"
        Selection.ContactList -> "Kontakte"
        is Selection.InFolder -> if (s.folder.role == de.simplemail.tablet.model.FolderRole.INBOX && state.accounts.size > 1)
            vm.accountOf(s.folder.accountId)?.let { it.name.ifBlank { it.email } } ?: s.folder.name else s.folder.name
    }
    Column(Modifier.fillMaxSize()) {
        if (state.selectMode || state.selected.isNotEmpty()) SelectionBar(vm, state) else Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onMenu != null) IconButton(onClick = onMenu) { Icon(Icons.Filled.Menu, "Ordner") }
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f).padding(start = 12.dp).testTag("list-title"), maxLines = 1, overflow = TextOverflow.Ellipsis)
            IconButton(onClick = { vm.refreshAll() }) { Icon(Icons.Filled.Refresh, "Aktualisieren") }
            TextButton(onClick = { vm.startSelect() }, modifier = Modifier.heightIn(min = 48.dp).testTag("list-select")) { Text("Auswählen") }
            Button(onClick = { vm.compose(ComposeMode.NEW) }, modifier = Modifier.heightIn(min = 48.dp).padding(start = 4.dp, end = 4.dp).testTag("compose-new")) {
                Icon(Icons.Filled.Create, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Neu")
            }
        }
        SearchBar(vm, state)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        state.pending.forEach { p -> PendingBanner(vm, p) }
        if (state.offline) {
            Text("Offline – gespeicherte Mails werden angezeigt", Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow)
                .padding(horizontal = 20.dp, vertical = 8.dp).testTag("offline"), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (state.searchResults != null) {
            Row(Modifier.fillMaxWidth().background(Color(0xFFFFF8D6)).padding(start = 20.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${state.searchResults.size} Treffer auf dem Server", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                TextButton(onClick = { vm.clearSearch() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Suche beenden") }
            }
        }
        val items = vm.items(state)
        PullToRefreshBox(isRefreshing = state.loadingList, onRefresh = { vm.loadList() }, modifier = Modifier.fillMaxSize()) {
            if (!state.loadingList && items.isEmpty()) {
                Text(if (state.selection == Selection.Snoozed) "Keine zurückgestellten E-Mails" else "Keine E-Mails",
                    Modifier.align(Alignment.Center), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            LazyColumn(Modifier.fillMaxSize().testTag("maillist")) {
                items(items, key = { if (it is ListItem.Mail) it.h.key else "group-" + (it as ListItem.Group).cat }) { item ->
                    when (item) {
                        is ListItem.Group -> GroupRow(vm, item)
                        is ListItem.Mail -> SwipeRow(vm, state, item.h)
                    }
                    HorizontalDivider(Modifier.padding(start = 20.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                }
            }
        }
    }
}

@Composable
private fun SearchBar(vm: AppViewModel, state: UiState) {
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = state.search, onValueChange = { vm.setSearch(it) }, singleLine = true,
            placeholder = { Text("Suchen") }, leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = { if (state.search.isNotEmpty()) IconButton(onClick = { vm.clearSearch() }) { Icon(Icons.Filled.Clear, "Suche leeren") } },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { vm.searchServer() }),
            modifier = Modifier.weight(1f).testTag("search"),
        )
        if (state.search.trim().length >= 2) {
            if (state.searching) CircularProgressIndicator(Modifier.padding(horizontal = 12.dp).size(22.dp))
            else TextButton(onClick = { vm.searchServer() }, modifier = Modifier.heightIn(min = 48.dp).testTag("search-server")) { Text("Server") }
        }
    }
}

/** Leiste der Mehrfachauswahl mit Sammelaktionen */
@Composable
private fun SelectionBar(vm: AppViewModel, state: UiState) {
    val sel = vm.selectedHeaders()
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)).padding(horizontal = 4.dp, vertical = 4.dp)
        .testTag("selection-bar")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.clearSelection() }, modifier = Modifier.testTag("sel-close")) { Icon(Icons.Filled.Close, "Auswahl beenden") }
            Text(if (state.selected.isEmpty()) "Mails antippen zum Auswählen" else "${state.selected.size} ausgewählt",
                fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            TextButton(onClick = { vm.selectAll() }, modifier = Modifier.heightIn(min = 48.dp).testTag("sel-all")) { Text("Alle auswählen") }
            TextButton(onClick = { vm.clearSelection() }, modifier = Modifier.heightIn(min = 48.dp).testTag("sel-done")) { Text("Fertig") }
        }
        // Alle Aktionen sichtbar (umbrechend statt seitlich zu scrollen)
        if (sel.isNotEmpty()) androidx.compose.foundation.layout.FlowRow(verticalArrangement = Arrangement.Center) {
            MailActions(vm, state, sel, prefix = "sel")
        }
    }
}

/** Gemeinsame Aktionen für Lesebereich und Mehrfachauswahl */
@Composable
fun MailActions(vm: AppViewModel, state: UiState, list: List<MailHeader>, prefix: String) {
    val allRead = list.all { it.seen }
    val allFlagged = list.all { it.flagged }
    val snoozed = list.isNotEmpty() && list.all { vm.snoozedUntil(it, state) != null }
    ActionText("Archiv", "$prefix-archive") { vm.archive(list) }
    ActionText("Löschen", "$prefix-delete") { vm.delete(list) }
    if (snoozed) ActionText("Zurück in den Posteingang", "$prefix-unsnooze") { vm.unsnooze(list) }
    else ActionText("Später", "$prefix-snooze") { vm.askSnooze(list) }
    ActionText("Verschieben", "$prefix-move") { vm.askMove(list) }
    ActionText(if (allRead) "Ungelesen" else "Gelesen", "$prefix-read") { vm.setRead(list, !allRead) }
    ActionText(if (allFlagged) "Markierung weg" else "Markieren", "$prefix-flag") { vm.setFlagged(list, !allFlagged) }
    SpamAction(vm, list, prefix)
    var menu by remember { mutableStateOf(false) }
    Box {
        ActionText("Einsortieren …", "$prefix-cat") { menu = true }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            Smart.CATEGORIES.forEach { (id, t) ->
                DropdownMenuItem(text = { Text("Absender immer in „$t“") }, onClick = { menu = false; vm.setSenderCategory(list, id) },
                    modifier = Modifier.testTag("$prefix-cat-$id"))
            }
        }
    }
}

/** Spam: im Spam-Ordner „Kein Spam“, sonst Menü mit Spam-Ordner und Absender/Domain sperren (wie spamMenuItems in Windows) */
@Composable
private fun SpamAction(vm: AppViewModel, list: List<MailHeader>, prefix: String) {
    if (list.isEmpty()) return
    if (list.all { vm.isJunkMail(it) }) { ActionText("Kein Spam", "$prefix-notspam") { vm.markNotSpam(list) }; return }
    var menu by remember { mutableStateOf(false) }
    val addrs = list.map { it.fromAddress.lowercase() }.distinct()
    val a = addrs.singleOrNull()
    val d = a?.let { "@" + it.substringAfter('@') }
    val freemail = a != null && Regex("@(gmail|googlemail|web|gmx|t-online|outlook|hotmail|live|yahoo|icloud|me|aol|freenet|posteo|mailbox)\\.").containsMatchIn(a)
    Box {
        ActionText("Spam …", "$prefix-spam") { menu = true }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("In den Spam-Ordner") }, onClick = { menu = false; vm.markSpam(list, null) }, modifier = Modifier.testTag("$prefix-spam-move"))
            if (a != null && a.contains('@')) DropdownMenuItem(text = { Text("Absender $a sperren") }, onClick = { menu = false; vm.markSpam(list, a) },
                modifier = Modifier.testTag("$prefix-spam-block"))
            if (d != null && a.contains('@') && !freemail) DropdownMenuItem(text = { Text("Alle von $d sperren") }, onClick = { menu = false; vm.markSpam(list, d) },
                modifier = Modifier.testTag("$prefix-spam-domain"))
        }
    }
}

@Composable
private fun ActionText(label: String, tag: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.heightIn(min = 48.dp).testTag(tag)) { Text(label) }
}

@Composable
private fun GroupRow(vm: AppViewModel, g: ListItem.Group) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).background(MaterialTheme.colorScheme.surfaceContainerLow)
        .clickable { vm.toggleGroup(g.cat) }.padding(start = 16.dp, end = 16.dp).testTag("group-" + g.cat),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(if (g.expanded) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(10.dp))
        Text(Smart.title(g.cat), Modifier.weight(1f), fontWeight = if (g.unread > 0) FontWeight.SemiBold else FontWeight.Normal, fontSize = 16.sp)
        if (g.unread > 0) Text("${g.unread} neu · ", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Text(g.count.toString(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Wischen nach rechts = Archivieren, nach links = Löschen (wie im Plan) */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeRow(vm: AppViewModel, state: UiState, h: MailHeader) {
    val st = rememberSwipeToDismissBoxState()
    SwipeToDismissBox(
        state = st,
        backgroundContent = {
            val dir = st.dismissDirection
            if (dir == SwipeToDismissBoxValue.Settled) return@SwipeToDismissBox
            val (color, text) = if (dir == SwipeToDismissBoxValue.EndToStart) Color(0xFFE5484D) to "Löschen" else Color(0xFF2E9E5B) to "Archivieren"
            Box(Modifier.fillMaxSize().background(color).padding(horizontal = 24.dp),
                contentAlignment = if (dir == SwipeToDismissBoxValue.EndToStart) Alignment.CenterEnd else Alignment.CenterStart) {
                Text(text, color = Color.White, fontWeight = FontWeight.SemiBold)
            }
        },
        onDismiss = { v ->
            if (v == SwipeToDismissBoxValue.EndToStart) vm.delete(listOf(h)) else if (v == SwipeToDismissBoxValue.StartToEnd) vm.archive(listOf(h))
        },
        gesturesEnabled = state.selected.isEmpty() && !state.selectMode,
    ) {
        MailRow(vm, state, h)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MailRow(vm: AppViewModel, state: UiState, h: MailHeader) {
    val acc = vm.accountOf(h.accountId)
    val selected = h.key in state.selected
    val open = state.openMail?.key == h.key
    val until = vm.snoozedUntil(h, state)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 76.dp)
            .background(when { selected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.18f).compositeOver(MaterialTheme.colorScheme.surface)
                open -> MaterialTheme.colorScheme.primary.copy(alpha = 0.12f).compositeOver(MaterialTheme.colorScheme.surface)
                else -> MaterialTheme.colorScheme.surface })
            // Lange drücken und ziehen: auf einen Ordner verschieben (bei Auswahl alle ausgewählten)
            .dragAndDropSource { _ ->
                val keys = if (selected) state.selected.toList() else listOf(h.key)
                DragAndDropTransferData(ClipData.newPlainText(DRAG_LABEL, keys.joinToString("\n")), localState = keys)
            }
            .clickable { if (state.selectMode || state.selected.isNotEmpty()) vm.toggleSelect(h) else if (vm.isDraftFolder(h)) vm.openDraft(h) else vm.open(h) }.testTag("mail-" + h.uid),
    ) {
        // Kontofarbe als Streifen links (wie Mac/Windows)
        Box(Modifier.width(4.dp).height(76.dp).background(if (state.accounts.size > 1) parseColor(AccountColors.of(acc)) else Color.Transparent))
        // Auswahlkreis: antippen = auswählen (Mehrfachauswahl)
        Box(Modifier.width(44.dp).height(76.dp).clickable { vm.toggleSelect(h) }.testTag("select-" + h.uid), contentAlignment = Alignment.Center) {
            when {
                selected -> Box(Modifier.size(22.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Check, "ausgewählt", Modifier.size(16.dp), tint = Color.White)
                }
                state.selectMode || state.selected.isNotEmpty() -> Box(Modifier.size(22.dp).clip(CircleShape).background(MaterialTheme.colorScheme.outlineVariant))
                !h.seen -> Box(Modifier.size(12.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary).semantics { contentDescription = "ungelesen" })
                else -> Box(Modifier.size(22.dp).clip(CircleShape).background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)))
            }
        }
        Column(Modifier.weight(1f).padding(top = 12.dp, bottom = 12.dp, end = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(h.sender, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontWeight = if (h.seen) FontWeight.Normal else FontWeight.SemiBold, fontSize = 16.sp)
                if (h.flagged) Icon(Icons.Filled.Star, "markiert", Modifier.size(16.dp).padding(end = 2.dp), tint = Color(0xFFF5A623))
                Text(if (until != null) "⏰ " + shortDate(until) else shortDate(h.date), style = MaterialTheme.typography.labelMedium,
                    color = if (until != null) Color(0xFF8A4B00) else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(3.dp))
            Text(h.subject, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp,
                fontWeight = if (h.seen) FontWeight.Normal else FontWeight.SemiBold,
                color = if (h.seen) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
        }
    }
}
