package de.simplemail.tablet.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Person
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.MailOutline
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.simplemail.tablet.BuildConfig
import de.simplemail.tablet.model.AccountColors
import de.simplemail.tablet.model.ComposeMode
import de.simplemail.tablet.model.FolderRole
import de.simplemail.tablet.model.MailFolder
import de.simplemail.tablet.model.MailHeader
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Ab dieser Breite (Querformat auf dem Tablet) drei Spalten, sonst zwei mit ausklappbarer Ordnerleiste */
val THREE_PANE_MIN = 900.dp

@Composable
fun SimpleMailApp(vm: AppViewModel) {
    SimpleMailTheme {
        val state by vm.state.collectAsStateWithLifecycle()
        val snackbar = remember { SnackbarHostState() }
        LaunchedEffect(state.error) {
            val e = state.error
            if (e != null) { snackbar.showSnackbar(e); vm.dismissError() }
        }
        LaunchedEffect(state.info) {
            val i = state.info
            if (i != null) { snackbar.showSnackbar(i); vm.dismissInfo() }
        }
        Scaffold(snackbarHost = { SnackbarHost(snackbar) }, containerColor = MaterialTheme.colorScheme.surface) { pad ->
            Box(Modifier.padding(pad).fillMaxSize()) {
                if (state.accounts.isEmpty()) {
                    EmptyStart(onAdd = { vm.showAccountDialog(true) })
                } else {
                    Panes(vm, state)
                }
            }
        }
        state.prefsTab?.let { SettingsDialog(vm, state, it) }
        if (state.showOutbox && state.outbox.isNotEmpty()) OutboxDialog(vm, state)
        state.meetingDialog?.let { MeetingDialog(vm, state, it) }
        if (state.accountDialog) {
            AccountDialog(vm, canCancel = state.accounts.isNotEmpty())
        }
        if (state.draft != null) ComposeDialog(vm, state)
        if (state.syncDialog) SyncDialog(vm, state)
        state.passwordFor?.let { PasswordDialog(vm, state, it) }
        state.snoozeFor?.let { SnoozeDialog(vm, it) }
        state.moveFor?.let { MoveDialog(vm, state, it) }
        if (state.logDialog) LogDialog(vm)
    }
}

@Composable
private fun EmptyStart(onAdd: () -> Unit) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Willkommen bei SimpleMail", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(12.dp))
        Text("Melde ein E-Mail-Konto an, um zu starten.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(24.dp))
        TextButton(onClick = onAdd, modifier = Modifier.heightIn(min = 48.dp)) { Text("Konto hinzufügen", fontSize = 18.sp) }
    }
}

@Composable
private fun Panes(vm: AppViewModel, state: UiState) {
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        // Hochformat: zwei Spalten (Vorgabe), auch wenn das Tablet breit genug wäre (Lenovo Pad Pro ~920 dp)
        val wide = maxWidth >= THREE_PANE_MIN && (maxWidth > maxHeight || state.portraitThree)
        val total = maxWidth
        // Spaltenbreiten mit Finger/Stift ziehbar (wie unter Windows); bleiben bei Drehung erhalten
        var folderW by rememberSaveable { mutableFloatStateOf(260f) }
        var listW by rememberSaveable { mutableFloatStateOf(380f) }
        if (wide) {
            Row(Modifier.fillMaxSize().testTag("layout-3")) {
                Box(Modifier.width(folderW.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceContainerLow)) {
                    FolderPane(vm, state, onPicked = {})
                }
                PaneDivider { d -> folderW = (folderW + d).coerceIn(200f, 360f) }
                Box(Modifier.width(listW.dp).fillMaxHeight()) { ListPane(vm, state, onMenu = null) }
                PaneDivider { d -> listW = (listW + d).coerceIn(300f, (total.value - folderW - 360f).coerceAtLeast(300f)) }
                Box(Modifier.weight(1f).fillMaxHeight()) { if (state.selection == Selection.ContactList) ContactDetail(vm, state) else ReadPane(vm, state) }
            }
        } else {
            val drawer = rememberDrawerState(DrawerValue.Closed)
            val scope = rememberCoroutineScope()
            ModalNavigationDrawer(
                drawerState = drawer,
                drawerContent = {
                    ModalDrawerSheet(Modifier.width(300.dp)) { FolderPane(vm, state, onPicked = { scope.launch { drawer.close() } }) }
                },
            ) {
                Row(Modifier.fillMaxSize().testTag("layout-2")) {
                    Box(Modifier.width(listW.coerceAtMost(total.value * 0.5f).dp).fillMaxHeight()) {
                        ListPane(vm, state, onMenu = { scope.launch { drawer.open() } })
                    }
                    PaneDivider { d -> listW = (listW + d).coerceIn(280f, total.value * 0.5f) }
                    Box(Modifier.weight(1f).fillMaxHeight()) { if (state.selection == Selection.ContactList) ContactDetail(vm, state) else ReadPane(vm, state) }
                }
            }
        }
    }
}

/** Trennlinie mit breiter Griff-Fläche (24 dp) für Finger und Stift */
@Composable
private fun PaneDivider(onDrag: (Float) -> Unit) {
    val density = LocalDensity.current
    val st = rememberDraggableState { px -> onDrag(with(density) { px.toDp().value }) }
    Box(
        Modifier.width(12.dp).fillMaxHeight().draggable(st, Orientation.Horizontal),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
    }
}

private fun roleIcon(role: FolderRole): ImageVector = when (role) {
    FolderRole.INBOX -> Icons.Filled.Email
    FolderRole.SENT -> Icons.AutoMirrored.Filled.Send
    FolderRole.DRAFTS -> Icons.Filled.Create
    FolderRole.TRASH -> Icons.Filled.Delete
    FolderRole.JUNK -> Icons.Filled.Warning
    FolderRole.ARCHIVE, FolderRole.ALL -> Icons.Filled.Star
    FolderRole.NONE -> Icons.AutoMirrored.Filled.List
}

@Composable
private fun FolderPane(vm: AppViewModel, state: UiState, onPicked: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize().testTag("folders"), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 12.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("SimpleMail", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                IconButton(onClick = { vm.showAccountDialog(true) }) { Icon(Icons.Filled.Add, "Konto hinzufügen") }
            }
        }
        item {
            FolderRow(
                icon = Icons.Filled.MailOutline, label = "Alle Posteingänge", depth = 0,
                unread = state.folders.values.sumOf { l -> l.filter { it.role == FolderRole.INBOX }.sumOf { it.unread } },
                selected = state.selection is Selection.AllInboxes, dot = null, tag = "side-all",
            ) { vm.select(Selection.AllInboxes); onPicked() }
        }
        // Zusätzlich je Konto ein eigener Posteingang (in der eingestellten Kontoreihenfolge)
        if (state.accounts.size > 1) state.accounts.forEach { a ->
            val inbox = state.folders[a.id]?.firstOrNull { it.role == FolderRole.INBOX } ?: return@forEach
            item(key = "inbox-" + a.id) {
                val sel = (state.selection as? Selection.InFolder)?.folder?.key == inbox.key
                FolderRow(Icons.Filled.MailOutline, a.name.ifBlank { a.email }, 1, inbox.unread, sel, parseColor(AccountColors.of(a)),
                    tag = "side-inbox-" + a.email, dropTarget = { keys -> vm.drop(keys, inbox) }) {
                    vm.select(Selection.InFolder(inbox)); onPicked()
                }
            }
        }
        if (state.outbox.isNotEmpty()) item {
            FolderRow(Icons.AutoMirrored.Filled.Send, "Postausgang", 0, state.outbox.size, false, null, tag = "side-outbox") { vm.showOutbox(true); onPicked() }
        }
        item {
            val now = System.currentTimeMillis()
            FolderRow(Icons.Filled.DateRange, "Später", 0, state.snoozes.count { it.until > now }, state.selection == Selection.Snoozed, null,
                tag = "side-snoozed") { vm.select(Selection.Snoozed); onPicked() }
        }
        item {
            FolderRow(Icons.Filled.DateRange, "Online-Meeting planen", 0, 0, false, null, tag = "side-meeting") {
                vm.openMeeting(AppViewModel.MeetingPrefill()); onPicked()
            }
        }
        item {
            FolderRow(Icons.Filled.Person, "Kontakte", 0, 0, state.selection == Selection.ContactList, null, tag = "side-contacts") {
                vm.select(Selection.ContactList); onPicked()
            }
        }
        item {
            FolderRow(Icons.Filled.Build, "Regeln", 0, 0, false, null, tag = "side-rules") { vm.openRules(true); onPicked() }
        }
        state.accounts.forEach { a ->
            item(key = "acc-" + a.id) {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(parseColor(AccountColors.of(a))))
                    Spacer(Modifier.width(8.dp))
                    Text(a.name.ifBlank { a.email }, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    IconButton(onClick = { vm.openSettings(a.id) }, modifier = Modifier.testTag("settings-" + a.email)) {
                        Icon(Icons.Filled.Settings, "Kontoeinstellungen", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            val list = state.folders[a.id].orEmpty()
            if (a.fromSync) {
                item(key = "pw-" + a.id) {
                    TextButton(onClick = { vm.askPassword(a.id) }, modifier = Modifier.padding(start = 28.dp).heightIn(min = 48.dp).testTag("needpw-" + a.email)) {
                        Text("Passwort eingeben …")
                    }
                }
            } else if (list.isEmpty()) {
                item(key = "load-" + a.id) { Text("Lädt …", Modifier.padding(start = 40.dp, top = 4.dp, bottom = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            items(list, key = { it.key }) { f ->
                val sel = (state.selection as? Selection.InFolder)?.folder?.key == f.key
                FolderRow(roleIcon(f.role), f.name, if (f.role == FolderRole.NONE) f.depth else 0, f.unread, sel, null, enabled = f.selectable,
                    tag = "folder-" + a.email + "|" + f.path, dropTarget = if (f.selectable) { keys -> vm.drop(keys, f) } else null) {
                    vm.select(Selection.InFolder(f)); onPicked()
                }
            }
        }
        item {
            Spacer(Modifier.height(12.dp))
            FolderRow(
                icon = Icons.Filled.Refresh, label = "Abgleich: " + if (state.syncEnabled) "an" else "aus", depth = 0, unread = 0,
                selected = false, dot = null,
            ) { vm.openSyncDialog(true) }
            if (state.syncEnabled) {
                Text(state.syncStatus, Modifier.padding(start = 56.dp, end = 16.dp), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        item {
            FolderRow(Icons.Filled.Settings, "Einstellungen", 0, 0, false, null, tag = "side-settings") { vm.openPrefs("accounts"); onPicked() }
        }
        item {
            FolderRow(Icons.Filled.Info, "Protokoll", 0, 0, false, null, tag = "side-log") { vm.openLog(true); onPicked() }
        }
        item {
            Text("Version ${BuildConfig.VERSION_NAME}", Modifier.padding(20.dp), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun FolderRow(icon: ImageVector, label: String, depth: Int, unread: Int, selected: Boolean, dot: Color?, enabled: Boolean = true,
                      tag: String? = null, dropTarget: ((List<String>) -> Unit)? = null, onClick: () -> Unit) {
    var hover by remember { mutableStateOf(false) }
    val drop = if (dropTarget == null) Modifier else Modifier.dragAndDropTarget(
        shouldStartDragAndDrop = { e -> e.toAndroidDragEvent().clipDescription?.label == DRAG_LABEL },
        target = remember(dropTarget) {
            object : DragAndDropTarget {
                override fun onEntered(event: DragAndDropEvent) { hover = true }
                override fun onExited(event: DragAndDropEvent) { hover = false }
                override fun onEnded(event: DragAndDropEvent) { hover = false }
                override fun onDrop(event: DragAndDropEvent): Boolean {
                    hover = false
                    @Suppress("UNCHECKED_CAST")
                    val keys = (event.toAndroidDragEvent().localState as? List<String>)
                        ?: event.toAndroidDragEvent().clipData?.getItemAt(0)?.text?.toString()?.split("\n")?.filter { it.isNotBlank() }
                        ?: return false
                    dropTarget(keys)
                    return true
                }
            }
        },
    )
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
            .then(drop)
            .background(when { hover -> MaterialTheme.colorScheme.primary.copy(alpha = 0.30f); selected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                else -> Color.Transparent })
            .clickable(enabled = enabled, onClick = onClick)
            .then(if (tag != null) Modifier.testTag(tag) else Modifier)
            .padding(start = (12 + depth * 16).dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(14.dp))
        if (dot != null) { Box(Modifier.size(8.dp).clip(CircleShape).background(dot)); Spacer(Modifier.width(8.dp)) }
        Text(label, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
        if (unread > 0) Text(unread.toString(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private val de = Locale.GERMANY

fun shortDate(ms: Long): String {
    if (ms <= 0) return ""
    val now = Calendar.getInstance()
    val c = Calendar.getInstance().apply { timeInMillis = ms }
    val pattern = when {
        now.get(Calendar.YEAR) == c.get(Calendar.YEAR) && now.get(Calendar.DAY_OF_YEAR) == c.get(Calendar.DAY_OF_YEAR) -> "HH:mm"
        now.get(Calendar.YEAR) == c.get(Calendar.YEAR) -> "d. MMM"
        else -> "dd.MM.yy"
    }
    return SimpleDateFormat(pattern, de).format(Date(ms))
}

fun longDate(ms: Long): String = if (ms <= 0) "" else SimpleDateFormat("EEEE, d. MMMM yyyy, HH:mm 'Uhr'", de).format(Date(ms))

