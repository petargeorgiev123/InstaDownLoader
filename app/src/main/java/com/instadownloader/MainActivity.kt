package com.instadownloader

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.platform.LocalContext
import com.instadownloader.ui.MainScreen
import com.instadownloader.ui.MainViewModel
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleShared(intent)
        setContent {
            val context = LocalContext.current
            val colors = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) dynamicLightColorScheme(context) else lightColorScheme()
            MaterialTheme(colorScheme = colors) {
                MainScreen(viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShared(intent)
    }

    /** Link handed over by ShareReceiverActivity before the notice was accepted. */
    private fun handleShared(intent: Intent?) {
        val text = intent?.getStringExtra(EXTRA_SHARED_TEXT)?.takeIf { it.isNotBlank() } ?: return
        intent.removeExtra(EXTRA_SHARED_TEXT)
        viewModel.onSharedText(text)
    }

    companion object {
        const val EXTRA_SHARED_TEXT = "com.instadownloader.SHARED_TEXT"
    }
}
