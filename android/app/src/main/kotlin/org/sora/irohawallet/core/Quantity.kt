package org.sora.irohawallet.core

import java.math.BigDecimal
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.NumberFormat
import java.util.Locale

/**
 * An exact, non-negative ledger amount. There is no floating point anywhere: the value is a
 * decimal with at most [MAX_SCALE] decimals whose digits fit Iroha's signed 512-bit mantissa.
 */
@JvmInline
value class Quantity private constructor(val value: BigDecimal) : Comparable<Quantity> {
    /** The one spelling the ledger accepts: no grouping, exponent or trailing zeros. */
    val literal: String get() = value.toPlainString()

    val isZero: Boolean get() = value.signum() == 0

    override fun compareTo(other: Quantity): Int = value.compareTo(other.value)

    operator fun plus(other: Quantity): Quantity = requireNotNull(of(value + other.value)) { "Amount is too large" }

    /** Null when the result would be negative. */
    operator fun minus(other: Quantity): Quantity? = of(value - other.value)

    fun fitsScale(scale: Int): Boolean = value.scale() <= scale

    override fun toString(): String = literal

    companion object {
        const val MAX_SCALE = 28
        private const val MAX_MANTISSA_BITS = 511
        private val LITERAL = Regex("(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?")
        private const val MAX_LITERAL_LENGTH = 200

        val ZERO = Quantity(BigDecimal.ZERO)

        fun of(value: BigDecimal): Quantity? {
            if (value.signum() < 0) return null
            if (value.signum() == 0) return ZERO
            val stripped = value.stripTrailingZeros()
            val canonical = if (stripped.scale() < 0) stripped.setScale(0) else stripped
            val fits = canonical.scale() <= MAX_SCALE && canonical.unscaledValue().bitLength() <= MAX_MANTISSA_BITS
            return if (fits) Quantity(canonical) else null
        }

        /** Reads a ledger literal. Anything else is null, never a rounded guess. */
        fun parse(literal: String): Quantity? =
            if (literal.length <= MAX_LITERAL_LENGTH && LITERAL.matches(literal)) of(BigDecimal(literal)) else null

        fun require(literal: String): Quantity =
            parse(literal) ?: throw WalletException(WalletError.InvalidResponse("amount"))

        /**
         * Reads what a person typed: the language's own digits and decimal mark, or a point.
         * Grouping marks are refused, because "1.500" means two different amounts.
         */
        fun parseInput(text: String, locale: Locale): Quantity? {
            val decimalMark = DecimalFormatSymbols.getInstance(locale).decimalSeparator
            val normalized = buildString {
                for (character in text.trim()) {
                    val digit = Character.digit(character, 10)
                    append(
                        when {
                            digit >= 0 -> '0' + digit
                            character == decimalMark || character == ARABIC_DECIMAL_MARK -> '.'
                            else -> character
                        },
                    )
                }
            }
            return parse(normalized)
        }

        private const val ARABIC_DECIMAL_MARK = '٫'
    }
}

/** An amount as a person reads it: whole part grouped, and every decimal kept. */
data class DisplayQuantity(val whole: String, val decimals: String) {
    val text: String get() = whole + decimals

    companion object {
        fun of(quantity: Quantity, locale: Locale): DisplayQuantity {
            val format = NumberFormat.getIntegerInstance(locale)
            val symbols = (format as? DecimalFormat)?.decimalFormatSymbols ?: DecimalFormatSymbols.getInstance(locale)
            val fraction = quantity.literal.substringAfter('.', "")
            return DisplayQuantity(
                format.format(quantity.value.toBigInteger()),
                if (fraction.isEmpty()) {
                    ""
                } else {
                    symbols.decimalSeparator + fraction.map { symbols.zeroDigit + (it - '0') }.joinToString("")
                },
            )
        }
    }
}
