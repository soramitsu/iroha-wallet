package org.sora.irohawallet.core

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.sora.irohawallet.TestResources
import org.sora.irohawallet.text
import java.io.File
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class EncryptedBackupTest {
    private val bip39 = Bip39(TestResources.words())
    private val backups = EncryptedBackup(bip39)

    /** Written by js/electron/encryptedBackup.ts. */
    private val desktop = TestResources.vector("backup-vectors")
    private val file = desktop.text("file")
    private val password = desktop.text("password")

    private fun refusal(file: String, password: String = this.password): WalletError =
        assertThrows(WalletException::class.java) { runBlocking { backups.open(file, password) } }.error

    @Test
    fun `the desktop's own file opens`() = runBlocking {
        val contents = desktop.getValue("contents") as kotlinx.serialization.json.JsonObject
        val backup = backups.open(file, password)
        assertEquals(contents.text("mnemonic"), backup.phrase)
        assertEquals(contents.text("displayName"), backup.name)
        assertEquals(contents.text("domain"), backup.domain)
        assertEquals(Instant.parse(contents.text("createdAt")), backup.createdAt)
        assertFalse("abandon" in backup.toString())
        // Only the values count, not how the file is laid out.
        assertEquals(backup.phrase, backups.open(" " + file.replace(",\"p\":1", "").replace("\"r\":8", "\"p\":1,\n \"r\":8"), password).phrase)
    }

    @Test
    fun `a wrong password and a changed file are the same to a person`() {
        assertEquals(WalletError.BackupLocked, refusal(file, "$password!"))
        assertEquals(WalletError.BackupLocked, refusal(file, "short"))
        for (name in listOf("salt", "iv", "tag", "ciphertext")) {
            val start = file.indexOf("\"$name\":\"") + name.length + 4
            val changed = file.replaceRange(start, start + 1, if (file[start] == 'A') "B" else "A")
            assertEquals(name, WalletError.BackupLocked, refusal(changed))
        }
    }

    @Test
    fun `only the exact form is a backup`() {
        assertTrue(EncryptedBackup.isBackup(file))
        val others = listOf(
            "", "{}", "[]", "null", "no", file.dropLast(1), "$file$file",
            file.replace("backup/v1", "backup/v2"),
            file.replace("131072", "16384"), file.replace("131072", "\"131072\""), file.replace("\"r\":8", "\"r\":8.0"),
            file.replace("\"keyLength\":32", "\"keyLength\":16"),
            file.replace("aes-256-gcm", "aes-128-gcm"), file.replace("\"scrypt\"", "\"pbkdf2\""),
            file.replace("{\"schema\"", "{\"note\":1,\"schema\""), file.replace(",\"p\":1", ""),
            file.replace("\"p\":1", "\"p\":1,\"p\":1"), file.replace("\"p\":1", "\"p\":1,\"\\u0070\":1"),
            file.replace("\"kdf\":", "\"kdf\":{},\"kdf\":"),
            file.replace("\"salt\":\"eaMJ", "\"salt\":\"eaM"), file.replace("PqQ==\"", "PqR==\""), file.replace("PqQ==\"", "PqQ\""),
            file + " ".repeat(EncryptedBackup.MAX_BYTES), file.replace("\"p\"", "\"\uD800\""),
        )
        others.forEach { assertFalse(it.take(200), EncryptedBackup.isBackup(it)) }
        assertEquals(WalletError.BackupLocked, refusal(others.first()))
    }

    @Test
    fun `a file of this app has the desktop's form and only ciphertext`() = runBlocking {
        val phrase = bip39.generate(24)
        val written = backups.seal(WalletBackup(phrase, Instant.ofEpochMilli(1_800_000_000_120), "\uFEFF 花 \"の\" "), password)
        val values = Regex("\"(salt|iv|tag|ciphertext)\":\"[^\"]*\"")
        assertEquals(file.replace(values, "$1"), written.replace(values, "$1"))
        assertTrue(EncryptedBackup.isBackup(written))
        (phrase.split(' ').filter { it.length > 4 } + listOf(password, "花", "ed25519")).forEach { assertFalse(it in written) }

        val backup = backups.open(written, password)
        assertEquals(phrase, backup.phrase)
        assertEquals("花 \"の\"", backup.name)
        assertNull(backup.domain)
        assertEquals(1_800_000_000_120, backup.createdAt.toEpochMilli())

        val again = backups.seal(WalletBackup(phrase, backup.createdAt), password)
        assertNotEquals("every file has its own salt and nonce", values.findAll(written).map { it.value }.toList(), values.findAll(again).map { it.value }.toList())
        assertNull(backups.open(again, password).name)
    }

    /** For the desktop's own decoder. The phrase and the password are the public ones of the test file. */
    @Test
    fun `a file for the other apps is written when somebody asks for it`() = runBlocking {
        val target = System.getProperty("irohaWalletWriteBackup").orEmpty()
        assumeTrue("no file was asked for", target.isNotEmpty())
        val written = backups.seal(WalletBackup("abandon ".repeat(11) + "about", Instant.now(), "花のウォレット"), password)
        assertEquals(12, backups.open(written, password).phrase.split(' ').size)
        File(target).writeText(written)
    }

    @Test
    fun `a password has 12 characters and at most 1024 bytes`() {
        assertFalse(EncryptedBackup.isPassword("a".repeat(11)))
        assertTrue(EncryptedBackup.isPassword("a".repeat(12)))
        assertFalse("a character outside the basic plane counts once", EncryptedBackup.isPassword("🌸".repeat(6)))
        assertTrue(EncryptedBackup.isPassword("🌸".repeat(12)))
        assertTrue(EncryptedBackup.isPassword("花".repeat(341)))
        assertFalse(EncryptedBackup.isPassword("花".repeat(342)))
        assertFalse(EncryptedBackup.isPassword("a".repeat(12) + "\uD83C"))
        val weak = assertThrows(WalletException::class.java) {
            runBlocking { backups.seal(WalletBackup(bip39.generate(12), Instant.EPOCH), "too short") }
        }
        assertEquals(WalletError.BackupPasswordWeak, weak.error)
    }

    @Test
    fun `there is one key at a time`() = runTest {
        val slow = EncryptedBackup(bip39, worker = StandardTestDispatcher(testScheduler))
        val first = async(start = CoroutineStart.UNDISPATCHED) { slow.open(file, password) }
        assertEquals(WalletError.BackupBusy, refusal(file))
        assertEquals(12, first.await().phrase.split(' ').size)
        assertEquals("the next one may start", WalletError.BackupLocked, refusal("{}"))
    }
}
