package com.ontk.musicstats

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import android.content.Intent

class MainActivity : ComponentActivity() {
    companion object {
        const val EXTRA_OPEN_PLAYER = "open_player"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        AppSettings.load(this)
        if (savedInstanceState == null) openPlayerIfAsked(intent)
        setContent {
            AppTheme { MainScreen() }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openPlayerIfAsked(intent)
    }

    private fun openPlayerIfAsked(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_PLAYER, false) != true) return
        Overlay.storiesPeriod = null
        Overlay.playerOpen = true
    }

    override fun onResume() {
        super.onResume()
        NowPlaying.resumeTick++
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // читать буфер обмена можно только когда окно в фокусе
        if (hasFocus) KeySetup.checkClipboard(this)
    }
}