package app.codexusage.ui

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.runtime.getValue
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.codexusage.CodexUsageApp
import app.codexusage.core.bestEffort
import app.codexusage.data.AppSettings
import app.codexusage.ui.theme.CodexUsageTheme

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels {
        MainViewModel.Factory((application as CodexUsageApp).container)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val s = settings ?: AppSettings()
            CodexUsageTheme(mode = s.theme, dynamicColor = s.dynamicColor) {
                AppNavHost(viewModel)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.onAppVisible()
    }
}

/** Opens an official OpenAI page in a Custom Tab (falls back to the default browser). */
fun openOfficialPage(context: Context, url: String) {
    val uri = url.toUri()
    require(uri.scheme == "https") { "Only HTTPS links are opened" }
    runCatching {
        CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(context, uri)
    }.onFailure {
        bestEffort {
            context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, uri))
        }
    }
}
