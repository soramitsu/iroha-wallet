package org.sora.irohawallet.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.sora.irohawallet.design.ButtonKind
import org.sora.irohawallet.design.HeadingText
import org.sora.irohawallet.design.HelperText
import org.sora.irohawallet.design.Notice
import org.sora.irohawallet.design.Panel
import org.sora.irohawallet.design.Tone
import org.sora.irohawallet.design.WalletButton
import org.sora.irohawallet.design.generated.WalletSpace
import org.sora.irohawallet.design.t
import java.io.IOException

/** Reads one QR code with the camera or from a picture. Nothing leaves the device. */
@Composable
fun QrScanner(title: String, description: String, onClose: () -> Unit, onRead: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isAllowed by remember { mutableStateOf(context.mayUseCamera()) }
    var wasRefused by remember { mutableStateOf(false) }
    var pictureFailed by remember { mutableStateOf(false) }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        isAllowed = allowed
        wasRefused = !allowed
    }
    val pickPicture = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                val text = withContext(Dispatchers.Default) { readPicture(context, uri) }
                if (text != null) onRead(text) else pictureFailed = true
            }
        }
    }
    LaunchedEffect(Unit) { if (!isAllowed) askCamera.launch(Manifest.permission.CAMERA) }
    BackHandler(onBack = onClose)
    Panel {
        HeadingText(title)
        HelperText(description)
        if (isAllowed) {
            CameraView(onRead)
        } else if (wasRefused) {
            Notice(
                t("Camera off"),
                t("Allow the camera for this app in the system settings, or choose a picture of the code."),
                Tone.Warning,
            ) {
                WalletButton(
                    t("Open settings"),
                    {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()),
                        )
                    },
                    kind = ButtonKind.Ghost,
                )
            }
        }
        if (pictureFailed) Notice(t("No code found"), t("This picture has no QR code the wallet can read."), Tone.Danger)
        Column(verticalArrangement = Arrangement.spacedBy(WalletSpace.x2)) {
            WalletButton(
                t("Upload QR image"),
                {
                    pictureFailed = false
                    pickPicture.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                Modifier.fillMaxWidth(),
                kind = ButtonKind.Secondary,
            )
            WalletButton(t("Cancel"), onClose, Modifier.fillMaxWidth(), kind = ButtonKind.Ghost)
        }
    }
}

private fun Context.mayUseCamera() =
    ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

@Composable
private fun CameraView(onRead: (String) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val read by rememberUpdatedState(onRead)
    val view = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    LaunchedEffect(owner) {
        val provider = ProcessCameraProvider.awaitInstance(context)
        val preview = Preview.Builder().build().apply { surfaceProvider = view.surfaceProvider }
        val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
        var isDone = false
        analysis.setAnalyzer(Dispatchers.Default.asExecutor()) { image ->
            val text = image.use(::readFrame)
            if (text != null) {
                launch {
                    if (!isDone) {
                        isDone = true
                        read(text)
                    }
                }
            }
        }
        try {
            provider.unbindAll()
            provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            awaitCancellation()
        } catch (_: IllegalArgumentException) {
            // No back camera; a picture of the code still works.
        } finally {
            provider.unbindAll()
        }
    }
    AndroidView({ view }, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(18.dp)))
}

/** The brightness plane of a camera frame is all a QR code needs. */
private fun readFrame(image: ImageProxy): String? {
    val plane = image.planes[0]
    val bytes = ByteArray(plane.buffer.remaining()).also(plane.buffer::get)
    return readQr(
        PlanarYUVLuminanceSource(bytes, plane.rowStride, image.height, 0, 0, image.width, image.height, false),
    )
}

private const val PICTURE_SIDE = 1_600

private fun readPicture(context: Context, uri: Uri): String? = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    val options = BitmapFactory.Options().apply {
        inSampleSize = (maxOf(bounds.outWidth, bounds.outHeight) / PICTURE_SIDE).coerceAtLeast(1)
    }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }?.let { bitmap ->
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        readQr(RGBLuminanceSource(bitmap.width, bitmap.height, pixels))
    }
} catch (_: IOException) {
    null
}
