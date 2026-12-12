package dev.camferry.plugin.transfer

import android.app.Activity
import android.os.Bundle

/** A user-initiated foreground entry point for systems that block cold provider starts. */
class ActivateActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_OK)
        finish()
    }
}
