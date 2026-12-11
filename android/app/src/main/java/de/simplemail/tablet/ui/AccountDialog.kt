package de.simplemail.tablet.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.simplemail.tablet.data.Providers
import de.simplemail.tablet.model.Account
import de.simplemail.tablet.model.Security

@Composable
fun AccountDialog(vm: AppViewModel, canCancel: Boolean) {
    var name by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    var imapHost by rememberSaveable { mutableStateOf("") }
    var imapPort by rememberSaveable { mutableStateOf("993") }
    var imapSec by rememberSaveable { mutableStateOf(Security.SSL) }
    var smtpHost by rememberSaveable { mutableStateOf("") }
    var smtpPort by rememberSaveable { mutableStateOf("465") }
    var smtpSec by rememberSaveable { mutableStateOf(Security.SSL) }
    var showServers by rememberSaveable { mutableStateOf(false) }
    var serversTouched by rememberSaveable { mutableStateOf(false) }
    var preset by rememberSaveable { mutableStateOf("") }
    val st by vm.state.collectAsStateWithLifecycle()
    val busy = st.accountBusy

    fun applyGuess(mail: String) {
        if (serversTouched) return
        val g = Providers.guess(mail) ?: return
        imapHost = g.imapHost; imapPort = g.imapPort.toString(); imapSec = g.imapSecurity
        smtpHost = g.smtpHost; smtpPort = g.smtpPort.toString(); smtpSec = g.smtpSecurity
    }

    Dialog(
        onDismissRequest = { if (canCancel && !busy) vm.showAccountDialog(false) },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(shape = MaterialTheme.shapes.extraLarge, modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth(0.9f).testTag("account-dialog")) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Konto hinzufügen", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(name, { name = it }, label = { Text("Name (wird als Absender angezeigt)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("f-name"))
                OutlinedTextField(email, { email = it.trim(); applyGuess(it) }, label = { Text("E-Mail-Adresse") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth().testTag("f-email"))
                // Anbieter-Vorauswahl wie unter Windows; „Eigener Server“ öffnet die Felder
                Text("Anbieter", style = MaterialTheme.typography.titleSmall)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Providers.presets.forEach { (label, g) ->
                        FilterChip(selected = preset == label, onClick = {
                            preset = label; serversTouched = true
                            imapHost = g.imapHost; imapPort = g.imapPort.toString(); imapSec = g.imapSecurity
                            smtpHost = g.smtpHost; smtpPort = g.smtpPort.toString(); smtpSec = g.smtpSecurity
                        }, label = { Text(label) }, modifier = Modifier.heightIn(min = 48.dp).testTag("preset-$label"))
                    }
                    FilterChip(selected = preset == "eigen", onClick = { preset = "eigen"; showServers = true }, label = { Text("Eigener Server …") },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("preset-eigen"))
                }
                if (imapHost.isNotBlank() && !showServers) Text("Server: $imapHost / $smtpHost", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("server-summary"))
                OutlinedTextField(password, { password = it }, label = { Text("Passwort bzw. App-Passwort") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth().testTag("f-password"))
                TextButton(onClick = { showServers = !showServers }, modifier = Modifier.heightIn(min = 48.dp).testTag("toggle-servers")) {
                    Text(if (showServers) "Server-Einstellungen ausblenden" else "Server-Einstellungen …")
                }
                if (showServers) {
                    OutlinedTextField(username, { username = it }, label = { Text("Benutzername (leer = E-Mail-Adresse)") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("f-user"))
                    ServerFields("IMAP (Empfang)", imapHost, { imapHost = it; serversTouched = true }, imapPort, { imapPort = it; serversTouched = true },
                        imapSec, { imapSec = it; serversTouched = true }, "imap")
                    ServerFields("SMTP (Versand)", smtpHost, { smtpHost = it; serversTouched = true }, smtpPort, { smtpPort = it; serversTouched = true },
                        smtpSec, { smtpSec = it; serversTouched = true }, "smtp")
                }
                st.accountError?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("account-error")) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    if (busy) { CircularProgressIndicator(Modifier.size(24.dp)); Spacer(Modifier.width(16.dp)) }
                    if (canCancel) TextButton(onClick = { vm.showAccountDialog(false) }, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) { Text("Abbrechen") }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            if (!email.contains('@') || password.isEmpty() || imapHost.isBlank() || smtpHost.isBlank()) {
                                vm.setAccountError("Bitte E-Mail-Adresse, Passwort und Server angeben.")
                                showServers = showServers || imapHost.isBlank()
                                return@Button
                            }
                            vm.submitAccount(
                                Account(
                                    id = "", name = name.trim(), email = email.trim(), username = username.trim().ifBlank { email.trim() },
                                    imapHost = imapHost.trim(), imapPort = imapPort.toIntOrNull() ?: 993, imapSecurity = imapSec,
                                    smtpHost = smtpHost.trim(), smtpPort = smtpPort.toIntOrNull() ?: 465, smtpSecurity = smtpSec,
                                ),
                                password,
                            )
                        },
                        enabled = !busy,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("account-save"),
                    ) { Text("Anmelden") }
                }
            }
        }
    }
}

@Composable
fun ServerFields(
    title: String, host: String, onHost: (String) -> Unit, port: String, onPort: (String) -> Unit,
    sec: Security, onSec: (Security) -> Unit, tag: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Spacer(Modifier.height(4.dp))
        Text(title, style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(host, onHost, label = { Text("Server") }, singleLine = true, modifier = Modifier.weight(1f).testTag("f-$tag-host"))
            OutlinedTextField(port, { v -> onPort(v.filter { it.isDigit() }.take(5)) }, label = { Text("Port") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.width(110.dp).testTag("f-$tag-port"))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // „Keine“ nur für einen Testserver auf dem Gerät (Mailserver im Netz nie unverschlüsselt)
            Security.entries.filter { it != Security.NONE || sec == Security.NONE || de.simplemail.tablet.mail.MailClient.isLoopback(host) }.forEach { s ->
                FilterChip(selected = sec == s, onClick = { onSec(s) }, label = { Text(s.label) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("f-$tag-sec-${s.name.lowercase()}"))
            }
        }
    }
}
