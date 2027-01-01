package org.sora.irohawallet

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import org.sora.irohawallet.core.AppModel
import org.sora.irohawallet.core.Bip39
import org.sora.irohawallet.core.WalletLink
import org.sora.irohawallet.ui.LaunchOptions
import org.sora.irohawallet.ui.WalletApp

class MainActivity : ComponentActivity() {
    private lateinit var options: LaunchOptions
    private var isDark: Boolean? = null

    /**
     * The bars follow the theme chosen in the app, not only the system's. The activity library
     * keeps the first style it gets and applies it again whenever the configuration changes, so
     * this one style looks up the theme each time.
     */
    private val bars = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { resources ->
        isDark ?: (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)
    }

    private val app: AppModel by viewModels {
        viewModelFactory {
            initializer {
                val vault = AppEnvironment.vault(applicationContext)
                val service = AppEnvironment.service(applicationContext, vault, options)
                AppModel(service, vault, AppEnvironment.store(applicationContext, options))
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(bars, bars)
        options = AppEnvironment.launchOptions(intent)
        val bip39 = Bip39.fromAssets(this)
        val isStill = Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        // The list of recent apps starts the activity with its old link once more.
        val isRepeated = savedInstanceState != null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (!isRepeated) takeLink(intent)
        setContent {
            WalletApp(app, bip39, options, isStill) {
                isDark = it
                enableEdgeToEdge(bars, bars)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        takeLink(intent)
    }

    private fun takeLink(intent: Intent) {
        if (intent.action == Intent.ACTION_VIEW) WalletLink.parse(intent.dataString)?.let(app::open)
    }
}
