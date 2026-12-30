package com.oaklauncher

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow

object RemoteEdit {
    val active = MutableStateFlow(false)
    val row = MutableStateFlow<String?>(null)
    val app = MutableStateFlow<String?>(null)

    @Volatile
    var lastSeen = 0L
        private set

    fun touch() {
        lastSeen = SystemClock.elapsedRealtime()
    }

    fun start(context: Context) {
        touch()
        active.value = true
        try {
            context.startActivity(
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        } catch (e: Exception) {
        }
    }

    fun stop() {
        active.value = false
        row.value = null
        app.value = null
    }

    fun select(rowId: String?, pkg: String?) {
        touch()
        row.value = rowId
        app.value = pkg
    }
}
