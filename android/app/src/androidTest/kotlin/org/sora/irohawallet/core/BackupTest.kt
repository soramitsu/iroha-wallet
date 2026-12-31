package org.sora.irohawallet.core

import android.app.ActivityManager
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.sora.irohawallet.ui.DocumentFile
import java.io.File
import java.io.IOException
import java.time.Instant
import kotlin.time.measureTimedValue

/** The encrypted backup with a device's own memory limit, cipher and files. */
@RunWith(AndroidJUnit4::class)
class BackupTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val backups = EncryptedBackup(Bip39.fromAssets(context))
    private val file = File(context.cacheDir, "backup-test.json")

    /** Written by the desktop wallet. */
    private val desktop = JSONObject(instrumentation.context.assets.open("backup-vectors.json").bufferedReader().use { it.readText() })

    @After
    fun clear() {
        file.delete()
    }

    @Test
    fun theDesktopsFileOpensAndAWrongPasswordDoesNot() = runBlocking {
        val memory = context.getSystemService(ActivityManager::class.java)
        val (backup, time) = measureTimedValue { backups.open(desktop.getString("file"), desktop.getString("password")) }
        Log.i("BackupTest", "opened in $time with ${memory.memoryClass} MB, large ${memory.largeMemoryClass} MB")
        assertEquals(desktop.getJSONObject("contents").getString("mnemonic"), backup.phrase)
        val wrong = assertThrows(WalletException::class.java) {
            runBlocking { backups.open(desktop.getString("file"), "a wrong password") }
        }
        assertEquals(WalletError.BackupLocked, wrong.error)
    }

    @Test
    fun aFileIsWrittenOverReadBackAndBounded() = runBlocking {
        val document = DocumentFile(context, Uri.fromFile(file))
        file.writeText("x".repeat(5_000))
        val phrase = "abandon ".repeat(11) + "about"
        val sealed = backups.seal(WalletBackup(phrase, Instant.now(), "花"), "a long password")
        document.write(sealed)
        assertEquals("nothing of the old file is left", sealed, document.read())
        assertEquals(phrase, backups.open(document.read(), "a long password").phrase)
        document.discardIfEmpty()
        assertTrue("a file with content stays", file.exists())

        file.writeBytes(ByteArray(EncryptedBackup.MAX_BYTES + 1) { 'x'.code.toByte() })
        assertThrows(IOException::class.java) { runBlocking { document.read() } }
        file.writeBytes(byteArrayOf(0xC3.toByte(), 0x28))
        assertThrows(IllegalArgumentException::class.java) { runBlocking { document.read() } }
        file.delete()
        assertThrows(IOException::class.java) { runBlocking { document.read() } }
        assertFalse(file.exists())
    }
}
