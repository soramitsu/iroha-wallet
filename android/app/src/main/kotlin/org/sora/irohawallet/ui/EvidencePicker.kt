package org.sora.irohawallet.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException
import org.sora.irohawallet.design.BodyText
import org.sora.irohawallet.design.ButtonKind
import org.sora.irohawallet.design.HelperText
import org.sora.irohawallet.design.Notice
import org.sora.irohawallet.design.Tone
import org.sora.irohawallet.design.WalletButton
import org.sora.irohawallet.design.generated.WalletColor
import org.sora.irohawallet.design.generated.WalletType
import org.sora.irohawallet.design.t
import java.io.IOException

/** Files stay on the device. Only their fingerprints are signed. */
@Composable
fun EvidencePicker(
    screen: Screen,
    title: String,
    evidence: List<String>,
    onChange: (List<String>) -> Unit,
    limit: Int = MAX_EVIDENCE_FILES,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var hasProblem by remember { mutableStateOf(false) }
    var isReading by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { files ->
        if (files.isEmpty()) return@rememberLauncherForActivityResult
        hasProblem = false
        isReading = true
        scope.launch {
            try {
                // A new choice replaces the only file there may be.
                val kept = if (limit == 1) emptyList() else evidence
                val hashes = files.take(limit).map { file -> hashFile(context, screen, file) }
                onChange((kept + hashes).distinct().take(limit))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                hasProblem = true
            } finally {
                isReading = false
            }
        }
    }
    BodyText(title, color = WalletColor.textStrong.color, style = WalletType.strong.text)
    HelperText(t("The files stay on this device. Only their fingerprints are recorded, so keep the originals."))
    evidence.forEach { MonoText(it) }
    if (hasProblem) Notice(t("The file could not be read"), t("Choose a file of up to 256 MB."), Tone.Danger)
    WalletButton(t("Add files"), { pick.launch(arrayOf("*/*")) }, kind = ButtonKind.Secondary, busy = isReading)
}

private const val MAX_EVIDENCE_FILES = 64
private const val MAX_EVIDENCE_FILE_BYTES = 256L * 1_024 * 1_024

private suspend fun hashFile(context: Context, screen: Screen, file: Uri): String = try {
    val size = context.contentResolver.query(file, arrayOf(OpenableColumns.SIZE), null, null, null)?.use {
        if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null
    }
    if (size != null && size > MAX_EVIDENCE_FILE_BYTES) throw IOException("The file is too large")
    context.contentResolver.openInputStream(file)?.use { screen.service.evidenceHash(it) }
        ?: throw IOException("The file cannot be opened")
} catch (cause: IOException) {
    throw WalletException(WalletError.Unexpected, cause)
}
