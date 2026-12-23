package com.stillswarm.starter

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.stillswarm.base.navigation.DeepLinkHandler
import com.stillswarm.base.navigation.DeepLinkResult
import com.stillswarm.base.navigation.NavigationCoordinator
import com.stillswarm.starter.navigation.HomeDestination
import com.stillswarm.starter.navigation.createAppDeepLinkResolver
import com.stillswarm.starter.ui.StarterAppRoot
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private lateinit var deepLinks: DeepLinkHandler

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as StarterApplication
        val coordinator = ViewModelProvider(this)[NavigationCoordinator::class.java]
        deepLinks = DeepLinkHandler(
            resolver = createAppDeepLinkResolver(scheme = getString(R.string.deep_link_scheme)),
            navigator = coordinator,
            root = HomeDestination,
        )
        if (savedInstanceState == null) {
            handleDeepLink(intent)
        }
        setContent {
            StarterAppRoot(
                container = app.container,
                coordinator = coordinator,
            )
        }
    }

    override fun onResume() {
        super.onResume()
        val app = application as StarterApplication
        lifecycleScope.launch {
            app.container.playBilling?.onResume()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDeepLink(intent)
    }

    private fun handleDeepLink(intent: Intent) {
        when (deepLinks.handle(intent)) {
            is DeepLinkResult.Invalid,
            DeepLinkResult.Unsupported,
            -> Toast.makeText(this, getString(R.string.deep_link_unsupported), Toast.LENGTH_SHORT).show()
            else -> Unit
        }
    }
}
