package org.sora.irohawallet.core

import java.util.Locale

enum class AmountProblem { NotAnAmount, Zero, TooManyDecimals, MoreThanBalance }

/** What is wrong with a typed amount, or null when it is fine or still empty. */
fun amountProblem(text: String, locale: Locale, balance: Quantity?, scale: Int = XOR_SCALE): AmountProblem? {
    if (text.isBlank()) return null
    val quantity = Quantity.parseInput(text, locale)
    return when {
        quantity == null -> AmountProblem.NotAnAmount
        quantity.isZero -> AmountProblem.Zero
        !quantity.fitsScale(scale) -> AmountProblem.TooManyDecimals
        balance != null && quantity > balance -> AmountProblem.MoreThanBalance
        else -> null
    }
}

/** What is on the send form. The rules are here, away from the screen, so tests can reach them. */
data class SendForm(
    val recipient: String = "",
    val assetId: String? = null,
    val amount: String = "",
    val memo: String = "",
) {
    fun quantity(locale: Locale): Quantity? = Quantity.parseInput(amount, locale)

    fun amountProblem(locale: Locale, balance: Quantity?): AmountProblem? =
        amountProblem(amount, locale, balance, if (assetId == XOR_ASSET_ID) XOR_SCALE else Quantity.MAX_SCALE)

    fun isReady(locale: Locale, balance: Quantity?): Boolean =
        recipient.isNotBlank() && assetId != null && quantity(locale) != null && amountProblem(locale, balance) == null

    /** A scanned request fills the form; a person still reviews everything. */
    fun filledFrom(request: PaymentRequest): SendForm = copy(
        recipient = request.accountId,
        assetId = request.assetId ?: assetId,
        amount = request.amount?.literal ?: amount,
        memo = request.note ?: memo,
    )

    companion object {
        const val MAX_MEMO = 256
    }
}
