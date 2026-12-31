package org.sora.irohawallet.core

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the wallet knows about its server, for the whole app. */
data class Connection(
    val status: EndpointStatus? = null,
    val isChecking: Boolean = false,
    val error: WalletError? = null,
)

/** What came of a server address that a person typed. */
sealed interface ServerCheck {
    data object Checking : ServerCheck
    data object NotAnAddress : ServerCheck

    /** The server answered, but did not prove to be the chosen network. */
    data class Refused(val identity: EndpointIdentity) : ServerCheck
    data class Failed(val error: WalletError) : ServerCheck
    data object Saved : ServerCheck
}

/** Saved wallets, the chosen network, preferences and the server check. */
class AppModel(val service: WalletService, private val vault: SecretVault, private val store: WalletStore) : ViewModel() {
    private val savedState = MutableStateFlow(store.load())
    val saved: StateFlow<SavedState> = savedState.asStateFlow()

    private val connectionState = MutableStateFlow(Connection())
    val connection: StateFlow<Connection> = connectionState.asStateFlow()

    /** False from the moment another wallet or network is chosen. */
    fun isCurrent(session: WalletSession): Flow<Boolean> =
        saved.map { it.active?.session(it.server) == session }.distinctUntilChanged()

    private val serverState = MutableStateFlow<ServerCheck?>(null)
    val serverCheck: StateFlow<ServerCheck?> = serverState.asStateFlow()

    private val linkState = MutableStateFlow<WalletLink?>(null)

    /** Waits here until its screen has taken it, also while a first wallet is made. */
    val link: StateFlow<WalletLink?> = linkState.asStateFlow()

    private var check: Job? = null
    private var candidate: Job? = null

    init {
        checkConnection()
    }

    fun checkConnection() = check { service.endpoint(it) }

    /** Accepts the new identity that the last check found and that the person was shown. */
    fun acceptIdentity() {
        val status = connectionState.value.status ?: return
        val networkId = status.networkId ?: return
        if (status.identity == EndpointIdentity.Replaced) check { service.acceptIdentity(it, networkId) }
    }

    private fun check(ask: suspend (Server) -> EndpointStatus) {
        check?.cancel()
        val server = savedState.value.server
        connectionState.value = Connection(isChecking = true)
        check = viewModelScope.launch {
            connectionState.value = try {
                Connection(status = ask(server))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (cause: Exception) {
                Connection(error = cause.asWalletError())
            }
        }
    }

    /** Another network starts with its own server. */
    fun chooseNetwork(network: WalletNetwork) {
        if (network != savedState.value.server.network) connect(Server(network))
    }

    fun useOfficialServer() = connect(Server(savedState.value.server.network))

    private fun connect(server: Server) {
        candidate?.cancel()
        serverState.value = null
        if (server == savedState.value.server) return
        change { copy(server = server) }
        checkConnection()
    }

    /** Uses the server at [address] only after it has proven to be the chosen network. */
    fun checkServer(address: String) {
        candidate?.cancel()
        val server = Server.parse(savedState.value.server.network, address)
        if (server == null) {
            serverState.value = ServerCheck.NotAnAddress
            return
        }
        serverState.value = ServerCheck.Checking
        candidate = viewModelScope.launch {
            serverState.value = try {
                val status = service.endpoint(server)
                if (status.identity == EndpointIdentity.Matched) {
                    check?.cancel()
                    change { copy(server = server) }
                    connectionState.value = Connection(status = status)
                    ServerCheck.Saved
                } else {
                    ServerCheck.Refused(status.identity)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (cause: Exception) {
                ServerCheck.Failed(cause.asWalletError())
            }
        }
    }

    fun open(link: WalletLink) {
        linkState.value = link
    }

    fun linkTaken() {
        linkState.value = null
    }

    fun chooseTheme(theme: String?) = change { copy(theme = theme) }

    fun chooseLanguage(tag: String?) = change { copy(language = tag) }

    fun activate(wallet: SavedWallet) = change { copy(activeKey = wallet.publicKeyHex) }

    fun rename(wallet: SavedWallet, name: String) = change {
        copy(wallets = wallets.map { if (it.publicKeyHex == wallet.publicKeyHex) it.copy(name = name) else it })
    }

    /** Saves the key first: a wallet in the list always has one. */
    fun add(name: String, derived: DerivedWallet, privateKey: ByteArray) {
        vault.store(derived.publicKeyHex, privateKey)
        val wallet = SavedWallet(name, derived.publicKeyHex, derived.accountIds)
        change {
            copy(
                wallets = wallets.filterNot { it.publicKeyHex == wallet.publicKeyHex } + wallet,
                activeKey = wallet.publicKeyHex,
            )
        }
    }

    fun hasKey(wallet: SavedWallet): Boolean = vault.contains(wallet.publicKeyHex)

    private fun change(edit: SavedState.() -> SavedState) {
        savedState.update(edit)
        store.save(savedState.value)
    }
}
