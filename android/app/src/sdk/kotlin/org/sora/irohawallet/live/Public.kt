package org.sora.irohawallet.live

import org.hyperledger.iroha.sdk.core.model.NetworkId
import org.hyperledger.iroha.sdk.json.Json
import org.sora.irohawallet.core.BridgeMessage
import org.sora.irohawallet.core.BridgeOverview
import org.sora.irohawallet.core.BridgeRoute
import org.sora.irohawallet.core.CloudLease
import org.sora.irohawallet.core.CloudLeaseQuery
import org.sora.irohawallet.core.NetworkLane
import org.sora.irohawallet.core.NetworkStats
import org.sora.irohawallet.core.Quantity
import org.sora.irohawallet.core.StakePosition
import org.sora.irohawallet.core.StakeReward
import org.sora.irohawallet.core.Unbonding
import org.sora.irohawallet.core.Validator
import org.sora.irohawallet.core.WalletException
import org.sora.irohawallet.core.XOR_ASSET_ID
import org.sora.irohawallet.core.XOR_SCALE
import java.time.Instant
import java.time.format.DateTimeParseException

/** Reads the answers about the network itself: lanes, staking, statistics, the bridge and SoraCloud. */
internal object Public {
    fun lanes(json: Json): List<NetworkLane> {
        val lifecycle = Answer.of(json, "lifecycle")
        if (lifecycle.long("version") != 1L) invalid("lifecycle.version")
        return lifecycle.rows("lanes").map { lane ->
            NetworkLane(
                id = lane.long("id"),
                alias = lane.text("alias"),
                dataspaceId = lane.unsigned("dataspace_id"),
                isPublic = when (lane.text("visibility")) {
                    "public" -> true
                    "restricted" -> false
                    else -> invalid("lifecycle.lanes.visibility")
                },
            )
        }
    }

    /** The first public lane of the first dataspace, as in the desktop wallet. */
    fun stakingLane(lanes: List<NetworkLane>): NetworkLane? =
        lanes.filter { it.isPublic }.minWithOrNull(compareBy({ it.dataspaceId }, { it.id }))

    fun validators(json: Json, laneId: Long): List<Validator> = laneRows(json, laneId, "validators").map { row ->
        val status = row.inner("status")
        Validator(
            laneId = laneId,
            accountId = row.text("validator"),
            peerId = row.text("peer_id"),
            alias = null,
            totalStake = stake(row, "total_stake"),
            selfStake = stake(row, "self_stake"),
            status = status.choice("type"),
            commissionBasisPoints = commission(row.inner("metadata")),
            activationHeight = row.longOrNull("activation_height"),
            isElected = when (row.text("authority_source")) {
                "staking" -> true
                "manifest" -> false
                else -> invalid("validators.authority_source")
            },
        )
    }.also { rows ->
        if (rows.any { it.selfStake > it.totalStake }) invalid("validators.self_stake")
        if (rows.distinctBy { it.accountId }.size != rows.size) invalid("validators.validator")
    }

    /** A validator without a valid published commission, or with a limit, takes no stake from others here. */
    private fun commission(metadata: Answer): Int? {
        if (COMMISSION !in metadata.names || "delegation_limit_xor_minor" in metadata.names) return null
        return try {
            metadata.long(COMMISSION).takeIf { it <= WHOLE_COMMISSION }?.toInt()
        } catch (_: WalletException) {
            null
        }
    }

    /** What [accountId] has bonded and is withdrawing in one lane. */
    fun stake(json: Json, laneId: Long, accountId: String): Pair<List<StakePosition>, List<Unbonding>> {
        val own = laneRows(json, laneId, "stake").filter { it.text("staker") == accountId }
        val positions = own.map { StakePosition(it.text("validator"), laneId, stake(it, "bonded")) }.filterNot { it.bonded.isZero }
        val unbonding = own.flatMap { row ->
            row.rows("pending_unbonds").map {
                Unbonding(
                    requestId = it.text("request_id"),
                    validator = row.text("validator"),
                    amount = stake(it, "amount"),
                    releaseAtMs = it.long("release_at_ms"),
                    liabilityEndHeight = it.long("liability_release_height"),
                )
            }
        }
        return positions to unbonding
    }

    fun rewards(json: Json, laneId: Long, accountId: String): List<StakeReward> = laneRows(json, laneId, "rewards").map { row ->
        val asset = row.text("asset").split('#')
        if (row.text("account") != accountId || asset.size != 2 || asset[0] != XOR_ASSET_ID) invalid("rewards.asset")
        StakeReward(XOR_ASSET_ID, stake(row, "amount"), row.flag("claimable"), laneId)
    }.also { if (it.size > 1) invalid("rewards.items") }

    private fun laneRows(json: Json, laneId: Long, where: String): List<Answer> {
        val answer = Answer.of(json, where).exactly("lane_id", "total", "items")
        val rows = answer.rows("items")
        if (answer.long("lane_id") != laneId || answer.long("total") != rows.size.toLong()) invalid("$where.lane_id")
        if (rows.any { it.long("lane_id") != laneId }) invalid("$where.items.lane_id")
        return rows
    }

    private fun stake(row: Answer, name: String): Quantity =
        row.quantity(name).takeIf { it.fitsScale(XOR_SCALE) } ?: invalid("${row.where}.$name")

    /** [metrics] and [supply] are null when the ledger does not show them to this account. */
    fun stats(metrics: Answer?, supply: Answer?, lanes: List<NetworkLane>) = NetworkStats(
        accounts = metrics?.long("accounts"),
        assets = metrics?.long("assets"),
        domains = metrics?.long("domains"),
        peers = metrics?.long("peers"),
        accepted = metrics?.long("transactions_accepted"),
        rejected = metrics?.long("transactions_rejected"),
        blockHeight = metrics?.long("block"),
        finalizedHeight = metrics?.long("finalized_block"),
        lastBlockAtMs = metrics?.textOrNull("block_created_at")?.let(::instant),
        commitTimeMs = metrics?.innerOrNull("avg_commit_time")?.long("ms"),
        blockTimeMs = metrics?.innerOrNull("avg_block_time")?.long("ms"),
        lanes = lanes,
        supply = supply?.quantity("total_supply"),
        holders = supply?.long("holders_total"),
    )

    private fun instant(text: String): Long = try {
        Instant.parse(text).toEpochMilli()
    } catch (_: DateTimeParseException) {
        invalid("metrics.block_created_at")
    }

    fun bridge(capabilities: Json, networkId: NetworkId, registry: Json, messages: Json): BridgeOverview {
        // Another network's bridge must never be shown as this one's.
        if (Answer.of(capabilities, "bridge").text("network_id") != networkId.bytes().toHexString().uppercase()) invalid("bridge.network_id")
        val routes = Answer.rows(registry, "bridge.routes").flatMap { route ->
            val id = route.text("route_id")
            val revisions = route.inner("revisions")
            revisions.names.map { name ->
                val revision = revisions.inner(name)
                val activation = revision.inner("activation").text("activation")
                BridgeRoute(id, revision.long("revision").toString(), activation)
            }.ifEmpty { listOf(BridgeRoute(id, null, null)) }
        }
        val recent = Answer.of(messages, "bridge.messages").rows("messages").map { message ->
            val detail = message.inner("detail")
            val record = detail.inner("record")
            val height = if ("height" in record.names) record.long("height") else record.long("proven_at_height")
            BridgeMessage(detail.text("message_id"), record.inner("network").text("network"), height)
        }
        return BridgeOverview(networkId.toString(), routes, recent)
    }

    fun cloudLease(json: Json, query: CloudLeaseQuery, accountId: String): CloudLease {
        val answer = Answer.of(json, "lease")
        if (answer.long("schema_version") != 1L) invalid("lease.schema_version")
        val source = answer.inner("source")
        val pool = answer.innerOrNull("pool")
        val member = answer.innerOrNull("member")
        val sourceId = source.text("source_id")
        val isRequested = source.text("repo_id") == query.repository && source.text("resolved_revision") == query.revision &&
            (pool == null || pool.text("source_id") == sourceId && pool.text("storage_class") == storageClass(query) &&
                pool.long("lease_term_ms") == termMs(query)) &&
            (member == null || pool != null && member.text("pool_id") == pool.text("pool_id") &&
                member.text("account_id") == accountId)
        if (!isRequested) invalid("lease.source")
        return CloudLease(
            sourceId = sourceId,
            repository = source.text("repo_id"),
            revision = source.text("resolved_revision"),
            storageBaseFee = answer.quantity("storage_base_fee"),
            poolStatus = pool?.inner("status")?.choice("status"),
            poolFee = pool?.quantity("base_fee"),
            poolAssetId = pool?.text("lease_asset_definition_id"),
            activeMembers = pool?.long("active_member_count")?.toInt(),
            windowEndsAtMs = pool?.long("window_expires_at_ms"),
            isMember = member?.inner("status")?.text("status") == "Active",
            totalPaid = member?.quantity("total_paid"),
        )
    }

    fun storageClass(query: CloudLeaseQuery): String = query.storage.name.lowercase()

    fun termMs(query: CloudLeaseQuery): Long = Math.multiplyExact(query.termHours, MS_PER_HOUR)

    private const val MS_PER_HOUR = 3_600_000L
    const val COMMISSION = "operator_commission_bps"
    private const val WHOLE_COMMISSION = 10_000L
}
