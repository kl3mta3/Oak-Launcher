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
    private val apps = mutableStateOf<List<AppEntry>>(emptyList())

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            reloadApps()
        }
    }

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
    }

    override fun onPause() {
        active.value = false
        super.onPause()
    }

    override fun onDestroy() {
        unregisterReceiver(packageReceiver)
        super.onDestroy()
    }

    private fun reloadApps() {
        lifecycleScope.launch {
            val pack = ConfigStore.config.value.iconPack
            apps.value = withContext(Dispatchers.IO) { loadApps(applicationContext, pack) }
        }
    }

    companion object {
        const val EXTRA_GO_HOME = "oak.goHome"
    }
}
