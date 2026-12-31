package org.sora.irohawallet.core

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.SecureRandom
import java.time.Instant

sealed interface SetupStep {
    data object Choose : SetupStep

    /** The only moment the phrase is on screen. */
    data class ShowPhrase(val words: List<String>) : SetupStep

    /** Asks for the words at [positions], counted from zero, to prove they were written down. */
    data class CheckPhrase(val positions: List<Int>, val isWrong: Boolean = false) : SetupStep

    /** The other way to keep the phrase: a file that only its password opens. */
    data class SaveBackup(val error: WalletError? = null, val isBusy: Boolean = false) : SetupStep
    data class Restore(val problem: PhraseProblem? = null) : SetupStep
    data class OpenBackup(val fileName: String? = null, val error: WalletError? = null, val isBusy: Boolean = false) : SetupStep

    /** The wallet in an opened backup. It is saved only when the person says so. */
    data class Found(val name: String?, val wallet: DerivedWallet) : SetupStep
    data class Saving(val restoring: Boolean) : SetupStep
    data class Failed(val error: WalletError, val back: SetupStep) : SetupStep
    data object Done : SetupStep
}

/**
 * Creates or restores a wallet. The phrase and a backup's password live in this object only
 * until the key is saved. They are never written anywhere, logged or put in an error.
 */
class SetupModel(
    private val service: WalletService,
    private val bip39: Bip39,
    private val save: (String, DerivedWallet, ByteArray) -> Unit,
    private val random: SecureRandom = SecureRandom(),
    private val worker: CoroutineDispatcher = Dispatchers.Default,
    private val backups: EncryptedBackup = EncryptedBackup(bip39, random, worker),
    private val now: () -> Long = System::currentTimeMillis,
) : ViewModel() {
    private class BackupPlan(val password: String, val name: String)

    private val mutable = MutableStateFlow<SetupStep>(SetupStep.Choose)
    val step: StateFlow<SetupStep> = mutable.asStateFlow()
    private var phrase: String? = null
    private var plan: BackupPlan? = null
    private var openedFile: String? = null
    private var job: Job? = null

    fun create(wordCount: Int = 24) {
        val fresh = bip39.generate(wordCount, random)
        phrase = fresh
        mutable.value = SetupStep.ShowPhrase(fresh.split(' '))
    }

    fun startRestore() {
        mutable.value = SetupStep.Restore()
    }

    // The written backup

    fun phraseWritten() {
        val count = (mutable.value as? SetupStep.ShowPhrase)?.words?.size ?: return
        val positions = generateSequence { random.nextInt(count) }.distinct().take(CHECKED_WORDS).toList().sorted()
        mutable.value = SetupStep.CheckPhrase(positions)
    }

    fun showPhraseAgain() {
        stop()
        phrase?.let { mutable.value = SetupStep.ShowPhrase(it.split(' ')) }
    }

    fun checkWords(answers: List<String>, name: String) {
        val step = mutable.value as? SetupStep.CheckPhrase ?: return
        val words = phrase?.split(' ') ?: return
        val matches = answers.size == step.positions.size &&
            step.positions.zip(answers).all { (at, answer) -> words[at] == Bip39.normalize(answer).lowercase() }
        if (matches) finish(words.joinToString(" "), name, step) else mutable.value = step.copy(isWrong = true)
    }

    fun restore(text: String, name: String) {
        val normalized = Bip39.normalize(text).lowercase()
        val problem = bip39.problem(normalized)
        if (problem != null) mutable.value = SetupStep.Restore(problem) else finish(normalized, name, SetupStep.Restore())
    }

    // The encrypted backup

    fun startBackup() {
        if (mutable.value is SetupStep.ShowPhrase) mutable.value = SetupStep.SaveBackup()
    }

    /** Keeps the password for the file that [saveBackup] gets next, or shows what is wrong with it. */
    fun planBackup(password: String, confirmation: String, name: String): Boolean {
        if ((mutable.value as? SetupStep.SaveBackup)?.isBusy != false) return false
        val error = when {
            !EncryptedBackup.isPassword(password) -> WalletError.BackupPasswordWeak
            password != confirmation -> WalletError.BackupPasswordsDiffer
            else -> null
        }
        plan = if (error == null) BackupPlan(password, name) else null
        mutable.value = SetupStep.SaveBackup(error)
        return error == null
    }

    /**
     * Seals the phrase into [file], reads the file back and opens it with the password. Only
     * then does the phrase count as backed up, and the wallet is saved. Null is a cancelled choice.
     */
    fun saveBackup(file: BackupFile?) {
        val plan = plan
        val phrase = phrase
        this.plan = null
        if (file == null || mutable.value !is SetupStep.SaveBackup) return
        if (plan == null || phrase == null) {
            viewModelScope.launch { file.discardIfEmpty() }
            return
        }
        mutable.value = SetupStep.SaveBackup(isBusy = true)
        job = viewModelScope.launch {
            val error = try {
                val sealed = backups.seal(WalletBackup(phrase, Instant.ofEpochMilli(now()), plan.name), plan.password)
                file.write(sealed)
                val saved = backups.open(file.read(), plan.password)
                if (saved.phrase == phrase) null else WalletError.BackupOfAnotherWallet
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (cause: Exception) {
                (cause as? WalletException)?.error ?: WalletError.BackupNotSaved
            } finally {
                withContext(NonCancellable) { file.discardIfEmpty() }
            }
            if (error == null) finish(phrase, plan.name, SetupStep.SaveBackup()) else mutable.value = SetupStep.SaveBackup(error)
        }
    }

    fun startOpenBackup() {
        openedFile = null
        mutable.value = SetupStep.OpenBackup()
    }

    /** Reads a chosen file. Its password is asked for afterwards. */
    fun chooseBackup(file: BackupFile?) {
        if (file == null || mutable.value !is SetupStep.OpenBackup) return
        openedFile = null
        mutable.value = SetupStep.OpenBackup(isBusy = true)
        job = viewModelScope.launch {
            mutable.value = try {
                val text = file.read()
                if (EncryptedBackup.isBackup(text)) {
                    openedFile = text
                    SetupStep.OpenBackup(file.name ?: EncryptedBackup.FILE_NAME)
                } else {
                    SetupStep.OpenBackup(error = WalletError.BackupNotOpened)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                SetupStep.OpenBackup(error = WalletError.BackupNotOpened)
            }
        }
    }

    fun unlockBackup(password: String) {
        val step = mutable.value as? SetupStep.OpenBackup ?: return
        val file = openedFile ?: return
        if (step.isBusy) return
        mutable.value = step.copy(error = null, isBusy = true)
        job = viewModelScope.launch {
            try {
                val backup = backups.open(file, password)
                val wallet = service.derive(backup.phrase)
                phrase = backup.phrase
                mutable.value = SetupStep.Found(backup.name, wallet)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (cause: Exception) {
                mutable.value = step.copy(error = cause.asWalletError(), isBusy = false)
                return@launch
            }
            // An opened phrase does not wait in memory for ever.
            delay(FOUND_MS)
            phrase = null
            mutable.value = step.copy(error = WalletError.BackupTimedOut, isBusy = false)
        }
    }

    fun restoreFound(name: String) {
        if (mutable.value !is SetupStep.Found) return
        val found = phrase ?: return
        stop()
        finish(found, name, SetupStep.OpenBackup())
    }

    fun back() {
        when (val step = mutable.value) {
            is SetupStep.CheckPhrase, is SetupStep.SaveBackup -> showPhraseAgain()
            is SetupStep.OpenBackup -> {
                stop()
                startRestore()
            }
            is SetupStep.Found -> {
                stop()
                phrase = null
                startOpenBackup()
            }
            is SetupStep.Failed -> mutable.value = step.back
            is SetupStep.Saving, SetupStep.Done -> Unit
            else -> reset()
        }
    }

    fun reset() {
        stop()
        phrase = null
        openedFile = null
        mutable.value = SetupStep.Choose
    }

    private fun stop() {
        job?.cancel()
        job = null
        plan = null
    }

    private fun finish(phrase: String, name: String, from: SetupStep) {
        val isRestoring = from is SetupStep.Restore || from is SetupStep.OpenBackup
        mutable.value = SetupStep.Saving(isRestoring)
        viewModelScope.launch {
            // A restored phrase is typed or unlocked again after a failure; a new one must not get lost.
            if (isRestoring) this@SetupModel.phrase = null
            mutable.value = try {
                val derived = service.derive(phrase)
                withContext(worker) {
                    val key = bip39.privateKey(phrase)
                    try {
                        save(name.trim(), derived, key)
                    } finally {
                        key.fill(0)
                    }
                }
                this@SetupModel.phrase = null
                openedFile = null
                SetupStep.Done
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (cause: Exception) {
                SetupStep.Failed(cause.asWalletError(), from)
            }
        }
    }

    override fun onCleared() {
        phrase = null
        plan = null
        openedFile = null
    }

    private companion object {
        const val CHECKED_WORDS = 3
        const val FOUND_MS = 120_000L
    }
}
