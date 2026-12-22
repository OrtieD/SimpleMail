package de.simplemail.tablet

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import de.simplemail.tablet.share.SharedInbox
import kotlinx.coroutines.launch
import de.simplemail.tablet.push.MailEvents
import de.simplemail.tablet.push.Notifier
import de.simplemail.tablet.ui.AppViewModel
import de.simplemail.tablet.ui.SimpleMailApp

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()
    private val askNotify = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Notifier.channels(this)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent { SimpleMailApp(vm) }
        // 1.1.4: aus dem Browser geteilte Seite bzw. mailto-Link → neue Mail
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                SharedInbox.pending.collect { p -> if (p != null) { SharedInbox.pending.value = null; vm.composeShared(p) } }
            }
        }
    }

    private var started = false
    override fun onStart() {
        super.onStart(); MailEvents.appVisible = true
        // Beim ersten Start gleicht das ViewModel selbst ab; danach bei jeder Rückkehr in die App
        if (started) vm.onForeground() else started = true
    }
    override fun onStop() { super.onStop(); MailEvents.appVisible = false }
}
