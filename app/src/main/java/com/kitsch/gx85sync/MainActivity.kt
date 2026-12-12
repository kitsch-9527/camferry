package com.kitsch.gx85sync

import android.os.Bundle
import android.content.Intent
import kotlinx.coroutines.channels.Channel
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import com.kitsch.gx85sync.ui.AppNav
import com.kitsch.gx85sync.ui.theme.Gx85SyncTheme

class MainActivity : ComponentActivity() {
    private val galleryRequests = Channel<Unit>(Channel.CONFLATED)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == SHOW_GALLERY) galleryRequests.trySend(Unit)
    }

    companion object {
        const val SHOW_GALLERY = "dev.camferry.SHOW_GALLERY"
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
        if (savedInstanceState == null && intent.action == SHOW_GALLERY) galleryRequests.trySend(Unit)
        enableEdgeToEdge()
        val container = (application as Gx85SyncApp).container
        setContent {
            Gx85SyncTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    AppNav(container, galleryRequests)
                }
            }
        }
    }
}
