package org.sora.irohawallet.ui

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.sora.irohawallet.core.BackupFile
import org.sora.irohawallet.core.EncryptedBackup
import java.io.IOException
import java.io.InputStream

/** A backup file in the place that a person chose in the system's own picker. */
class DocumentFile(private val context: Context, private val uri: Uri) : BackupFile {
    override val name: String? by lazy { column(OpenableColumns.DISPLAY_NAME) }

    override suspend fun read(): String = withContext(Dispatchers.IO) {
        val bytes = context.contentResolver.openInputStream(uri)?.use(::bounded) ?: throw IOException("The file cannot be opened")
        EncryptedBackup.strictText(bytes)
    }

    override suspend fun write(text: String) = withContext(Dispatchers.IO) {
        val stream = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("The file cannot be written")
        stream.use { it.write(text.toByteArray()) }
    }

    override suspend fun discardIfEmpty() {
        withContext(Dispatchers.IO) {
            try {
                val isEmpty = context.contentResolver.openInputStream(uri)?.use { it.read() < 0 } == true
                if (isEmpty) DocumentsContract.deleteDocument(context.contentResolver, uri)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Some places cannot delete. An empty file does no harm there.
            }
        }
    }

    private fun column(name: String): String? = try {
        context.contentResolver.query(uri, arrayOf(name), null, null, null)?.use { row ->
            if (row.moveToFirst() && !row.isNull(0)) row.getString(0) else null
        }
    } catch (_: RuntimeException) {
        // A name is only shown, so a file without one can still be used.
        null
    }

    private fun bounded(stream: InputStream): ByteArray {
        val buffer = ByteArray(EncryptedBackup.MAX_BYTES + 1)
        var size = 0
        while (size < buffer.size) {
            val count = stream.read(buffer, size, buffer.size - size)
            if (count < 0) return buffer.copyOf(size)
            size += count
        }
        throw IOException("The file is too large for a backup")
    }
}
