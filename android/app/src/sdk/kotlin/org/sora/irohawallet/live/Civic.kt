package org.sora.irohawallet.live

import org.sora.irohawallet.core.BallotAction
import org.sora.irohawallet.core.CaseMove
import org.sora.irohawallet.core.CaseRole
import org.sora.irohawallet.core.Citizenship
import org.sora.irohawallet.core.CourtRuling
import org.sora.irohawallet.core.Duty
import org.sora.irohawallet.core.DutyKind
import org.sora.irohawallet.core.EscrowCase
import org.sora.irohawallet.core.LedgerClock
import org.sora.irohawallet.core.OwnBallot
import org.sora.irohawallet.core.ParliamentBody
import org.sora.irohawallet.core.ProposalWindow
import org.sora.irohawallet.core.Referendum
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException

/** The signed Parliament and court reads. Who may do what comes from the ledger, never from here. */
internal class Civic(private val torii: Torii) {
    class Duties(val mine: List<Duty>, val others: Int)
    class Questions(val clock: LedgerClock, val referenda: List<Referendum>, val proposal: ProposalWindow?)

    suspend fun citizenship(caller: Caller): Citizenship {
        val capabilities = Answer.of(torii.read("/v1/gov/capabilities", caller = caller), "capabilities")
        val release = Answer.of(torii.read("/v1/gov/citizenship/release", caller = caller), "citizenship")
        return citizenship(caller.accountId, capabilities, release)
    }

    suspend fun questions(caller: Caller): Questions {
        val pages = pages("/v1/gov/referenda", caller, "referenda")
        return Questions(
            clock = clock(pages.first()),
            referenda = pages.flatMap { it.rows("referenda") }.map(::referendum),
            proposal = window(pages.first().inner("creation")),
        )
    }

    suspend fun duties(caller: Caller): Duties =
        duties(pages("/v1/gov/parliament/attempts", caller, "attempts").flatMap { it.rows("attempts") })

    suspend fun cases(caller: Caller): List<EscrowCase> =
        pages("/v1/gov/escrows", caller, "escrows").flatMap { it.rows("escrows") }.map(::case)

    suspend fun case(caller: Caller, id: String): EscrowCase? = try {
        case(Answer.of(torii.read("/v1/gov/escrows/${Torii.encoded(id)}", caller = caller), "escrow").inner("escrow"))
            .also { if (it.id != id) invalid("escrow.escrow_id") }
    } catch (cause: WalletException) {
        val refusal = cause.error as? WalletError.Refused
        // A server without this route says 404 too, and that is not the ledger's answer.
        if (refusal?.status == NOT_FOUND && refusal.code == "escrow_not_found") null else throw cause
    }

    /** Null for a wallet that is not a court member, which is an ordinary answer. */
    suspend fun docket(caller: Caller): List<EscrowCase>? = try {
        listOf("DISPUTED", "RESOLVED").flatMap { status ->
            pages("/v1/gov/court/disputes", caller, "docket", "status" to status).flatMap { it.rows("disputes") }
        }.map(::case)
    } catch (cause: WalletException) {
        val refusal = cause.error as? WalletError.Refused
        if (refusal?.status == FORBIDDEN && refusal.code == "court_permission_required") null else throw cause
    }

    private suspend fun pages(path: String, caller: Caller, where: String, vararg filter: Pair<String, String>): List<Answer> {
        val pages = ArrayList<Answer>()
        var cursor: String? = null
        do {
            val query = filter.toList() + ("limit" to PAGE.toString()) + listOfNotNull(cursor?.let { "cursor" to it })
            val page = Answer.of(torii.read(path, query, caller), where)
            if (page.long("version") != 1L) invalid("$where.version")
            pages += page
            val next = page.textOrNull("next_cursor")
            if (next != null && next == cursor) invalid("$where.next_cursor")
            cursor = next
        } while (cursor != null && pages.size < MAX_PAGES)
        return pages
    }

    companion object {
        private const val PAGE = 50
        private const val MAX_PAGES = 20
        private const val NOT_FOUND = 404
        private const val FORBIDDEN = 403

        fun clock(page: Answer): LedgerClock = page.inner("clock").run {
            LedgerClock(
                height = decimal("current_height"),
                timestampMs = decimal("current_block_timestamp_ms"),
                blockTimeMs = decimal("target_block_time_ms"),
            )
        }

        fun citizenship(accountId: String, capabilities: Answer, release: Answer): Citizenship {
            if (release.text("account_id") != accountId) invalid("citizenship.account_id")
            return Citizenship(
                isCitizen = release.flag("is_citizen"),
                bonded = release.quantityOrNull("bonded_amount"),
                releasable = release.flag("releasable"),
                requiredBond = capabilities.quantity("citizenship_bond_amount"),
                bondAssetId = capabilities.text("citizenship_asset_id"),
            )
        }

        fun window(creation: Answer): ProposalWindow? = if (!creation.flag("available")) {
            null
        } else {
            ProposalWindow(
                earliestStart = creation.decimal("earliest_start_height"),
                latestStart = creation.decimal("latest_start_height"),
                shortest = creation.decimal("minimum_window_blocks"),
                longest = creation.decimal("maximum_window_blocks"),
                titleMaxBytes = creation.long("title_max_bytes").toInt(),
                questionMaxBytes = creation.long("question_max_bytes").toInt(),
            )
        }

        fun referendum(row: Answer): Referendum {
            val proposal = row.innerOrNull("proposal")
            val ballot = row.innerOrNull("ballot")
            val tally = row.inner("tally")
            return Referendum(
                id = row.text("referendum_id"),
                title = proposal?.text("title"),
                question = proposal?.text("question"),
                proposer = proposal?.text("proposer"),
                status = row.choice("status"),
                isPrivate = when (row.text("mode")) {
                    "PLAIN" -> false
                    "ZK" -> true
                    else -> invalid("referenda.mode")
                },
                startHeight = row.decimal("start_height"),
                endHeight = row.decimal("end_height"),
                aye = tally.quantity("approve"),
                nay = tally.quantity("reject"),
                abstain = tally.quantity("abstain"),
                ballots = tally.decimal("ballots"),
                approved = row.innerOrNull("decision")?.flag("approved"),
                ownBallot = row.innerOrNull("own_ballot")?.run {
                    OwnBallot(choice("direction"), quantity("amount"), decimal("expiry_height"), quantity("weight"))
                },
                ballotAction = when (ballot?.textOrNull("action")) {
                    null -> null
                    "CAST_PLAIN_BALLOT" -> BallotAction.Cast
                    "UPDATE_PLAIN_CONVICTION" -> BallotAction.Strengthen
                    else -> invalid("referenda.ballot.action")
                },
                assetId = row.innerOrNull("policy")?.text("asset_definition_id"),
                minimumAmount = ballot?.quantity("minimum_amount"),
                minimumDurationBlocks = ballot?.decimal("minimum_duration_blocks"),
            )
        }

        fun duties(attempts: List<Answer>): Duties {
            val mine = attempts.flatMap { attempt ->
                attempt.rows("actions").map { action ->
                    Duty(
                        kind = when (action.text("kind")) {
                            "RECORD_INVITATION_RESPONSE" -> DutyKind.AnswerInvitation
                            "RECORD_ATTEMPT_ABSENCE" -> DutyKind.RecordAbsence
                            "ENDORSE_PUBLIC_FINDING" -> DutyKind.EndorseFinding
                            "REGISTER_BALLOT_PARTICIPANT", "RECORD_BALLOT_DROPOUT" -> DutyKind.PrivateBallot
                            else -> invalid("attempts.actions.kind")
                        },
                        body = ParliamentBody.of(action.text("body")),
                        attemptId = attempt.text("governance_attempt_id"),
                        electionAttemptId = action.textOrNull("election_attempt_id"),
                        bodyInstanceId = action.textOrNull("body_instance_id"),
                        assignmentId = action.textOrNull("assignment_id"),
                        deadlineHeight = action.decimalOrNull("deadline_height"),
                    )
                }
            }
            return Duties(mine, attempts.count { it.rows("actions").isEmpty() && it.textOrNull("terminal_height") == null })
        }

        fun case(row: Answer): EscrowCase = EscrowCase(
            id = row.text("escrow_id"),
            status = row.choice("status"),
            seller = row.text("seller"),
            buyer = row.textOrNull("buyer"),
            assetId = row.text("asset_definition_id"),
            amount = row.quantity("amount"),
            role = row.choiceOrNull<CaseRole>("caller_role"),
            moves = row.texts("actions").mapTo(HashSet()) {
                when (it) {
                    "ACCEPT_ASSET_ESCROW" -> CaseMove.Accept
                    "MARK_ESCROW_PAYMENT_SENT" -> CaseMove.MarkPaid
                    "RELEASE_ASSET_ESCROW" -> CaseMove.Release
                    "CANCEL_ASSET_ESCROW" -> CaseMove.Cancel
                    "OPEN_ESCROW_DISPUTE" -> CaseMove.OpenDispute
                    "RESOLVE_ESCROW_DISPUTE" -> CaseMove.Rule
                    else -> invalid("escrow.actions")
                }
            },
            createdAtMs = row.decimal("created_at_ms"),
            evidenceCount = row.texts("evidence_hashes").size,
            ruling = row.innerOrNull("resolution")?.run {
                CourtRuling(quantity("buyer_amount"), quantity("seller_amount"), text("resolver"), decimal("resolved_at_ms"))
            },
        )
    }
}
