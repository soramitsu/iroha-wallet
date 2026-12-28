import { randomUUID } from "node:crypto";
import { isDeepStrictEqual } from "node:util";
import { z } from "zod";
import {
  NetworkId,
  buildBondPublicLaneStakeInstruction,
  buildClaimPublicLaneRewardsInstruction,
  buildFinalizePublicLaneUnbondInstruction,
  buildRegisterPublicLaneValidatorInstruction,
  type FeeQuoteResponse,
  type StakingPreparationOperationV1,
  type ToriiClient,
  type TransactionPayloadDraftResult,
} from "@iroha/iroha-js";
import type {
  PublicLaneStakeResponseView,
  PublicLaneValidatorsResponseView,
  TransactionSubmissionResult,
} from "../src/types/iroha";
import type {
  StakingBridge,
  StakingContext,
  StakingRequest,
  StakingReview,
} from "../src/types/staking";
import { SORA_XOR_ASSET_DEFINITION_ID } from "../src/utils/assetId";
import { acceptsStake, delegationTerms, xorMinor } from "../src/utils/staking";
import { parseCanonicalQuantity } from "../src/utils/quantity";
import { normalizeCanonicalAccountIdLiteral } from "./accountAddress";
import { projectTransferFees } from "./assetTransferReview";
import { formatIrohaHashLiteral } from "./transactionFinality";

const text = z
  .string()
  .min(1)
  .refine((value) => value === value.trim());
const contextSchema = z
  .object({
    toriiUrl: text,
    networkId: text,
    chainId: text,
    networkPrefix: z.number().int().min(0).max(65535),
    accountId: text,
    laneId: z.number().int().min(0).max(0xffff_ffff),
  })
  .strict();
const delegation = z
  .object({
    commissionBps: z.number().int().min(0).max(10_000),
  })
  .strict()
  .nullable();
const amount = text.refine((value) => xorMinor(value) > 0n);
const requestSchema = z
  .object({
    context: contextSchema,
    action: z.discriminatedUnion("kind", [
      z
        .object({
          kind: z.literal("bond"),
          validator: text,
          peerId: text,
          amount,
          delegation,
        })
        .strict(),
      z
        .object({
          kind: z.literal("registration"),
          peerId: text,
          amount,
          delegation,
          endpoint: z.string().max(512),
        })
        .strict(),
      z.object({ kind: z.literal("claim_rewards") }).strict(),
      z
        .object({
          kind: z.literal("finalize_unbond"),
          validator: text,
          requestId: text,
        })
        .strict(),
    ]),
  })
  .strict();

type QuotedStake = {
  draft: TransactionPayloadDraftResult;
  quote: FeeQuoteResponse;
};
interface Dependencies {
  verify(context: StakingContext): Promise<void>;
  validators(
    toriiUrl: string,
    laneId: number,
  ): Promise<PublicLaneValidatorsResponseView>;
  stake(filter: {
    toriiUrl: string;
    laneId: number;
    validator: string;
  }): Promise<PublicLaneStakeResponseView>;
  client(context: StakingContext): Pick<ToriiClient, "preparePublicLanePlan">;
  quote(
    context: StakingContext,
    instruction: object,
    signal: AbortSignal,
  ): Promise<QuotedStake>;
  submit(
    context: StakingContext,
    prepared: QuotedStake,
    signal: AbortSignal,
    checkQuote: (fresh: FeeQuoteResponse) => void,
  ): Promise<TransactionSubmissionResult>;
}

// A short, explicit ledger window, bounded again by Torii's committed epoch length.
const VALID_FOR_BLOCKS = 10;
async function prepareStakingInstruction(
  { context, action }: StakingRequest,
  deps: Dependencies,
  signal: AbortSignal,
) {
  const { networkId, networkPrefix, laneId, accountId } = context;
  const sharesFor = async (validator: string) => {
    signal.throwIfAborted();
    const { items } = await deps.stake({
      toriiUrl: context.toriiUrl,
      laneId,
      validator,
    });
    signal.throwIfAborted();
    return items;
  };
  const pins = {
    networkId: NetworkId.parse(networkId),
    networkPrefix,
    laneId,
    xorAssetDefinitionId: SORA_XOR_ASSET_DEFINITION_ID,
  };
  const prepare = async (operation: StakingPreparationOperationV1) => {
    signal.throwIfAborted();
    const plan = await deps.client(context).preparePublicLanePlan(
      {
        lane_id: laneId,
        valid_for_blocks: VALID_FOR_BLOCKS,
        operation,
      },
      pins.xorAssetDefinitionId,
      { signal },
    );
    signal.throwIfAborted();
    return plan;
  };
  const result = (
    instruction: object,
    amount: string,
    height: string | number | bigint,
  ) => ({ instruction, amount, validUntilHeight: String(height) });
  switch (action.kind) {
    case "bond": {
      const { validator, peerId, amount } = action;
      const { items } = await deps.validators(context.toriiUrl, laneId);
      const record = items.find(
        (entry) => entry.validator === validator && entry.lane_id === laneId,
      );
      if (
        !record ||
        record.activation_height === null ||
        !acceptsStake(record, accountId) ||
        record.peer_id !== peerId
      ) {
        throw new Error(
          "This validator is no longer accepting stake. Refresh and select a validator.",
        );
      }
      const expected =
        validator === accountId ? null : delegationTerms(record.metadata);
      if (expected?.commissionBps !== action.delegation?.commissionBps) {
        throw new Error(
          "Validator terms changed. Refresh and review the new terms.",
        );
      }
      const intent = { validator, staker: accountId, amount };
      const plan = await prepare({ kind: "bond", value: intent });
      if (
        plan.plan.kind !== "monetary" ||
        plan.plan.value.precondition.kind !== "bond" ||
        plan.plan.value.precondition.value.peer_id.public_key !== peerId ||
        BigInt(plan.plan.value.precondition.value.activation_height) !==
          BigInt(record.activation_height)
      ) {
        throw new Error(
          "The prepared validator does not match the selected validator.",
        );
      }
      return result(
        buildBondPublicLaneStakeInstruction(plan, {
          ...pins,
          ...intent,
          delegation: action.delegation,
        }),
        amount,
        plan.plan.value.valid_until_height,
      );
    }
    case "registration": {
      const { amount, peerId, endpoint } = action;
      const plan = await prepare({
        kind: "registration",
        value: {
          validator: accountId,
          peer_id: { public_key: peerId },
          amount,
          candidate: false,
        },
      });
      return result(
        buildRegisterPublicLaneValidatorInstruction(plan, {
          ...pins,
          validator: accountId,
          peerId,
          initialStake: amount,
          delegation: action.delegation,
          metadata: endpoint ? { endpoint } : {},
        }),
        amount,
        plan.plan.value.valid_until_height,
      );
    }
    case "finalize_unbond": {
      const validator = action.validator;
      // Public readback is hex, the SDK preparation takes the same Hash in typed form.
      const requestId = formatIrohaHashLiteral(action.requestId);
      const pending = (await sharesFor(validator))
        .find((row) => row.staker === accountId && row.validator === validator)
        ?.pending_unbonds.find((item) => item.request_id === action.requestId);
      if (!pending) throw new Error("Unstake request no longer available.");
      const plan = await prepare({
        kind: "finalize_unbond",
        value: { validator, staker: accountId, request_id: requestId },
      });
      if (
        plan.plan.kind !== "monetary" ||
        plan.plan.value.amount !== pending.amount
      )
        throw new Error("Withdrawal plan does not match the pending amount.");
      if (
        BigInt(plan.observed_ledger_time_ms) < BigInt(pending.release_at_ms) ||
        BigInt(plan.assumed_execution_height) <
          BigInt(pending.liability_release_height)
      )
        throw new Error(
          "The unstaked XOR is not yet available for withdrawal.",
        );
      return result(
        buildFinalizePublicLaneUnbondInstruction(plan, {
          ...pins,
          validator,
          staker: accountId,
          requestId,
        }),
        plan.plan.value.amount,
        plan.plan.value.valid_until_height,
      );
    }
    case "claim_rewards": {
      const plan = await prepare({
        kind: "claim_rewards",
        value: { recipient: accountId },
      });
      if (plan.plan.kind !== "claim")
        throw new Error("Missing reward claim plan.");
      return result(
        buildClaimPublicLaneRewardsInstruction(plan, {
          ...pins,
          recipient: accountId,
        }),
        plan.plan.value.fee_claim.amount,
        plan.plan.value.valid_until_height,
      );
    }
  }
}

// Only preload retains the exact SDK draft and fee intent.
export function createStakingBridge(deps: Dependencies): StakingBridge {
  let controller: AbortController | undefined;
  let pending:
    | { review: StakingReview; prepared: QuotedStake; expires: number }
    | undefined;
  const cancelStaking = () => {
    controller?.abort();
    controller = undefined;
    pending = undefined;
  };
  return {
    cancelStaking,
    async prepareStaking(input) {
      cancelStaking();
      controller = new AbortController();
      const { signal } = controller;
      const request = requestSchema.parse(input);
      const { context, action } = request;
      const checkAccount = (id: string) => {
        if (
          normalizeCanonicalAccountIdLiteral(
            id,
            "accountId",
            context.networkPrefix,
          ) !== id
        )
          throw new Error("Staking requires a canonical account ID.");
      };
      checkAccount(context.accountId);
      if ("validator" in action) checkAccount(action.validator);
      await deps.verify(context);
      signal.throwIfAborted();
      const { instruction, amount, validUntilHeight } =
        await prepareStakingInstruction(request, deps, signal);
      signal.throwIfAborted();
      const prepared = await deps.quote(context, instruction, signal);
      signal.throwIfAborted();
      if (
        BigInt(prepared.quote.observation.next_block_height) >
        BigInt(validUntilHeight)
      ) {
        throw new Error("Staking plan expired before the quote. Review again.");
      }
      const { feeLines, maximumDebits } = projectTransferFees(
        {
          assetDefinitionId: SORA_XOR_ASSET_DEFINITION_ID,
          quantity: "amount" in action ? amount : "0",
        },
        prepared.quote,
        parseCanonicalQuantity,
      );
      const review = {
        ...request,
        token: randomUUID(),
        amount,
        validUntilHeight,
        fees: feeLines,
        maximumDebits,
      };
      const { creation_time_ms: created, time_to_live_ms: ttl } =
        prepared.draft.payload;
      const deadline =
        typeof created === "number" && typeof ttl === "number"
          ? created + ttl
          : Infinity;
      const expires = Math.min(Date.now() + 120_000, deadline);
      if (expires <= Date.now())
        throw new Error("Staking review expired. Review again.");
      pending = { review, prepared, expires };
      return structuredClone(review);
    },
    async confirmStaking(input) {
      const entry = pending;
      const signal = controller?.signal;
      const context = contextSchema.parse(input.context);
      if (
        !entry ||
        !signal ||
        entry.review.token !== input.token ||
        !isDeepStrictEqual(context, entry.review.context)
      ) {
        throw new Error("Staking review does not match the current wallet.");
      }
      pending = undefined;
      await deps.verify(context);
      signal.throwIfAborted();
      if (Date.now() >= entry.expires)
        throw new Error("Staking review expired. Review again.");
      return deps.submit(context, entry.prepared, signal, (fresh) => {
        signal.throwIfAborted();
        if (
          Date.now() >= entry.expires ||
          BigInt(fresh.observation.next_block_height) >
            BigInt(entry.review.validUntilHeight)
        )
          throw new Error("Staking plan expired. Review again.");
        if (!isDeepStrictEqual(fresh.intent, entry.prepared.quote.intent))
          throw new Error("Staking fees changed. Review again.");
      });
    },
  };
}
