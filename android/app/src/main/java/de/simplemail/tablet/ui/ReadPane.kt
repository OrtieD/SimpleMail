package de.simplemail.tablet.ui

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import de.simplemail.tablet.model.AttachmentInfo
import de.simplemail.tablet.model.ComposeMode
import java.io.ByteArrayInputStream

@Composable
fun ReadPane(vm: AppViewModel, state: UiState) {
    val h = state.openMail
    if (h == null) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLow), contentAlignment = Alignment.Center) {
            Text("Keine E-Mail ausgewählt", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    val c = state.content
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().testTag("reader")) {
        // Aktionen – große Ziele für Finger und Stift
        Row(Modifier.fillMaxWidth().height(64.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ActionButton("Antworten", "act-reply", c != null) { vm.compose(ComposeMode.REPLY) }
            ActionButton("Allen antworten", "act-reply-all", c != null) { vm.compose(ComposeMode.REPLY_ALL) }
            ActionButton("Weiterleiten", "act-forward", c != null) { vm.compose(ComposeMode.FORWARD) }
            if (vm.isDraftFolder(h)) ActionButton("Entwurf bearbeiten", "act-edit-draft", true) { vm.openDraft(h) }
            else if (vm.canResend(h)) ActionButton("Erneut senden", "act-resend", true) { vm.resend(h) }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            MailActions(vm, state, listOf(h), prefix = "act")
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        // Kopfbereich begrenzt und scrollbar, damit im Hochformat genug Platz für den Mailtext bleibt
        val maxHead = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.6f).dp
        Column(Modifier.heightIn(max = maxHead).verticalScroll(rememberScrollState()).padding(start = 32.dp, end = 32.dp, top = 20.dp)) {
            SelectionContainer {
                Column {
                    Text(h.subject, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(12.dp))
                    Text(if (h.fromName.isNotBlank()) "${h.fromName} <${h.fromAddress}>" else h.fromAddress, fontWeight = FontWeight.Medium)
                    if (h.fromAddress.contains('@') && !vm.isKnownSender(h.fromAddress) && state.accounts.none { it.email.equals(h.fromAddress, true) })
                        TextButton(onClick = { vm.newContact(h.fromName, h.fromAddress) }, modifier = Modifier.heightIn(min = 40.dp).testTag("act-add-contact")) {
                            Text("Als Kontakt speichern", fontSize = 14.sp)
                        }
                    if (c != null && c.to.isNotBlank()) Text("An: ${c.to}", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                    if (c != null && c.cc.isNotBlank()) Text("Cc: ${c.cc}", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                    Text(longDate(h.date), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                }
            }
            // Warnungen: Phishing, gefälschter Absender, irreführende Links (wie Windows/Mac)
            val shownWarnings = if (c == null) emptyList() else de.simplemail.tablet.logic.Security.visibleWarnings(h.fromAddress, c.warnings, state.trusted)
            if (c != null && shownWarnings.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Surface(color = Color(0xFFFDECEA), shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth().testTag("security-warn")) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                        Text("Vorsicht – mögliche Betrugs-Mail", fontWeight = FontWeight.SemiBold, color = Color(0xFF9B1C1C))
                        shownWarnings.forEach { Text("• $it", color = Color(0xFF9B1C1C), fontSize = 14.sp) }
                        // 1.1.3: nur Absenderprüfung fehlgeschlagen → „Kein Spam“ (Absender ist echt)
                        if (!vm.isJunkMail(h) && shownWarnings.all { de.simplemail.tablet.logic.Security.isAuthWarning(it) })
                            TextButton(onClick = { vm.markNotSpamHere(h) }, modifier = Modifier.heightIn(min = 48.dp).testTag("act-not-spam-here")) {
                                Text("✓ Kein Spam", fontSize = 15.sp)
                            }
                    }
                }
            } else if (c != null && c.warnings.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth().testTag("auth-note"), verticalAlignment = Alignment.CenterVertically) {
                    Text("Absenderprüfung fehlgeschlagen – du hast ${h.fromAddress} als „Kein Spam“ markiert.", Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                    TextButton(onClick = { vm.warnAgain(h) }, modifier = Modifier.heightIn(min = 48.dp).testTag("act-warn-again")) { Text("Wieder warnen") }
                }
            }
            if (c?.unsubscribe != null) {
                TextButton(onClick = { vm.unsubscribe(h, c.unsubscribe) { url -> openLink(ctx, url) } },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("act-unsubscribe")) { Text("Newsletter abmelden") }
            }
            if (c != null) {
                InviteCard(vm, state, h, c)
                MeetingBanner(c) { vm.meetingFromMail() }
            }
            // Kalenderteil einer Einladung ohne Dateinamen nicht als Anhang zeigen (steht schon als Karte da)
            val files = c?.attachments?.filter { !it.inline && !(c.invite != null && it.mime == "text/calendar" && it.name == "anhang") }.orEmpty()
            if (files.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()).testTag("attachments"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    files.forEach { a -> AttachmentChip(a, onOpen = { tryOpen(ctx, vm, a, share = false) }, onShare = { tryOpen(ctx, vm, a, share = true) }) }
                }
            }
            val trackers = remember(c?.html) { c?.html?.let { trackerCount(it) } ?: 0 }
            if (c != null && c.html.isNotBlank() && c.hasRemoteContent && !state.remoteAllowed) {
                Spacer(Modifier.height(12.dp))
                Surface(color = Color(0xFFFFF3E0), shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth().testTag("remote-bar")) {
                    Row(Modifier.padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Externe Inhalte blockiert" + (if (trackers > 0) " · $trackers Tracker blockiert" else ""), Modifier.weight(1f),
                            color = Color(0xFF8A4B00), fontSize = 14.sp)
                        TextButton(onClick = { vm.allowRemote() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Bilder laden") }
                        if (!c.authFailed) TextButton(onClick = { vm.trustSender(h.fromAddress) }, modifier = Modifier.heightIn(min = 48.dp).testTag("trust-sender")) {
                            Text("Immer für diesen Absender")
                        }
                    }
                }
            } else if (c != null && trackers > 0) {
                Spacer(Modifier.height(12.dp))
                Surface(color = Color(0xFFE8F5E9), shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth().testTag("tracker-bar")) {
                    Text("$trackers Tracker blockiert", Modifier.padding(horizontal = 14.dp, vertical = 12.dp), color = Color(0xFF1B5E20), fontSize = 14.sp)
                }
            }
            state.riskyAttachment?.let { a ->
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = { vm.askRiskyAttachment(null) },
                    title = { Text("Anhang wirklich öffnen?") },
                    text = { Text("„${a.name}“ kann Makros, Programme oder versteckte Inhalte enthalten. Nur öffnen, wenn du den Absender kennst und die Datei erwartest.") },
                    confirmButton = { TextButton(onClick = { vm.askRiskyAttachment(null); openAttachment(ctx, vm, a, share = false) },
                        modifier = Modifier.testTag("risky-open")) { Text("Trotzdem öffnen") } },
                    dismissButton = { TextButton(onClick = { vm.askRiskyAttachment(null) }) { Text("Abbrechen") } },
                )
            }
            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
        when {
            state.loadingContent -> Box(Modifier.fillMaxWidth().padding(32.dp)) { CircularProgressIndicator(Modifier.size(28.dp)) }
            c == null -> Text("Mail konnte nicht geladen werden.", Modifier.padding(32.dp), color = MaterialTheme.colorScheme.error)
            c.html.isNotBlank() -> MailHtml(
                html = c.html, key = h.key, allowRemote = state.remoteAllowed, loadCid = vm::inlineImage,
                onMailto = { vm.composeTo(it) },
                modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp).testTag("mailhtml"),
            )
            else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp, vertical = 20.dp)) {
                SelectionContainer { Text(c.text, fontSize = 16.sp, lineHeight = 24.sp, modifier = Modifier.testTag("mailtext")) }
            }
        }
    }
}

@Composable
private fun ActionButton(label: String, tag: String, enabled: Boolean, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp).testTag(tag)) {
        when (tag) {
            "act-forward" -> Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(18.dp))
            else -> Icon(Icons.AutoMirrored.Filled.ArrowBack, null, Modifier.size(18.dp))
        }
        Spacer(Modifier.width(6.dp))
        Text(label, maxLines = 1, softWrap = false)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AttachmentChip(a: AttachmentInfo, onOpen: () -> Unit, onShare: () -> Unit) {
    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.heightIn(min = 48.dp).combinedClickable(onClick = onOpen, onLongClick = onShare).testTag("att-" + a.name)) {
        Row(Modifier.padding(start = 14.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.padding(vertical = 6.dp)) {
                val risk = de.simplemail.tablet.logic.Security.fileRisk(a.name)
                Text((if (risk.isNotEmpty()) "⚠ " else "") + a.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp,
                    color = if (risk == "blocked") MaterialTheme.colorScheme.error else Color.Unspecified, modifier = Modifier.widthIn(max = 240.dp))
                if (a.size > 0) Text(sizeText(a.size), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onShare) { Icon(Icons.Filled.Share, "Teilen", Modifier.size(20.dp)) }
        }
    }
}

fun sizeText(b: Long): String = when {
    b < 1024 -> "$b B"
    b < 1024 * 1024 -> "${b / 1024} KB"
    else -> String.format(java.util.Locale.GERMANY, "%.1f MB", b / 1024.0 / 1024.0)
}

/** Programme/Apps nie öffnen, Makro-Dateien u. Ä. nur nach Rückfrage (wie checkOpen in Windows) */
private fun tryOpen(ctx: Context, vm: AppViewModel, a: AttachmentInfo, share: Boolean) {
    when (de.simplemail.tablet.logic.Security.fileRisk(a.name)) {
        "blocked" -> Toast.makeText(ctx, de.simplemail.tablet.logic.Security.BLOCKED_MSG, Toast.LENGTH_LONG).show()
        "dangerous" -> if (share) openAttachment(ctx, vm, a, share = true) else vm.askRiskyAttachment(a)
        else -> openAttachment(ctx, vm, a, share)
    }
}

/** Dateityp nach der Endung, nicht nach der Angabe in der Mail (verhindert getarnte Dateien) */
fun mimeFor(a: AttachmentInfo): String {
    val ext = de.simplemail.tablet.logic.Security.extOf(a.name)
    return android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
}

private fun openAttachment(ctx: Context, vm: AppViewModel, a: AttachmentInfo, share: Boolean) {
    if (de.simplemail.tablet.logic.Security.fileRisk(a.name) == "blocked") {
        Toast.makeText(ctx, de.simplemail.tablet.logic.Security.BLOCKED_MSG, Toast.LENGTH_LONG).show(); return
    }
    val file = vm.attachmentFile(a) ?: run { Toast.makeText(ctx, "Anhang nicht verfügbar", Toast.LENGTH_SHORT).show(); return }
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".dateien", file)
    val mime = mimeFor(a)
    val intent = if (share) Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
    else Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        ctx.startActivity(Intent.createChooser(intent, if (share) "Teilen" else "Öffnen mit").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(ctx, "Keine App zum Öffnen gefunden", Toast.LENGTH_SHORT).show()
    }
}

/** Link im Browser öffnen – nur http/https, ohne Tracking-Parameter */
fun openLink(ctx: Context, url: String) {
    val clean = de.simplemail.tablet.logic.Security.cleanLinkUrl(url)
    if (!Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(clean)) return
    runCatching {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(clean)).addCategory(Intent.CATEGORY_BROWSABLE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

private val REMOTE_REF = Regex("(?i)(?:src|background)\\s*=\\s*[\"']?\\s*(https?:)?(//[^\"'\\s>)]+)|url\\(\\s*['\"]?(https?:)?(//[^'\")\\s]+)")

/** Anzahl der Tracker in der Mail: bekannte Tracking-Dienste und Zählpixel */
fun trackerCount(html: String): Int {
    val urls = REMOTE_REF.findAll(html).map { m -> "https:" + (m.groupValues[2].ifEmpty { m.groupValues[4] }) }.toSet()
    val hosts = urls.filter { de.simplemail.tablet.logic.Security.isTrackerUrl(it) }.map { de.simplemail.tablet.logic.Security.hostOf(it) }.toMutableSet()
    for (img in PIXEL_IMG.findAll(html)) Regex("(?i)src\\s*=\\s*[\"']?(https?:)?(//[^\"'\\s>]+)").find(img.value)?.let { hosts += "pixel:" + it.groupValues[2] }
    return hosts.size
}

/** Zählpixel: Bilder mit Breite/Höhe ≤ 3 px oder unsichtbar */
private val PIXEL_IMG = Regex("(?is)<img\\b(?=[^>]*(?:\\b(?:width|height)\\s*=\\s*[\"']?\\s*[0-3](?:px)?[\"'\\s/>]|display\\s*:\\s*none|visibility\\s*:\\s*hidden|(?:width|height)\\s*:\\s*[0-3]px))[^>]*>")

/** Entfernt aktive Inhalte (Skripte, Rahmen, Formulare, Ereignis-Attribute) und Zählpixel – JavaScript ist zusätzlich aus */
fun sanitizeHtml(html: String): String = html
    .replace(Regex("(?is)<(script|iframe|object|embed|frameset|frame|applet)\\b.*?(</\\1\\s*>|$)"), "")
    .replace(Regex("(?is)<(script|iframe|object|embed|frameset|frame|applet)\\b[^>]*>"), "")
    .replace(Regex("(?i)<form\\b[^>]*>"), "<div>").replace(Regex("(?i)</form\\s*>"), "</div>")
    .replace(Regex("(?i)\\s(formaction|ping|srcdoc)\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s>]+)"), "")
    .replace(PIXEL_IMG, "")
    .replace(Regex("(?is)<(meta|base|link)\\b[^>]*>"), "")
    .replace(Regex("(?i)\\son[a-z]+\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s>]+)"), "")
    .replace(Regex("(?i)(href|src)\\s*=\\s*([\"']?)\\s*javascript:"), "$1=$2#")

private const val HEAD = "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">" +
    "<style>body{font-family:sans-serif;font-size:16px;line-height:1.45;margin:0;padding:12px 4px 32px;word-wrap:break-word;color:#1c1c1e}" +
    "img{max-width:100%;height:auto} table{max-width:100%} pre{white-space:pre-wrap}</style>"

private class MailWebClient(var allowRemote: Boolean, var loadCid: (String) -> ByteArray?, var onMailto: (String) -> Unit) : WebViewClient() {
    private fun empty() = WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        val url = request.url
        return when (url.scheme?.lowercase()) {
            "cid" -> loadCid(url.schemeSpecificPart.orEmpty())?.let { WebResourceResponse(null, null, ByteArrayInputStream(it)) } ?: empty()
            // Tracker immer sperren, auch nach „Bilder laden“
            "http", "https" -> if (allowRemote && !de.simplemail.tablet.logic.Security.isTrackerUrl(url.toString())) null else empty()
            "data" -> null
            else -> empty()
        }
    }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val url = request.url
        when (url.scheme?.lowercase()) {
            "http", "https" -> openLink(view.context, url.toString())
            "mailto" -> onMailto(url.schemeSpecificPart.substringBefore('?'))
            "tel" -> runCatching { view.context.startActivity(Intent(Intent.ACTION_DIAL, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
        return true
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MailHtml(html: String, key: String, allowRemote: Boolean, loadCid: (String) -> ByteArray?, modifier: Modifier, onMailto: (String) -> Unit = {}) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.setGeolocationEnabled(false)
                settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                // Bilder ohne Cookies und ohne Programmkennung laden (wie Windows/Mac)
                settings.userAgentString = "Mozilla/5.0"
                runCatching { android.webkit.CookieManager.getInstance().setAcceptCookie(false) }
                runCatching { android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(this, false) }
                settings.builtInZoomControls = true
                settings.displayZoomControls = false
                setBackgroundColor(android.graphics.Color.WHITE)
                webViewClient = MailWebClient(allowRemote, loadCid, onMailto)
            }
        },
        update = { wv ->
            val client = wv.webViewClient as MailWebClient
            client.loadCid = loadCid
            client.onMailto = onMailto
            val want = "$key|$allowRemote"
            if (wv.tag != want) {
                wv.tag = want
                client.allowRemote = allowRemote
                wv.settings.blockNetworkImage = !allowRemote
                wv.settings.blockNetworkLoads = !allowRemote
                wv.loadDataWithBaseURL("about:blank", HEAD + sanitizeHtml(html), "text/html", "utf-8", null)
            }
        },
    )
}
