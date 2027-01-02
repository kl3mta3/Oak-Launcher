package com.oaklauncher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val nav = Nav()
    private val active = mutableStateOf(false)
    private val apps = mutableStateOf(lastApps)

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            reloadApps()
        }
    }

    private val airPlayWatch by lazy { AirPlayWatch(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ConfigStore.init(this)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(this, packageReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
        lifecycleScope.launch {
            ConfigStore.config.map { it.iconPack }.distinctUntilChanged().collect { reloadApps() }
        }
        setContent {
            OakRoot(nav, apps.value, active.value)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_GO_HOME, false) || intent.hasCategory(Intent.CATEGORY_HOME)) {
            nav.home()
        }
    }

    override fun onResume() {
        super.onResume()
        HomeGate.passThrough = false
        HomeGate.ensureService(this)
        active.value = true
        airPlayWatch.start()
    }

    override fun onPause() {
        active.value = false
        airPlayWatch.stop()
        super.onPause()
    }

    override fun onDestroy() {
        unregisterReceiver(packageReceiver)
        super.onDestroy()
    }

    private fun reloadApps() {
        lifecycleScope.launch {
            val config = ConfigStore.config.value
            val pack = config.iconPack
            val inRows = config.rows.flatMap { it.apps }.toSet()
            var known = emptyMap<String, AppEntry>()
            if (lastApps == null && !config.showAllApps && inRows.isNotEmpty()) {
                val early = withContext(Dispatchers.IO) { loadApps(applicationContext, pack, only = inRows) }
                if (lastApps == null) apps.value = early
                known = early.associateBy { it.pkg }
            }
            val loaded = withContext(Dispatchers.IO) { loadApps(applicationContext, pack, known = known) }
            lastApps = loaded
            apps.value = loaded
        }
    }

    companion object {
        const val EXTRA_GO_HOME = "oak.goHome"
        private var lastApps: List<AppEntry>? = null
    }
}
