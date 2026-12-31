package org.sora.irohawallet.core

/** Rules of public votes that the screens share. The ledger judges every vote again. */
object Voting {
    /** Time to read a review, sign and reach a block. */
    private const val SIGNING_MARGIN_MS = 5 * 60_000L
    private val LENGTHS_MS = listOf(1L, 24L, 3 * 24L, 7 * 24L, 14 * 24L).map { it * 3_600_000L }

    /** The shortest lock the ledger accepts now, and longer ones that count for more. */
    fun lockChoices(minimumBlocks: Long): List<Long> = listOf(minimumBlocks, minimumBlocks * 2, minimumBlocks * 4)

    /** The first start height the ledger still accepts after a normal signing delay. */
    fun startHeight(window: ProposalWindow, clock: LedgerClock): Long {
        val withMargin = window.earliestStart + blocksFor(SIGNING_MARGIN_MS, clock)
        // A network with a very short range still gets the middle of that range.
        return if (withMargin <= window.latestStart) {
            withMargin
        } else {
            window.earliestStart + (window.latestStart - window.earliestStart) / 2
        }
    }

    /** Voting lengths in blocks that the network allows, always with the longest one. */
    fun lengthChoices(window: ProposalWindow, clock: LedgerClock): List<Long> =
        LENGTHS_MS.map { blocksFor(it, clock) }.filter { it >= window.shortest && it < window.longest } + window.longest

    /** A voting window counts both its first and its last block. */
    fun closingHeight(start: Long, blocks: Long): Long = start + blocks - 1

    private fun blocksFor(milliseconds: Long, clock: LedgerClock): Long =
        if (clock.blockTimeMs <= 0) 0 else (milliseconds + clock.blockTimeMs - 1) / clock.blockTimeMs

    enum class TextProblem { Empty, TooLong, Characters }

    /** Judges a title or question by the rules the ledger applies to it. */
    fun textProblem(text: String, maximumBytes: Int, isMultiline: Boolean): TextProblem? = when {
        text.isEmpty() -> TextProblem.Empty
        text.toByteArray().size > maximumBytes -> TextProblem.TooLong
        text.any { isForbidden(it) } || (!isMultiline && '\n' in text) -> TextProblem.Characters
        else -> null
    }

    /** Control, separator and text-direction characters, except a line break. */
    private fun isForbidden(character: Char): Boolean = when (character.code) {
        0x0A -> false
        in 0x00..0x1F, in 0x7F..0x9F, 0x061C, 0x200E, 0x200F, 0x2028, 0x2029, in 0x202A..0x202E, in 0x2066..0x2069 -> true
        else -> false
    }
}

/** Gives the buyer an amount and the seller exactly the rest, or null when it is no part of the whole. */
fun splitForBuyer(total: Quantity, buyerAmount: Quantity): Pair<Quantity, Quantity>? =
    (total - buyerAmount)?.let { buyerAmount to it }
