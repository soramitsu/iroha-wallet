package org.sora.irohawallet.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.sora.irohawallet.TestResources
import org.sora.irohawallet.text
import java.io.IOException

private class FakeVault : SecretVault {
    val keys = mutableMapOf<String, ByteArray>()
    var failure: WalletException? = null

    override fun store(publicKeyHex: String, privateKey: ByteArray) {
        failure?.let { throw it }
        keys[publicKeyHex] = privateKey.copyOf()
    }

    override fun <T> use(publicKeyHex: String, block: (ByteArray) -> T): T =
        block(keys[publicKeyHex] ?: throw WalletException(WalletError.KeyMissing))

    override fun contains(publicKeyHex: String) = publicKeyHex in keys
}

private class FakeStore(var state: SavedState = SavedState()) : WalletStore {
    override fun load() = state
    override fun save(state: SavedState) {
        this.state = state
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ModelsTest {
    private val dispatcher = StandardTestDispatcher()
    private val vault = FakeVault()
    private val store = FakeStore()
    private val bip39 = Bip39(TestResources.words())
    private val derived = DerivedWallet("ab".repeat(32), WalletNetwork.entries.associateWith { "${it.id}Account" })

    private open inner class Service : FakeWalletService() {
        override suspend fun derive(phrase: String) = derived
        override suspend fun endpoint(server: Server) = matched(server)
    }

    @Before
    fun useTestDispatcher() = Dispatchers.setMain(dispatcher)

    @After
    fun restoreDispatcher() = Dispatchers.resetMain()

    private fun test(body: suspend TestScope.() -> Unit) = runTest(dispatcher) { body() }

    private fun setup(service: WalletService, app: AppModel) = SetupModel(service, bip39, app::add, worker = dispatcher)

    // Creating and restoring

    @Test
    fun `a new wallet is saved only after its words are repeated`() = test {
        val service = Service()
        val app = AppModel(service, vault, store)
        val setup = setup(service, app)
        setup.create()
        val words = (setup.step.value as SetupStep.ShowPhrase).words
        assertEquals(24, words.size)
        setup.phraseWritten()
        val check = setup.step.value as SetupStep.CheckPhrase
        assertEquals(3, check.positions.distinct().size)

        setup.checkWords(listOf("wrong", "wrong", "wrong"), "Hana")
        assertTrue((setup.step.value as SetupStep.CheckPhrase).isWrong)
        assertTrue(vault.keys.isEmpty())

        setup.checkWords(check.positions.map { " ${words[it].uppercase()} " }, " Hana ")
        advanceUntilIdle()
        assertEquals(SetupStep.Done, setup.step.value)
        assertEquals(SavedWallet("Hana", derived.publicKeyHex, derived.accountIds), store.state.active)
        assertArrayEquals(bip39.privateKey(words.joinToString(" ")), vault.keys[derived.publicKeyHex])
    }

    @Test
    fun `a phrase with a mistake is explained and not saved`() = test {
        val service = Service()
        val setup = setup(service, AppModel(service, vault, store))
        setup.startRestore()
        setup.restore("abandon ".repeat(12), "Hana")
        assertEquals(SetupStep.Restore(PhraseProblem.Checksum), setup.step.value)
        setup.restore("abandon ".repeat(11) + "About", "Hana")
        advanceUntilIdle()
        assertEquals(SetupStep.Done, setup.step.value)
        assertEquals(1, vault.keys.size)
    }

    @Test
    fun `without the vault there is no wallet`() = test {
        vault.failure = WalletException(WalletError.VaultUnavailable)
        val service = Service()
        val setup = setup(service, AppModel(service, vault, store))
        setup.restore("abandon ".repeat(11) + "about", "Hana")
        advanceUntilIdle()
        assertEquals(WalletError.VaultUnavailable, (setup.step.value as SetupStep.Failed).error)
        assertTrue(store.state.wallets.isEmpty())
        setup.back()
        assertEquals(SetupStep.Restore(), setup.step.value)
    }

    // Encrypted backups

    private class FakeFile(override val name: String? = "backup.json", var text: String = "") : BackupFile {
        var onWrite: (String) -> String = { it }
        var isDiscarded = false
        override suspend fun read() = text
        override suspend fun write(text: String) {
            this.text = onWrite(text)
        }
        override suspend fun discardIfEmpty() {
            if (text.isEmpty()) isDiscarded = true
        }
    }

    @Test
    fun `an encrypted backup counts only after its file was opened again`() = test {
        val service = Service()
        val setup = setup(service, AppModel(service, vault, store))
        setup.create()
        val phrase = (setup.step.value as SetupStep.ShowPhrase).words.joinToString(" ")
        setup.startBackup()
        assertFalse(setup.planBackup("too short", "too short", "Hana"))
        assertEquals(SetupStep.SaveBackup(WalletError.BackupPasswordWeak), setup.step.value)
        assertFalse(setup.planBackup(PASSWORD, "$PASSWORD ", "Hana"))
        assertEquals(SetupStep.SaveBackup(WalletError.BackupPasswordsDiffer), setup.step.value)

        // No place chosen.
        assertTrue(setup.planBackup(PASSWORD, PASSWORD, "Hana"))
        setup.saveBackup(null)
        assertEquals(SetupStep.SaveBackup(), setup.step.value)
        // The password was for one file only.
        val late = FakeFile()
        setup.saveBackup(late)
        advanceUntilIdle()
        assertTrue(late.isDiscarded)

        // A place that cannot be written, and one that gives something else back.
        for ((change, error) in listOf<Pair<(String) -> String, WalletError>>(
            { _: String -> throw IOException("full") } to WalletError.BackupNotSaved,
            { text: String -> text.replace("\"r\":8", "\"r\":9") } to WalletError.BackupLocked,
        )) {
            val broken = FakeFile().apply { onWrite = change }
            assertTrue(setup.planBackup(PASSWORD, PASSWORD, "Hana"))
            setup.saveBackup(broken)
            assertEquals(SetupStep.SaveBackup(isBusy = true), setup.step.value)
            advanceUntilIdle()
            assertEquals(SetupStep.SaveBackup(error), setup.step.value)
            assertEquals(broken.text.isEmpty(), broken.isDiscarded)
            assertTrue(vault.keys.isEmpty())
        }

        val file = FakeFile()
        assertTrue(setup.planBackup(PASSWORD, PASSWORD, "Hana"))
        setup.saveBackup(file)
        advanceUntilIdle()
        assertEquals(SetupStep.Done, setup.step.value)
        assertEquals("Hana", store.state.active?.name)
        assertArrayEquals(bip39.privateKey(phrase), vault.keys[derived.publicKeyHex])
        assertFalse(file.isDiscarded || phrase in file.text || PASSWORD in file.text)
        assertEquals(phrase, EncryptedBackup(bip39).open(file.text, PASSWORD).phrase)
    }

    @Test
    fun `an opened backup is restored only when the person says so`() = test {
        val desktop = TestResources.vector("backup-vectors")
        val service = Service()
        val setup = setup(service, AppModel(service, vault, store))
        setup.startOpenBackup()
        setup.chooseBackup(null)
        assertEquals(SetupStep.OpenBackup(), setup.step.value)
        setup.chooseBackup(FakeFile(text = "{}"))
        advanceUntilIdle()
        assertEquals(SetupStep.OpenBackup(error = WalletError.BackupNotOpened), setup.step.value)

        setup.chooseBackup(FakeFile(text = desktop.text("file")))
        advanceUntilIdle()
        assertEquals(SetupStep.OpenBackup("backup.json"), setup.step.value)
        setup.unlockBackup("a wrong password")
        assertTrue((setup.step.value as SetupStep.OpenBackup).isBusy)
        advanceUntilIdle()
        assertEquals(SetupStep.OpenBackup("backup.json", WalletError.BackupLocked), setup.step.value)

        setup.unlockBackup(desktop.text("password"))
        runCurrent()
        val found = SetupStep.Found("花のウォレット", derived)
        assertEquals(found, setup.step.value)
        assertTrue(vault.keys.isEmpty())
        advanceTimeBy(120_001)
        assertEquals(SetupStep.OpenBackup("backup.json", WalletError.BackupTimedOut), setup.step.value)
        setup.restoreFound("Hana")
        assertTrue("a phrase that timed out is gone", vault.keys.isEmpty())

        setup.unlockBackup(desktop.text("password"))
        runCurrent()
        assertEquals(found, setup.step.value)
        setup.restoreFound("Hana")
        advanceUntilIdle()
        assertEquals(SetupStep.Done, setup.step.value)
        val phrase = (desktop.getValue("contents") as JsonObject).text("mnemonic")
        assertArrayEquals(bip39.privateKey(phrase), vault.keys[derived.publicKeyHex])
    }

    @Test
    fun `leaving stops a backup that is being opened`() = test {
        val desktop = TestResources.vector("backup-vectors")
        val service = Service()
        val setup = setup(service, AppModel(service, vault, store))
        setup.startOpenBackup()
        setup.chooseBackup(FakeFile(text = desktop.text("file")))
        advanceUntilIdle()
        setup.unlockBackup(desktop.text("password"))
        setup.back()
        advanceUntilIdle()
        assertEquals(SetupStep.Restore(), setup.step.value)
        assertTrue(vault.keys.isEmpty())
    }

    // The app

    @Test
    fun `switching networks checks the new server`() = test {
        val asked = mutableListOf<WalletNetwork>()
        val app = AppModel(
            object : Service() {
                override suspend fun endpoint(server: Server): EndpointStatus {
                    asked += server.network
                    if (server.network == WalletNetwork.Minamoto) throw IOException("offline")
                    return matched(server)
                }
            },
            vault,
            store,
        )
        advanceUntilIdle()
        assertTrue(requireNotNull(app.connection.value.status).canWrite)
        app.chooseNetwork(WalletNetwork.Minamoto)
        assertNull("the old answer is not used for the new network", app.connection.value.status)
        advanceUntilIdle()
        assertEquals(WalletError.Offline, app.connection.value.error)
        assertEquals(listOf(WalletNetwork.Taira, WalletNetwork.Minamoto), asked)
        assertEquals(Server(WalletNetwork.Minamoto), store.state.server)
    }

    @Test
    fun `the same key is one wallet`() = test {
        val app = AppModel(Service(), vault, store)
        app.add("Hana", derived, ByteArray(32) { 1 })
        app.add("Kiku", DerivedWallet("cd".repeat(32), derived.accountIds), ByteArray(32) { 2 })
        assertEquals("Kiku", app.saved.value.active?.name)
        app.add("Hana again", derived, ByteArray(32) { 1 })
        assertEquals(listOf("Kiku", "Hana again"), app.saved.value.wallets.map { it.name })
        assertEquals("Hana again", app.saved.value.active?.name)
    }

    @Test
    fun `another server is used only after it proved the network, and never for writing`() = test {
        val answers = mutableMapOf<String, EndpointIdentity?>()
        val service = object : Service() {
            override suspend fun endpoint(server: Server): EndpointStatus {
                val identity = if (server.isOfficial) EndpointIdentity.Matched else answers[server.origin] ?: throw IOException("offline")
                return matched(server).copy(identity = identity)
            }
        }
        val app = AppModel(service, vault, store)
        advanceUntilIdle()
        val official = Server(WalletNetwork.Taira)

        app.checkServer("http://node.example")
        assertEquals(ServerCheck.NotAnAddress, app.serverCheck.value)
        app.checkServer("https://node.example")
        assertEquals(ServerCheck.Checking, app.serverCheck.value)
        advanceUntilIdle()
        assertEquals(ServerCheck.Failed(WalletError.Offline), app.serverCheck.value)
        answers["https://node.example"] = EndpointIdentity.Mismatched
        app.checkServer("https://node.example")
        advanceUntilIdle()
        assertEquals(ServerCheck.Refused(EndpointIdentity.Mismatched), app.serverCheck.value)
        assertEquals("the wallet stays where it was", official, store.state.server)
        assertTrue(requireNotNull(app.connection.value.status).canWrite)

        answers["https://node.example"] = EndpointIdentity.Matched
        app.checkServer(" https://node.example/ ")
        advanceUntilIdle()
        assertEquals(ServerCheck.Saved, app.serverCheck.value)
        assertEquals(Server(WalletNetwork.Taira, "https://node.example"), store.state.server)
        assertFalse(requireNotNull(app.connection.value.status).canWrite)

        app.useOfficialServer()
        assertEquals(official, store.state.server)
        advanceUntilIdle()
        assertTrue(requireNotNull(app.connection.value.status).canWrite)

        // A choice that was made meanwhile wins over a check that is still running.
        app.checkServer("https://node.example")
        app.chooseNetwork(WalletNetwork.Minamoto)
        advanceUntilIdle()
        assertEquals(Server(WalletNetwork.Minamoto), store.state.server)
    }

    @Test
    fun `a new network identity waits until the person accepts it`() = test {
        var found = EndpointIdentity.Mismatched
        val accepted = mutableListOf<Pair<Server, String>>()
        val service = object : Service() {
            override suspend fun endpoint(server: Server) = matched(server).copy(identity = found, networkId = "new")

            override suspend fun acceptIdentity(server: Server, networkId: String): EndpointStatus {
                accepted += server to networkId
                found = EndpointIdentity.Matched
                return endpoint(server)
            }
        }
        val app = AppModel(service, vault, store)
        app.acceptIdentity()
        advanceUntilIdle()
        for (other in EndpointIdentity.entries - EndpointIdentity.Replaced) {
            found = other
            app.checkConnection()
            advanceUntilIdle()
            app.acceptIdentity()
            advanceUntilIdle()
        }
        assertEquals("only a proven new identity can be accepted", emptyList<Any>(), accepted)

        found = EndpointIdentity.Replaced
        repeat(2) {
            app.checkConnection()
            advanceUntilIdle()
        }
        assertEquals("never by itself", emptyList<Any>(), accepted)
        assertFalse(requireNotNull(app.connection.value.status).canWrite)

        app.acceptIdentity()
        assertTrue(app.connection.value.isChecking)
        advanceUntilIdle()
        assertEquals(listOf<Any>(Server(WalletNetwork.Taira) to "new"), accepted)
        assertTrue(requireNotNull(app.connection.value.status).canWrite)
    }

    @Test
    fun `a link waits until its screen takes it`() = test {
        val app = AppModel(Service(), vault, store)
        app.open(requireNotNull(WalletLink.parse("iroha://connect?sid=1")))
        assertEquals("iroha://connect?sid=1", app.link.value?.text)
        app.linkTaken()
        assertNull(app.link.value)
    }

    // Reads

    @Test
    fun `a failed refresh keeps the last value and says so`() = test {
        var time = 1_000L
        var answer: () -> Int = { 1 }
        val model = LoadModel(now = { time }) { answer() }
        assertTrue(model.state.value.isLoading)
        advanceUntilIdle()
        assertEquals(Loaded(1, isLoading = false), model.state.value)

        answer = { throw WalletException(WalletError.TimedOut) }
        model.refreshIfStale()
        advanceUntilIdle()
        assertEquals("a fresh value is not read again", Loaded(1, isLoading = false), model.state.value)
        time = 1_001
        model.refreshIfStale(lastWriteAtMs = 1_001)
        advanceUntilIdle()
        assertEquals(Loaded(1, isLoading = false, error = WalletError.TimedOut), model.state.value)
        answer = { 2 }
        model.refreshIfStale()
        advanceUntilIdle()
        assertEquals("what failed is read again at the next visit", Loaded(2, isLoading = false), model.state.value)
    }

    private fun movement(id: String) = Movement(id, null, null, null, null, null, null, 1, true)

    @Test
    fun `activity adds older pages without repeating an entry`() = test {
        val model = ActivityModel(
            object : Service() {
                override suspend fun activity(session: WalletSession, cursor: String?) =
                    if (cursor == null) Page(listOf(movement("a"), movement("b")), "next") else Page(listOf(movement("b"), movement("c")), null)
            },
            TEST_SESSION,
        )
        advanceUntilIdle()
        model.loadMore()
        advanceUntilIdle()
        assertEquals(listOf("a", "b", "c"), model.state.value.items.map { it.id })
        assertNull(model.state.value.nextCursor)
    }

    // Writes

    @Test
    fun `an action goes from review to its block`() = test {
        val service = object : Service() {
            var isFeeChanged = false
            override suspend fun prepare(session: WalletSession, action: WalletAction) = review("first", action)
            override suspend fun confirm(token: String): ActionOutcome =
                if (!isFeeChanged) {
                    isFeeChanged = true
                    ActionOutcome.ReviewChanged(review("second"))
                } else {
                    assertEquals("second", token)
                    ActionOutcome.Finalized(FinalizedAction("hash", 9, "block"))
                }
        }
        val model = ActionModel(service, TEST_SESSION, now = { 42 })
        model.prepare(TEST_TRANSFER)
        assertEquals(ActionStep.Preparing(TEST_TRANSFER), model.step.value)
        advanceUntilIdle()
        model.confirm()
        advanceUntilIdle()
        assertTrue((model.step.value as ActionStep.Reviewing).feeChanged)
        model.confirm()
        advanceUntilIdle()
        assertEquals(9, (model.step.value as ActionStep.Finished).result.blockHeight)
        assertEquals(42, model.lastWriteAtMs)
    }

    @Test
    fun `a transaction that was sent is never called failed`() = test {
        val service = object : Service() {
            var confirmations = 0
            override suspend fun pending(session: WalletSession) = PendingAction(review(), "hash")
            override suspend fun confirm(token: String): ActionOutcome {
                confirmations += 1
                throw IOException("offline")
            }
        }
        val model = ActionModel(service, TEST_SESSION)
        advanceUntilIdle()
        assertEquals("found again after a restart of the screen", "hash", (model.step.value as ActionStep.Waiting).hash)
        model.confirm()
        advanceUntilIdle()
        assertEquals(1, service.confirmations)
        val step = model.step.value as ActionStep.Waiting
        assertFalse(step.isChecking)
        model.prepare(TEST_TRANSFER)
        assertEquals("the open result is not replaced", step, model.step.value)
    }

    @Test
    fun `a failed check signs nothing and says why`() = test {
        val cancelled = mutableListOf<String>()
        val service = object : Service() {
            override suspend fun prepare(session: WalletSession, action: WalletAction): ActionReview =
                throw WalletException(WalletError.NotEnoughFunds)

            override fun cancel(token: String) {
                cancelled += token
            }
        }
        val model = ActionModel(service, TEST_SESSION)
        model.prepare(TEST_TRANSFER)
        advanceUntilIdle()
        assertEquals(ActionStep.Failed(TEST_TRANSFER, WalletError.NotEnoughFunds), model.step.value)
        model.dismiss()
        assertEquals(ActionStep.Idle, model.step.value)
    }

    // Connections with apps

    @Test
    fun `an answer goes to the request that was shown`() = test {
        val offer = ConnectOffer("s", "App", null, "n", "r", "d", mayAskTransactions = false, messagePurposes = listOf("login"))
        val answers = mutableListOf<Pair<String, Boolean>>()
        var isClosed = false
        val channel = object : ConnectChannel {
            override val state = MutableStateFlow<ConnectState>(ConnectState.Offered(offer))
            override suspend fun answerOffer(approve: Boolean) {
                state.value = ConnectState.Asked(offer, ConnectRequest("7", ConnectContent.Message("login", "hi", "6869"), 2, "00"))
            }

            override suspend fun answerRequest(requestId: String, approve: Boolean) {
                answers += requestId to approve
                state.value = ConnectState.Waiting(offer)
            }

            override fun close() {
                isClosed = true
            }
        }
        val model = ConnectModel(
            object : Service() {
                override suspend fun openConnect(session: WalletSession, link: String): ConnectChannel {
                    if (link != "iroha://connect") throw WalletException(WalletError.UnreadableCode)
                    return channel
                }
            },
            TEST_SESSION,
        )
        model.open("https://example.com")
        advanceUntilIdle()
        assertEquals(WalletError.UnreadableCode, model.state.value.error)
        model.open(" iroha://connect ")
        advanceUntilIdle()
        model.answerOffer(true)
        advanceUntilIdle()
        model.answerRequest("7", false)
        advanceUntilIdle()
        assertEquals(listOf("7" to false), answers)
        model.close()
        assertTrue(isClosed)
        assertNull(model.state.value.connect)
    }

    @Test
    fun `a subscription offers only what the ledger takes in its state`() {
        fun changes(status: SubscriptionStatus, hasOpenCharge: Boolean) =
            Subscription("id", "plan", "provider", status, null, null, null, null, hasOpenCharge = hasOpenCharge).changes
        val end = SubscriptionChange.CancelAtPeriodEnd
        assertEquals(listOf(SubscriptionChange.Pause, SubscriptionChange.ChargeNow, end), changes(SubscriptionStatus.Active, false))
        assertEquals(listOf(end), changes(SubscriptionStatus.Active, true))
        assertEquals(listOf(end), changes(SubscriptionStatus.PastDue, true))
        assertEquals(listOf(SubscriptionChange.Resume), changes(SubscriptionStatus.Paused, false))
        assertEquals(listOf(SubscriptionChange.Keep), changes(SubscriptionStatus.Canceling, false))
        for (over in listOf(SubscriptionStatus.Canceled, SubscriptionStatus.Suspended, SubscriptionStatus.Unknown)) {
            assertTrue(changes(over, false).isEmpty())
        }
    }

    private companion object {
        const val PASSWORD = "correct horse battery"
    }
}
