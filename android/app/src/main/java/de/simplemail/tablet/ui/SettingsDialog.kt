package de.simplemail.tablet.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.simplemail.tablet.BuildConfig
import de.simplemail.tablet.data.Providers
import de.simplemail.tablet.model.Account
import de.simplemail.tablet.model.AccountColors
import de.simplemail.tablet.model.Security
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Reiter wie unter Windows (ohne Kalender – auf dem Tablet bewusst weggelassen) */
private val TABS = listOf(
    "accounts" to "Konten", "snippets" to "Textbausteine", "rules" to "Regeln",
    "privacy" to "Darstellung & Datenschutz", "offline" to "Offline & Sync", "about" to "Über & Protokoll",
)
private val FIELD_OPTS = listOf("from" to "Absender", "to" to "Empfänger (An, Kopie, Verteiler)", "subject" to "Betreff",
    "any" to "Absender, Empfänger oder Betreff")
private val OP_OPTS = listOf("contains" to "enthält", "notContains" to "enthält nicht", "equals" to "ist gleich",
    "startsWith" to "beginnt mit", "endsWith" to "endet mit")

/** Einstellungen im ganzen Fenster: links Reiter, rechts Inhalt */
@Composable
fun SettingsDialog(vm: AppViewModel, state: UiState, tab: String) {
    Dialog(onDismissRequest = { vm.openPrefs(null) }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize().testTag("settings-dialog"), color = MaterialTheme.colorScheme.surface) {
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.width(260.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceContainerLow).padding(vertical = 16.dp)) {
                    Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { vm.openPrefs(null) }, modifier = Modifier.testTag("prefs-close")) { Icon(Icons.Filled.Close, "Schließen") }
                        Text("Einstellungen", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.heightIn(min = 12.dp))
                    TABS.forEach { (id, label) ->
                        val sel = id == tab
                        Text(label, Modifier.fillMaxWidth().padding(horizontal = 8.dp).heightIn(min = 52.dp).clip(RoundedCornerShape(10.dp))
                            .background(if (sel) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else Color.Transparent)
                            .clickable { vm.openPrefs(id) }.testTag("ptab-$id").padding(horizontal = 16.dp, vertical = 15.dp),
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
                    }
                }
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    when (tab) {
                        "accounts" -> AccountsTab(vm, state)
                        "snippets" -> SnippetsTab(vm, state)
                        "rules" -> RulesTab(vm, state)
                        "privacy" -> PrivacyTab(vm, state)
                        "offline" -> Page { SyncForm(vm, state, onClose = null); OfflineBlock(vm, state) }
                        else -> Page { AboutBlock(vm) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Page(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(28.dp), verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
}

/** Liste links (Konten, Bausteine, Regeln) und Bearbeiten rechts */
@Composable
private fun Split(list: @Composable ColumnScope.() -> Unit, detail: @Composable ColumnScope.() -> Unit) {
    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(280.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(12.dp), content = list)
        Box(Modifier.width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
        Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp), content = detail)
    }
}

@Composable
private fun ListEntry(label: String, sub: String?, selected: Boolean, tag: String, dot: Color? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(10.dp))
        .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else Color.Transparent)
        .clickable(onClick = onClick).testTag(tag).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (dot != null) { Box(Modifier.size(10.dp).clip(CircleShape).background(dot)); Spacer(Modifier.width(10.dp)) }
        Column(Modifier.weight(1f)) {
            Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
            if (!sub.isNullOrBlank()) Text(sub, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Hint(text: String) = Text(text, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Msg(state: UiState) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (state.prefsBusy) { CircularProgressIndicator(Modifier.size(20.dp)); Spacer(Modifier.width(10.dp)) }
        state.prefsMsg?.let { Text(it, Modifier.testTag("prefs-msg"), color = MaterialTheme.colorScheme.primary) }
    }
}

/** Auswahlfeld (Stift/Finger: großer Knopf, Liste klappt auf) */
@Composable
fun Picker(options: List<Pair<String, String>>, value: String, tag: String, modifier: Modifier = Modifier, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.heightIn(min = 48.dp).testTag(tag)) {
            Text(options.firstOrNull { it.first == value }?.second ?: value.ifBlank { "–" }, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        DropdownMenu(open, { open = false }) {
            options.forEach { (v, l) ->
                DropdownMenuItem(text = { Text(l) }, onClick = { open = false; onPick(v) }, modifier = Modifier.testTag("$tag-opt-$v"))
            }
        }
    }
}

@Composable
private fun CheckRow(label: String, checked: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    Row(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp)).clickable { onChange(!checked) }.testTag(tag).padding(end = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, null)
        Text(label)
    }
}

// ------------------------------------------------------------------ Konten

@Composable
private fun AccountsTab(vm: AppViewModel, state: UiState) {
    val acc = state.settingsFor?.let { id -> state.accounts.firstOrNull { it.id == id } }
    Split(
        list = {
            state.accounts.forEach { a ->
                ListEntry(a.name.ifBlank { a.email }, a.email, a.id == acc?.id, "pacc-" + a.email, parseColor(AccountColors.of(a))) { vm.selectPrefsAccount(a.id) }
            }
            TextButton(onClick = { vm.showAccountDialog(true) }, modifier = Modifier.heightIn(min = 48.dp).testTag("pacc-add")) { Text("+ Konto hinzufügen") }
            if (state.accounts.size > 1 && acc != null) {
                Row {
                    TextButton(onClick = { vm.moveAccount(acc.id, -1) }, enabled = state.accounts.first().id != acc.id,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("pacc-up")) { Text("↑ nach oben") }
                    TextButton(onClick = { vm.moveAccount(acc.id, 1) }, enabled = state.accounts.last().id != acc.id,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("pacc-down")) { Text("↓ nach unten") }
                }
                Hint("Reihenfolge in der Seitenleiste – gilt nur für dieses Tablet.")
            }
        },
        detail = { if (acc == null) Hint("Konto links wählen.") else AccountEditor(vm, state, acc) },
    )
}

@Composable
private fun AccountEditor(vm: AppViewModel, state: UiState, acc: Account) {
    val k = acc.id + "|" + acc.updatedAt
    var name by rememberSaveable(k) { mutableStateOf(acc.name) }
    var user by rememberSaveable(k) { mutableStateOf(acc.username) }
    var pass by rememberSaveable(k) { mutableStateOf("") }
    var imapHost by rememberSaveable(k) { mutableStateOf(acc.imapHost) }
    var imapPort by rememberSaveable(k) { mutableStateOf(acc.imapPort.toString()) }
    var imapSec by rememberSaveable(k) { mutableStateOf(acc.imapSecurity) }
    var smtpHost by rememberSaveable(k) { mutableStateOf(acc.smtpHost) }
    var smtpPort by rememberSaveable(k) { mutableStateOf(acc.smtpPort.toString()) }
    var smtpSec by rememberSaveable(k) { mutableStateOf(acc.smtpSecurity) }
    var insecure by rememberSaveable(k) { mutableStateOf(acc.allowInvalidCerts) }
    var sig by rememberSaveable(k) { mutableStateOf(acc.signature) }
    var color by rememberSaveable(k) { mutableStateOf(acc.color) }
    var askRemove by rememberSaveable { mutableStateOf(false) }

    Text(acc.email, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
    if (acc.fromSync) Text("Vom Mac/PC übernommen – Passwort einmal eingeben und speichern.", color = MaterialTheme.colorScheme.error)
    OutlinedTextField(name, { name = it }, label = { Text("Anzeigename (Absender)") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("s-name"))
    OutlinedTextField(user, { user = it }, label = { Text("Benutzername") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("s-user"))
    OutlinedTextField(pass, { pass = it }, label = { Text("Passwort (leer = unverändert)") }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth().testTag("s-password"))
    Text("Anbieter", style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Providers.presets.forEach { (label, g) ->
            FilterChip(selected = imapHost == g.imapHost && smtpHost == g.smtpHost, onClick = {
                imapHost = g.imapHost; imapPort = g.imapPort.toString(); imapSec = g.imapSecurity
                smtpHost = g.smtpHost; smtpPort = g.smtpPort.toString(); smtpSec = g.smtpSecurity
            }, label = { Text(label) }, modifier = Modifier.heightIn(min = 48.dp).testTag("s-preset-$label"))
        }
    }
    ServerFields("IMAP (Empfang)", imapHost, { imapHost = it.trim() }, imapPort, { imapPort = it }, imapSec, { imapSec = it }, "s-imap")
    ServerFields("SMTP (Versand)", smtpHost, { smtpHost = it.trim() }, smtpPort, { smtpPort = it }, smtpSec, { smtpSec = it }, "s-smtp")
    CheckRow("Zertifikat nicht prüfen (nur für eigene Server mit selbst ausgestelltem Zertifikat)", insecure, "s-insecure") { insecure = it }
    OutlinedTextField(sig, { sig = it }, label = { Text("Signatur") }, minLines = 4, modifier = Modifier.fillMaxWidth().testTag("s-signature"))
    if (acc.signatureHtml.isNotBlank()) Hint("Die formatierte Signatur vom Mac/Windows bleibt erhalten; auf dem Tablet wird die Textfassung verwendet.")
    Text("Farbe", style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Swatch(null, color.isBlank()) { color = "" }
        AccountColors.choices.forEach { (hex, _) -> Swatch(hex, color.equals(hex, true)) { color = hex } }
    }
    Msg(state)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { askRemove = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("s-remove")) {
            Text("Konto entfernen", color = MaterialTheme.colorScheme.error)
        }
        Spacer(Modifier.weight(1f))
        Button(onClick = {
            vm.saveAccountFull(acc.copy(name = name.trim(), username = user.trim().ifBlank { acc.email },
                imapHost = imapHost, imapPort = imapPort.toIntOrNull() ?: acc.imapPort, imapSecurity = imapSec,
                smtpHost = smtpHost, smtpPort = smtpPort.toIntOrNull() ?: acc.smtpPort, smtpSecurity = smtpSec,
                allowInvalidCerts = insecure, signature = sig.trimEnd(), color = color), pass)
        }, enabled = !state.prefsBusy && imapHost.isNotBlank() && smtpHost.isNotBlank(),
            modifier = Modifier.heightIn(min = 48.dp).testTag("s-save")) { Text("Speichern") }
    }
    if (askRemove) {
        AlertDialog(
            onDismissRequest = { askRemove = false },
            title = { Text("Konto entfernen?") },
            text = { Text("${acc.email} wird von diesem Tablet entfernt. Die Mails auf dem Server bleiben unverändert.") },
            confirmButton = { TextButton(onClick = { askRemove = false; vm.removeAccount(acc.id) }) { Text("Entfernen", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { askRemove = false }) { Text("Abbrechen") } },
        )
    }
}

@Composable
private fun Swatch(hex: String?, selected: Boolean, onClick: () -> Unit) {
    val ring = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant
    Box(Modifier.size(48.dp).clip(CircleShape).border(if (selected) 3.dp else 1.dp, ring, CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center) {
        if (hex == null) Text("Auto", style = MaterialTheme.typography.labelSmall)
        else Box(Modifier.size(34.dp).clip(CircleShape).background(parseColor(hex)))
    }
}

// ------------------------------------------------------------------ Textbausteine

private fun live(sec: JSONObject): List<JSONObject> = sec.keys().asSequence().mapNotNull { sec.optJSONObject(it) }
    .filter { !it.optBoolean("deleted") }.toList()

@Composable
private fun SnippetsTab(vm: AppViewModel, state: UiState) {
    @Suppress("UNUSED_VARIABLE") val gen = state.keptGen
    val snippets = live(vm.section("snippets")).sortedBy { it.optString("title").lowercase() }
    var sel by rememberSaveable { mutableStateOf<String?>(null) }
    val cur = snippets.firstOrNull { it.optString("id") == sel } ?: snippets.firstOrNull()
    Split(
        list = {
            snippets.forEach { s -> ListEntry(s.optString("title").ifBlank { "(ohne Titel)" }, s.optString("text").lineSequence().firstOrNull(),
                s.optString("id") == cur?.optString("id"), "psn-" + s.optString("id")) { sel = s.optString("id") } }
            TextButton(onClick = {
                val id = UUID.randomUUID().toString()
                vm.putKept("snippets", id, JSONObject().put("id", id).put("uuid", id).put("title", "Neuer Baustein").put("text", "").put("deleted", false))
                sel = id
            }, modifier = Modifier.heightIn(min = 48.dp).testTag("psn-add")) { Text("+ Textbaustein") }
        },
        detail = {
            if (cur == null) { Hint("Textbausteine sind fertige Texte zum Einfügen beim Schreiben – mit „+ Textbaustein“ anlegen."); return@Split }
            val id = cur.optString("id")
            var title by rememberSaveable(id) { mutableStateOf(cur.optString("title")) }
            var text by rememberSaveable(id) { mutableStateOf(cur.optString("text")) }
            OutlinedTextField(title, { title = it }, label = { Text("Titel") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("sn-title"))
            OutlinedTextField(text, { text = it }, label = { Text("Text") }, minLines = 8, modifier = Modifier.fillMaxWidth().testTag("sn-text"))
            Hint("Beim Schreiben über „Baustein“ einfügen. Textbausteine werden mit Mac und Windows abgeglichen.")
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { vm.removeKept("snippets", id); sel = null }, modifier = Modifier.heightIn(min = 48.dp).testTag("sn-del")) {
                    Text("Löschen", color = MaterialTheme.colorScheme.error)
                }
                Spacer(Modifier.weight(1f))
                Button(onClick = { vm.putKept("snippets", id, JSONObject(cur.toString()).put("title", title).put("text", text)); vm.prefsMessage("Gespeichert.") },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("sn-save")) { Text("Speichern") }
            }
            Msg(state)
        },
    )
}

// ------------------------------------------------------------------ Regeln

private data class Cond(val field: String, val op: String, val value: String)

@Composable
private fun RulesTab(vm: AppViewModel, state: UiState) {
    @Suppress("UNUSED_VARIABLE") val gen = state.keptGen
    val rules = vm.rulesList()
    var sel by rememberSaveable { mutableStateOf<String?>(null) }
    val cur = rules.firstOrNull { it.id == sel } ?: rules.firstOrNull()
    fun reorder(dir: Int) {
        val i = rules.indexOfFirst { it.id == cur?.id }
        val j = i + dir
        if (i < 0 || j < 0 || j >= rules.size) return
        val list = rules.toMutableList(); val t = list[i]; list[i] = list[j]; list[j] = t
        list.forEachIndexed { n, r -> vm.putKept("rules", r.id, JSONObject(r.json.toString()).put("order", n)) }
    }
    Split(
        list = {
            rules.forEach { r ->
                ListEntry(r.name.ifBlank { "(ohne Name)" } + if (!r.json.optBoolean("enabled", true)) " (aus)" else "",
                    r.accountEmail + (r.moveTo.takeIf { it.isNotEmpty() }?.let { " → $it" } ?: ""), r.id == cur?.id, "rule-" + r.id) { sel = r.id }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = {
                    val id = UUID.randomUUID().toString()
                    val order = (rules.maxOfOrNull { it.json.optDouble("order", 0.0) } ?: 0.0) + 1
                    vm.putKept("rules", id, JSONObject().put("id", id).put("name", "Neue Regel").put("enabled", true)
                        .put("accountEmail", state.accounts.firstOrNull()?.email?.lowercase().orEmpty()).put("match", "all")
                        .put("conditions", JSONArray().put(JSONObject().put("field", "from").put("op", "contains").put("value", "")))
                        .put("actions", JSONObject().put("moveTo", "").put("markRead", false).put("flag", false).put("forwardTo", "")
                            .put("copyAccount", "").put("copyTo", "")).put("order", order).put("deleted", false))
                    sel = id
                }, modifier = Modifier.heightIn(min = 48.dp).testTag("ru-add")) { Text("+ Regel") }
                TextButton(onClick = { reorder(-1) }, enabled = cur != null, modifier = Modifier.heightIn(min = 48.dp).testTag("ru-up")) { Text("↑") }
                TextButton(onClick = { reorder(1) }, enabled = cur != null, modifier = Modifier.heightIn(min = 48.dp).testTag("ru-down")) { Text("↓") }
            }
            Hint("Es greift die erste passende Regel – Reihenfolge mit ↑ ↓.")
        },
        detail = {
            if (cur == null) Hint("Regeln sortieren E-Mails automatisch ein, z. B. alles von @lieferant.de in den Ordner „Lieferanten“ – mit „+ Regel“ anlegen.")
            else RuleEditor(vm, state, cur)
            HorizontalDivider()
            state.rulesReport?.let { Text(it, Modifier.testTag("rules-report"), fontSize = 14.sp) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { vm.runRulesNow() }, enabled = !state.rulesBusy && rules.isNotEmpty(),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("rules-run")) { Text("Alle Regeln jetzt auf den Posteingang anwenden") }
                if (state.rulesBusy) { Spacer(Modifier.width(12.dp)); CircularProgressIndicator(Modifier.size(24.dp)) }
            }
        },
    )
}

@Composable
private fun RuleEditor(vm: AppViewModel, state: UiState, r: de.simplemail.tablet.logic.Rules.Rule) {
    val k = r.id + "|" + r.json.optLong("updatedAt")
    val j = r.json
    val acts = j.optJSONObject("actions") ?: JSONObject()
    var name by rememberSaveable(k) { mutableStateOf(r.name) }
    var enabled by rememberSaveable(k) { mutableStateOf(j.optBoolean("enabled", true)) }
    var account by rememberSaveable(k) { mutableStateOf(r.accountEmail.lowercase()) }
    var match by rememberSaveable(k) { mutableStateOf(j.optString("match").ifBlank { "all" }) }
    var moveTo by rememberSaveable(k) { mutableStateOf(acts.optString("moveTo")) }
    var markRead by rememberSaveable(k) { mutableStateOf(acts.optBoolean("markRead")) }
    var flag by rememberSaveable(k) { mutableStateOf(acts.optBoolean("flag")) }
    var forward by rememberSaveable(k) { mutableStateOf(acts.optString("forwardTo")) }
    val conds = remember(k) {
        val arr = j.optJSONArray("conditions") ?: JSONArray()
        mutableStateListOf<Cond>().apply {
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { add(Cond(it.optString("field", "from"), it.optString("op", "contains"), it.optString("value"))) }
        }
    }
    val acc = state.accounts.firstOrNull { it.email.equals(account, true) }
    val folders = acc?.let { state.folders[it.id] }.orEmpty().filter { it.selectable }

    OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("ru-name"))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Regel ist aktiv", Modifier.weight(1f))
        Switch(enabled, { enabled = it }, modifier = Modifier.testTag("ru-enabled"))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Konto", Modifier.width(120.dp))
        Picker(state.accounts.map { it.email.lowercase() to it.email }, account, "ru-account") { account = it; moveTo = "" }
    }
    Text("Wenn", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Picker(listOf("all" to "alle", "any" to "eine"), match, "ru-match") { match = it }
        Spacer(Modifier.width(8.dp)); Text("der folgenden Bedingungen zutreffen:")
    }
    conds.forEachIndexed { i, c ->
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically) {
            Picker(FIELD_OPTS, c.field, "ru-field-$i") { conds[i] = c.copy(field = it) }
            Picker(OP_OPTS, c.op, "ru-op-$i") { conds[i] = c.copy(op = it) }
            OutlinedTextField(c.value, { conds[i] = c.copy(value = it) }, placeholder = { Text("z. B. @firma.de") }, singleLine = true,
                modifier = Modifier.width(280.dp).testTag("ru-value-$i"))
            TextButton(onClick = { conds.removeAt(i) }, modifier = Modifier.heightIn(min = 48.dp).testTag("ru-cond-del-$i")) { Text("Entfernen") }
        }
    }
    TextButton(onClick = { conds.add(Cond("from", "contains", "")) }, modifier = Modifier.heightIn(min = 48.dp).testTag("ru-cond-add")) { Text("+ Bedingung") }
    Hint("Mehrere Begriffe in einer Bedingung mit Komma trennen – einer davon muss passen.")
    Text("Dann", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Verschieben in", Modifier.width(140.dp))
        Picker(listOf("" to "– nicht verschieben –") + folders.map { it.path to it.path } +
            (if (moveTo.isNotEmpty() && folders.none { it.path == moveTo }) listOf(moveTo to moveTo) else emptyList()), moveTo, "ru-move") { moveTo = it }
    }
    CheckRow("Als gelesen markieren", markRead, "ru-read") { markRead = it }
    CheckRow("Markieren (Stern)", flag, "ru-flag") { flag = it }
    OutlinedTextField(forward, { forward = it }, label = { Text("Weiterleiten an (führt Mac/PC aus)") }, singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("ru-forward"))
    if (acts.optString("copyTo").isNotEmpty()) Hint("Kopie ablegen in ${acts.optString("copyAccount")}: ${acts.optString("copyTo")} – erledigen Mac/Windows.")
    Hint("Regeln gelten für neu eingehende E-Mails im Posteingang und werden mit Mac und Windows abgeglichen.")
    Msg(state)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { vm.removeKept("rules", r.id) }, modifier = Modifier.heightIn(min = 48.dp).testTag("ru-del")) {
            Text("Regel löschen", color = MaterialTheme.colorScheme.error)
        }
        Spacer(Modifier.weight(1f))
        Button(onClick = {
            val arr = JSONArray(); conds.forEach { arr.put(JSONObject().put("field", it.field).put("op", it.op).put("value", it.value)) }
            vm.putKept("rules", r.id, JSONObject(j.toString()).put("name", name).put("enabled", enabled).put("accountEmail", account)
                .put("match", match).put("conditions", arr)
                .put("actions", JSONObject(acts.toString()).put("moveTo", moveTo).put("markRead", markRead).put("flag", flag).put("forwardTo", forward.trim())))
            vm.prefsMessage("Regel gespeichert.")
        }, modifier = Modifier.heightIn(min = 48.dp).testTag("ru-save")) { Text("Speichern") }
    }
}

// ------------------------------------------------------------------ Darstellung & Datenschutz

@Composable
private fun PrivacyTab(vm: AppViewModel, state: UiState) {
    @Suppress("UNUSED_VARIABLE") val gen = state.keptGen
    Page {
        Text("Darstellung", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Im Hochformat drei Spalten (Ordner, Liste, Mail)", Modifier.weight(1f))
            Switch(state.portraitThree, { vm.setPortraitThree(it) }, modifier = Modifier.testTag("p-portrait3"))
        }
        Hint("Aus (Vorgabe): im Hochformat zwei Spalten, die Ordner über ☰. Im Querformat immer drei Spalten. Gilt nur für dieses Tablet.")
        HorizontalDivider()
        Text("Datenschutz", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Externe Inhalte in HTML-Mails blockieren (empfohlen)", Modifier.weight(1f))
            Switch(state.blockImages, { vm.setBlockImages(it) }, modifier = Modifier.testTag("p-block"))
        }
        Hint("Bilder von fremden Servern werden erst nach „Bilder laden“ oder für vertraute Absender geladen. Eingebettete Bilder erscheinen immer. " +
            "Diese Einstellung gilt nur für dieses Tablet.")
        HorizontalDivider()
        Text("Spamfilter", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Erkannten Spam automatisch in den Spam-Ordner verschieben", Modifier.weight(1f))
            Switch(state.spamEnabled, { vm.setSpamFilter(it, state.spamLevel) }, modifier = Modifier.testTag("p-spam"))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Empfindlichkeit", Modifier.width(160.dp))
            Picker(listOf("low" to "Niedrig – nur eindeutiger Spam", "medium" to "Mittel (empfohlen)", "high" to "Hoch – sortiert mehr aus"),
                state.spamLevel, "p-spam-level") { vm.setSpamFilter(state.spamEnabled, it) }
        }
        Hint("Neue E-Mails im Posteingang werden geprüft: Spam-Kennzeichnung des Mailservers, fehlgeschlagene Absenderprüfung (SPF/DKIM/DMARC), " +
            "nachgeahmte Firmen und typische Spam-Betreffs – mit denselben Punkten wie auf Mac und Windows. Kontakte, eigene Adressen und " +
            "vertrauenswürdige Absender werden nie aussortiert. Irrtum? Im Spam-Ordner „Kein Spam“ wählen.")
        Hint("Immer aktiv: Zählpixel und bekannte Tracking-Dienste werden entfernt, Bilder ohne Cookies und Programmkennung geladen, " +
            "Tracking-Parameter (utm_* usw.) beim Öffnen von Links gelöscht. Programme und Apps aus Anhängen werden nicht geöffnet.")
        HorizontalDivider()
        KeyList(vm, liveKeys(vm.section("trusted")), "trusted", "Vertrauenswürdige Absender (Bilder laden)", "tr", "Noch keine – in einer Mail „Immer für diesen Absender“ wählen.",
            addLabel = "Hinzufügen", placeholder = "name@firma.de")
        HorizontalDivider()
        Text("Absender mit fester Kategorie", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        val cats = state.senderCats.toSortedMap()
        if (cats.isEmpty()) Hint("Noch keine – in einer Mail die Kategorie wählen.")
        cats.forEach { (addr, cat) ->
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("$addr → ${de.simplemail.tablet.logic.Smart.title(cat)}", Modifier.weight(1f))
                TextButton(onClick = { vm.removeKept("senderCats", addr) }, modifier = Modifier.heightIn(min = 48.dp).testTag("sc-del-$addr")) { Text("Automatisch") }
            }
        }
        HorizontalDivider()
        KeyList(vm, liveKeys(vm.section("blocked")), "blocked", "Gesperrte Absender (landen im Spam)", "bl", "Noch keine gesperrten Absender.",
            addLabel = "Sperren", placeholder = "name@firma.de oder @firma.de")
    }
}

private fun liveKeys(sec: JSONObject) = sec.keys().asSequence().filter { sec.optJSONObject(it)?.optBoolean("deleted") != true }.sorted().toList()

@Composable
private fun KeyList(vm: AppViewModel, keys: List<String>, section: String, title: String, tag: String, empty: String, addLabel: String, placeholder: String) {
    var add by rememberSaveable(section) { mutableStateOf("") }
    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    if (keys.isEmpty()) Hint(empty)
    keys.forEach { a ->
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("$tag-$a"), verticalAlignment = Alignment.CenterVertically) {
            Text(a, Modifier.weight(1f))
            TextButton(onClick = { vm.removeKept(section, a) }, modifier = Modifier.heightIn(min = 48.dp).testTag("$tag-del-$a")) { Text("Entfernen") }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(add, { add = it.trim() }, placeholder = { Text(placeholder) }, singleLine = true, modifier = Modifier.weight(1f).testTag("$tag-new"))
        Spacer(Modifier.width(8.dp))
        Button(onClick = {
            val a = add.lowercase()
            if (a.contains('@')) { vm.putKept(section, a, JSONObject().put("deleted", false)); add = "" }
        }, modifier = Modifier.heightIn(min = 48.dp).testTag("$tag-add")) { Text(addLabel) }
    }
}

// ------------------------------------------------------------------ Offline, Über

@Composable
private fun OfflineBlock(vm: AppViewModel, state: UiState) {
    HorizontalDivider()
    Text("Offline", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    val size = remember(state.prefsMsg) { vm.cacheSize() }
    Hint("Geöffnete Mails und Listen werden auf dem Tablet gespeichert (höchstens ca. 200 MB). Belegt: ${"%.1f".format(size / 1048576.0)} MB.")
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = { vm.clearCache() }, modifier = Modifier.heightIn(min = 48.dp).testTag("cache-clear")) { Text("Zwischenspeicher leeren") }
        Spacer(Modifier.width(12.dp)); Msg(state)
    }
}

@Composable
private fun AboutBlock(vm: AppViewModel) {
    Text("SimpleMail Tablet ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
    Hint("Gleicher Datenbestand wie SimpleMail für Mac und Windows (Abgleich unter „Offline & Sync“). Passwörter liegen nur verschlüsselt auf diesem Tablet.")
    OutlinedButton(onClick = { vm.openLog(true) }, modifier = Modifier.heightIn(min = 48.dp).testTag("about-log")) { Text("Protokoll anzeigen …") }
    Hint("Das Protokoll enthält technische Meldungen ohne Passwörter und Mailinhalte – bei Problemen über „Teilen“ weitergeben.")
}
