package com.kitsch.gx85sync

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.kitsch.gx85sync.ui.AppNav
import com.kitsch.gx85sync.ui.theme.Gx85SyncTheme
import kotlinx.coroutines.channels.Channel

class MainActivity : ComponentActivity() {
    private val taskRequests = Channel<Long>(Channel.CONFLATED)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == SHOW_TASK) taskRequests.trySend(intent.getLongExtra("batch", 0L))
    }

    companion object {
        const val SHOW_TASK = "dev.camferry.SHOW_TASK"
    }

    override fun onStart() {
        super.onStart()
        (application as Gx85SyncApp).container.visible = true
    }

    override fun onStop() {
        (application as Gx85SyncApp).container.visible = false
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null && intent.action == SHOW_TASK)
            taskRequests.trySend(intent.getLongExtra("batch", 0L))
        enableEdgeToEdge()
        val container = (application as Gx85SyncApp).container
        setContent {
            AppNav(container, taskRequests)
        }
    }
}
