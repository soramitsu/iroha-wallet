package org.sora.irohawallet.core

import android.content.Context
import androidx.core.content.edit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** A wallet's public side. Its key is only in the [SecretVault]. */
data class SavedWallet(val name: String, val publicKeyHex: String, val accountIds: Map<WalletNetwork, String>) {
    fun session(server: Server): WalletSession? =
        accountIds[server.network]?.let { WalletSession(server, it, publicKeyHex) }
}

/** Everything the app remembers between starts. All of it is public or a preference. */
data class SavedState(
    val wallets: List<SavedWallet> = emptyList(),
    val activeKey: String? = null,
    val server: Server = Server(WalletNetwork.Taira),
    val theme: String? = null,
    val language: String? = null,
) {
    val active: SavedWallet? get() = wallets.firstOrNull { it.publicKeyHex == activeKey } ?: wallets.firstOrNull()
}

interface WalletStore {
    fun load(): SavedState
    fun save(state: SavedState)
}

class PreferencesWalletStore(context: Context) : WalletStore {
    private val preferences = context.getSharedPreferences("wallet", Context.MODE_PRIVATE)

    override fun load(): SavedState = decodeSavedState(preferences.getString(KEY, null))

    override fun save(state: SavedState) = preferences.edit { putString(KEY, encodeSavedState(state)) }

    private companion object {
        const val KEY = "state-v1"
    }
}

fun encodeSavedState(state: SavedState): String = JsonObject(
    buildMap {
        put(
            "wallets",
            JsonArray(
                state.wallets.map { wallet ->
                    JsonObject(
                        mapOf(
                            "name" to JsonPrimitive(wallet.name),
                            "publicKey" to JsonPrimitive(wallet.publicKeyHex),
                            "accounts" to JsonObject(
                                wallet.accountIds.entries.associate { (network, id) -> network.id to JsonPrimitive(id) },
                            ),
                        ),
                    )
                },
            ),
        )
        put("network", JsonPrimitive(state.server.network.id))
        if (!state.server.isOfficial) put("server", JsonPrimitive(state.server.origin))
        state.activeKey?.let { put("active", JsonPrimitive(it)) }
        state.theme?.let { put("theme", JsonPrimitive(it)) }
        state.language?.let { put("language", JsonPrimitive(it)) }
    },
).toString()

/** Damaged data gives the first-run state; the keys in the vault are not touched. */
fun decodeSavedState(text: String?): SavedState {
    if (text == null) return SavedState()
    return try {
        val root = Json.parseToJsonElement(text).jsonObject
        val network = WalletNetwork.forId(root["network"]?.jsonPrimitive?.content) ?: WalletNetwork.Taira
        SavedState(
            wallets = root["wallets"]?.jsonArray.orEmpty().map { item ->
                val wallet = item.jsonObject
                SavedWallet(
                    name = wallet.getValue("name").jsonPrimitive.content,
                    publicKeyHex = wallet.getValue("publicKey").jsonPrimitive.content,
                    accountIds = wallet.getValue("accounts").jsonObject.entries.mapNotNull { (id, account) ->
                        WalletNetwork.forId(id)?.let { it to account.jsonPrimitive.content }
                    }.toMap(),
                )
            },
            activeKey = root["active"]?.jsonPrimitive?.content,
            server = root["server"]?.jsonPrimitive?.content?.let { Server.parse(network, it) } ?: Server(network),
            theme = root["theme"]?.jsonPrimitive?.content,
            language = root["language"]?.jsonPrimitive?.content,
        )
    } catch (_: IllegalArgumentException) {
        SavedState()
    } catch (_: NoSuchElementException) {
        SavedState()
    }
}
