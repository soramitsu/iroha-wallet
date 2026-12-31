package org.sora.irohawallet

import android.content.Context
import android.content.Intent
import org.sora.irohawallet.core.CallMedia
import org.sora.irohawallet.core.SavedState
import org.sora.irohawallet.core.SavedWallet
import org.sora.irohawallet.core.SecretVault
import org.sora.irohawallet.core.Server
import org.sora.irohawallet.core.WalletNetwork
import org.sora.irohawallet.core.WalletService
import org.sora.irohawallet.core.WalletStore
import org.sora.irohawallet.ui.LaunchOptions

/** The sample app: made-up data and nothing kept, so no real key can end up here. */
object AppEnvironment {
    fun service(
        @Suppress("unused") context: Context,
        @Suppress("unused") vault: SecretVault,
        options: LaunchOptions,
    ): WalletService = SampleWalletService(isRestarted = options.isRestarted)

    fun callMedia(@Suppress("unused") context: Context): CallMedia = SampleCallMedia()

    fun vault(@Suppress("unused") context: Context): SecretVault = MemoryVault()

    fun store(@Suppress("unused") context: Context, options: LaunchOptions): WalletStore = MemoryStore(options)

    /**
     * `adb shell am start -n jp.co.soramitsu.irohawallet.sample/org.sora.irohawallet.MainActivity
     * --es screen staking --es theme light --es language ja-JP --ez empty true --ez restarted true`
     */
    fun launchOptions(intent: Intent?) = LaunchOptions(
        screen = intent?.getStringExtra("screen"),
        theme = intent?.getStringExtra("theme"),
        language = intent?.getStringExtra("language"),
        isEmpty = intent?.getBooleanExtra("empty", false) ?: false,
        isRestarted = intent?.getBooleanExtra("restarted", false) ?: false,
    )
}

private class MemoryVault : SecretVault {
    private val keys = HashMap<String, ByteArray>()

    override fun store(publicKeyHex: String, privateKey: ByteArray) {
        keys[publicKeyHex] = privateKey.copyOf()
    }

    override fun contains(publicKeyHex: String) = true

    override fun <T> use(publicKeyHex: String, block: (ByteArray) -> T): T {
        val copy = keys[publicKeyHex]?.copyOf() ?: ByteArray(32)
        return try {
            block(copy)
        } finally {
            copy.fill(0)
        }
    }
}

private class MemoryStore(options: LaunchOptions) : WalletStore {
    private var state = SavedState(
        wallets = if (options.isEmpty) {
            emptyList()
        } else {
            listOf(
                SavedWallet(
                    "Hana",
                    "c5785e1865b708938aff8161d573006496663b1aa10834e396dc566869a2c66a",
                    mapOf(
                        WalletNetwork.Taira to "test" + SAMPLE_ACCOUNTS[0],
                        WalletNetwork.Minamoto to "sora" + SAMPLE_ACCOUNTS[0],
                    ),
                ),
            )
        },
        server = Server(if (options.isRestarted) WalletNetwork.Minamoto else WalletNetwork.Taira),
        theme = options.theme,
        language = options.language,
    )

    override fun load() = state

    override fun save(state: SavedState) {
        this.state = state
    }
}
