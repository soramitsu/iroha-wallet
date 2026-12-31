package org.sora.irohawallet

import android.content.Context
import android.content.Intent
import org.hyperledger.iroha.sdk.client.transport.OkHttpTransportExecutor
import org.sora.irohawallet.core.Bip39
import org.sora.irohawallet.core.CallMedia
import org.sora.irohawallet.core.KeystoreVault
import org.sora.irohawallet.core.PreferencesWalletStore
import org.sora.irohawallet.core.SecretVault
import org.sora.irohawallet.core.WalletService
import org.sora.irohawallet.core.WalletStore
import org.sora.irohawallet.live.LiveWalletService
import org.sora.irohawallet.live.OkHttpRelays
import org.sora.irohawallet.live.SavedPins
import org.sora.irohawallet.live.WebCall
import org.sora.irohawallet.live.walletHttpClient
import org.sora.irohawallet.ui.LaunchOptions

/** The real app: the live ledger, the Keystore vault and nothing made up. */
object AppEnvironment {
    private val http = walletHttpClient()

    fun service(context: Context, vault: SecretVault, @Suppress("unused") options: LaunchOptions): WalletService = LiveWalletService(
        executor = OkHttpTransportExecutor(http),
        relays = OkHttpRelays(http),
        vault = vault,
        bip39 = Bip39.fromAssets(context),
        pins = SavedPins(context.getSharedPreferences("endpoint-identity", Context.MODE_PRIVATE)),
    )

    /** The call page comes with the app and runs in the system's web view. */
    fun callMedia(context: Context): CallMedia = WebCall(context)

    fun vault(context: Context): SecretVault = KeystoreVault(context)

    fun store(context: Context, @Suppress("unused") options: LaunchOptions): WalletStore = PreferencesWalletStore(context)

    /** Other apps must not steer the real wallet, so nothing is read from the intent. */
    fun launchOptions(@Suppress("unused") intent: Intent?) = LaunchOptions()
}
