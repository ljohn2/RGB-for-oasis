package com.local.oasislights

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.local.oasislights.ui.OasisRoot

class MainActivity : ComponentActivity() {
    private val vm: OasisViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        handleOAuthIntent(intent)
        setContent {
            OasisRoot(vm)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOAuthIntent(intent)
    }

    private fun handleOAuthIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val uri = intent.data ?: return
        intent.data = null
        vm.handleOAuthCallback(uri.toString())
    }

    override fun onStart() {
        super.onStart()
        vm.onScreenStarted()
    }

    override fun onStop() {
        vm.onScreenStopped()
        super.onStop()
    }
}
