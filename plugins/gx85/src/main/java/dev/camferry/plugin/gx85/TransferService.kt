package dev.camferry.plugin.gx85

import android.app.Service
import android.content.Intent
import android.os.Binder

/** A bound-only lifetime matching the host's foreground transfer, never a permanent service. */
class TransferService : Service() {
    private val binder = Binder()
    override fun onBind(intent: Intent) = binder
}
