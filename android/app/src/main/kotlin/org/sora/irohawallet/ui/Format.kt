package org.sora.irohawallet.ui

import android.content.ClipData
import android.icu.text.DisplayContext
import android.icu.text.MeasureFormat
import android.icu.text.RelativeDateTimeFormatter
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.icu.util.ULocale
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.toClipEntry
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.sora.irohawallet.core.DisplayQuantity
import org.sora.irohawallet.core.Quantity
import org.sora.irohawallet.core.XOR_ASSET_ID
import org.sora.irohawallet.core.shortId
import org.sora.irohawallet.design.LocalCopy
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

private const val MINUTE_MS = 60_000L
private const val HOUR_MS = 60 * MINUTE_MS
private const val DAY_MS = 24 * HOUR_MS
private const val COPIED_MS = 1_800L

val currentLocale: Locale
    @Composable @ReadOnlyComposable
    get() = LocalCopy.current.language.locale

@Composable
@ReadOnlyComposable
fun Quantity.shown(): DisplayQuantity = DisplayQuantity.of(this, currentLocale)

/** "12.5 XOR" in the chosen language. */
@Composable
@ReadOnlyComposable
fun amountText(quantity: Quantity, assetId: String?, name: String? = null): String =
    "${quantity.shown().text} ${assetName(assetId, name)}"

/** The name an asset goes by here, or its shortened ID. A crest never stands in for either. */
fun assetName(assetId: String?, name: String? = null): String = when {
    assetId == null -> "—"
    assetId == XOR_ASSET_ID -> "XOR"
    !name.isNullOrBlank() -> name
    else -> shortId(assetId, head = 6, tail = 4)
}

@Composable
@ReadOnlyComposable
fun numberText(value: Long): String = NumberFormat.getIntegerInstance(currentLocale).format(value)

/** 250 basis points as "2.5%". */
@Composable
@ReadOnlyComposable
fun commissionText(basisPoints: Int): String = NumberFormat.getPercentInstance(currentLocale)
    .apply { maximumFractionDigits = 2 }
    .format(basisPoints.toBigDecimal().movePointLeft(4))

@Composable
@ReadOnlyComposable
fun percentText(part: Double): String = NumberFormat.getPercentInstance(currentLocale)
    .apply { maximumFractionDigits = 1 }
    .format(part)

fun dateTimeText(timestampMs: Long, locale: Locale): String = DateTimeFormatter
    .ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
    .withLocale(locale)
    .withZone(ZoneId.systemDefault())
    .format(Instant.ofEpochMilli(timestampMs))

@Composable
@ReadOnlyComposable
fun dateTimeText(timestampMs: Long): String = dateTimeText(timestampMs, currentLocale)

/** "12 min. ago" for the last week, then the date. */
fun ageText(timestampMs: Long, nowMs: Long, locale: Locale): String {
    val age = nowMs - timestampMs
    if (age < 0 || age >= 7 * DAY_MS) {
        return DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
            .withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(timestampMs))
    }
    val formatter = RelativeDateTimeFormatter.getInstance(
        ULocale.forLocale(locale),
        null,
        RelativeDateTimeFormatter.Style.SHORT,
        DisplayContext.CAPITALIZATION_FOR_STANDALONE,
    )
    fun ago(amount: Long, unit: RelativeDateTimeFormatter.RelativeUnit) =
        formatter.format(amount.toDouble(), RelativeDateTimeFormatter.Direction.LAST, unit)
    return when {
        age < MINUTE_MS -> formatter.format(
            RelativeDateTimeFormatter.Direction.PLAIN,
            RelativeDateTimeFormatter.AbsoluteUnit.NOW,
        )
        age < HOUR_MS -> ago(age / MINUTE_MS, RelativeDateTimeFormatter.RelativeUnit.MINUTES)
        age < DAY_MS -> ago(age / HOUR_MS, RelativeDateTimeFormatter.RelativeUnit.HOURS)
        else -> ago(age / DAY_MS, RelativeDateTimeFormatter.RelativeUnit.DAYS)
    }
}

@Composable
fun ageText(timestampMs: Long): String = ageText(timestampMs, System.currentTimeMillis(), currentLocale)

/** A span such as "2 hr" in the chosen language. */
@Composable
@ReadOnlyComposable
fun spanText(milliseconds: Long): String {
    val format = MeasureFormat.getInstance(currentLocale, MeasureFormat.FormatWidth.SHORT)
    val (amount, unit) = when {
        milliseconds >= DAY_MS -> milliseconds / DAY_MS to MeasureUnit.DAY
        milliseconds >= HOUR_MS -> milliseconds / HOUR_MS to MeasureUnit.HOUR
        milliseconds >= MINUTE_MS -> milliseconds / MINUTE_MS to MeasureUnit.MINUTE
        else -> milliseconds / 1_000 to MeasureUnit.SECOND
    }
    return format.format(Measure(amount, unit))
}

/** Copies text and is true for a moment afterwards, so the button can say so. */
class Copier(private val copyText: (String) -> Unit, private val isRecent: () -> Boolean) {
    val justCopied: Boolean get() = isRecent()

    fun copy(text: String) = copyText(text)
}

@Composable
fun rememberCopier(): Copier {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var recent by remember { mutableStateOf(false) }
    return remember(clipboard) {
        Copier(
            copyText = { text ->
                scope.launch {
                    clipboard.setClipEntry(ClipData.newPlainText("Iroha Wallet", text).toClipEntry())
                    recent = true
                    delay(COPIED_MS)
                    recent = false
                }
            },
            isRecent = { recent },
        )
    }
}
