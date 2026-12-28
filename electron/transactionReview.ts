import { randomBytes } from "node:crypto";
import { isDeepStrictEqual } from "node:util";
import type {
  FeeQuoteResponse,
  TransactionPayloadDraftResult,
} from "@iroha/iroha-js";
import type {
  CancelTransactionReviewInput,
  ConfirmTransactionReviewInput,
  PendingTransactionReview,
  TransactionReview,
  TransactionReviewAmount,
  TransactionReviewConfirmation,
  TransactionReviewContext,
} from "../src/types/transactionReview";
import type { TransactionSubmissionResult } from "../src/types/iroha";

const REVIEW_LIFETIME_MS = 120_000;
const MAX_RETAINED_REVIEWS = 32;
const CONTEXT_KEYS = [
  "toriiUrl",
  "chainId",
  "networkId",
  "networkPrefix",
  "accountId",
] as const;

type Decimal = { mantissa: bigint; scale: number };

/** One amount of the reviewed action itself, before any network fee. */
export type PrincipalDebit = { assetDefinitionId: string; quantity: string };

/** An unsigned transaction with the exact fee quote it was reviewed under. */
export type PreparedTransactionDraft<Body extends object> = Body & {
  context: TransactionReviewContext;
  draft: TransactionPayloadDraftResult;
  quote: FeeQuoteResponse;
};

export interface TransactionReviewDependencies<Input, Body extends object> {
  prepare(
    input: Input,
    signal: AbortSignal,
  ): Promise<PreparedTransactionDraft<Body>>;
  verifyContext(
    context: TransactionReviewContext,
    signal: AbortSignal,
    body: Body,
  ): Promise<void>;
  quote(
    draft: TransactionPayloadDraftResult,
    context: TransactionReviewContext,
    signal: AbortSignal,
  ): Promise<FeeQuoteResponse>;
  sign(
    draft: TransactionPayloadDraftResult,
    quote: FeeQuoteResponse,
    context: TransactionReviewContext,
    signal: AbortSignal,
  ): Promise<{ signedTransaction: Buffer; hash: string }>;
  submit(
    signedTransaction: Buffer,
    context: TransactionReviewContext,
  ): Promise<void>;
  waitForFinality(
    hash: string,
    context: TransactionReviewContext,
  ): Promise<TransactionSubmissionResult>;
  decodeQuantity(literal: string): Decimal;
  now?: () => number;
  randomToken?: () => string;
}

/** What the wallet says at each refusal, worded for the reviewed action. */
export interface TransactionReviewMessages {
  tooManyPending: string;
  unsupportedFields: string;
  missing: string;
  contextChanged: string;
  expired: string;
  cancelled: string;
  finalityMismatch: string;
  payer: string;
}

/** Only authoritative terminal evidence may classify a submitted transaction as rejected. */
export class TransactionRejectedError extends Error {}

type Snapshot<Body extends object> = {
  body: Body;
  context: TransactionReviewContext;
  draft: TransactionPayloadDraftResult;
  quote: FeeQuoteResponse;
};

type Entry<Body extends object> = {
  prepared: Snapshot<Body>;
  review: TransactionReview<Body>;
  controller: AbortController;
  state: "prepared" | "confirming" | "submitted" | "complete";
  hash?: string;
  inFlight?: Promise<TransactionReviewConfirmation<Body>>;
  result?: TransactionReviewConfirmation<Body>;
};

// SDK fee observations and payment terms may contain exact u64 bigints.
const freezeReviewData = <T>(value: T): T => {
  if (value && typeof value === "object") {
    Object.values(value).forEach(freezeReviewData);
    Object.freeze(value);
  }
  return value;
};
const snapshot = <Body extends object>(
  input: Snapshot<Body>,
): Snapshot<Body> => ({
  body: freezeReviewData(structuredClone(input.body)),
  context: freezeReviewData(structuredClone(input.context)),
  quote: freezeReviewData(structuredClone(input.quote)),
  draft: Object.freeze({
    payload: freezeReviewData(JSON.parse(input.draft.payloadJson)),
    payloadJson: input.draft.payloadJson,
    payloadBytes: Buffer.from(input.draft.payloadBytes),
    payloadHash: Buffer.from(input.draft.payloadHash),
  }),
});

const decimalString = ({ mantissa, scale }: Decimal): string => {
  if (scale === 0) return mantissa.toString();
  const digits = mantissa.toString().padStart(scale + 1, "0");
  return `${digits.slice(0, -scale)}.${digits.slice(-scale)}`.replace(
    /\.?0+$/u,
    "",
  );
};
const addDecimal = (left: Decimal, right: Decimal): Decimal => {
  const scale = Math.max(left.scale, right.scale);
  return {
    mantissa:
      left.mantissa * 10n ** BigInt(scale - left.scale) +
      right.mantissa * 10n ** BigInt(scale - right.scale),
    scale,
  };
};

/** Quote maxima are separate by asset; unlike assets are never added together. */
export const projectReviewFees = (
  principal: readonly PrincipalDebit[],
  quote: FeeQuoteResponse,
  decode: (literal: string) => Decimal,
  payerMessage: string,
): {
  feeLines: Array<TransactionReviewAmount & { kind: "nexus" | "pipeline_gas" }>;
  maximumDebits: TransactionReviewAmount[];
} => {
  if (quote.intent.payer !== "authority") {
    throw new Error(payerMessage);
  }
  const feeLines = quote.components.map((component) => ({
    kind: component.kind.kind,
    assetDefinitionId: component.asset_definition_id,
    maximumAmount: component.max_amount,
  }));
  const totals = new Map<string, Decimal>();
  const add = (assetDefinitionId: string, amount: Decimal) =>
    totals.set(
      assetDefinitionId,
      addDecimal(
        totals.get(assetDefinitionId) ?? { mantissa: 0n, scale: 0 },
        amount,
      ),
    );
  for (const debit of principal) {
    add(debit.assetDefinitionId, decode(debit.quantity));
  }
  for (const line of feeLines) {
    const fee = decode(line.maximumAmount);
    if (fee.mantissa < 0n)
      throw new Error("Fee quote amount must not be negative.");
    add(line.assetDefinitionId, fee);
  }
  return {
    feeLines,
    maximumDebits: [...totals].map(([assetDefinitionId, amount]) => ({
      assetDefinitionId,
      maximumAmount: amount.mantissa === 0n ? "0" : decimalString(amount),
    })),
  };
};

const contextsMatch = (
  left: TransactionReviewContext,
  right: TransactionReviewContext,
) =>
  right &&
  Object.keys(right).length === CONTEXT_KEYS.length &&
  CONTEXT_KEYS.every((key) => left[key] === right[key]);

/**
 * Holds every unsigned transaction between its review and its one signature.
 *
 * The renderer only ever receives a review token and display data. Confirming
 * re-verifies the endpoint, quotes the fee again and signs the exact draft that
 * was reviewed. A submitted hash is kept until finality is known, so checking
 * again never signs or submits a second transaction.
 */
export class TransactionReviewBoundary<Input, Body extends object> {
  private readonly entries = new Map<string, Entry<Body>>();
  private preparation: AbortController | null = null;
  private readonly now: () => number;
  private readonly randomToken: () => string;

  constructor(
    private readonly dependencies: TransactionReviewDependencies<Input, Body>,
    private readonly principalOf: (body: Body) => readonly PrincipalDebit[],
    private readonly messages: TransactionReviewMessages,
  ) {
    this.now = dependencies.now ?? Date.now;
    this.randomToken =
      dependencies.randomToken ?? (() => randomBytes(32).toString("base64url"));
  }

  async prepare(input: Input): Promise<TransactionReview<Body>> {
    this.cancel({});
    this.prune();
    if (this.entries.size >= MAX_RETAINED_REVIEWS) {
      throw new Error(this.messages.tooManyPending);
    }
    const controller = new AbortController();
    this.preparation = controller;
    try {
      const prepared = await this.dependencies.prepare(
        structuredClone(input),
        controller.signal,
      );
      this.assertCurrent(controller);
      const { context, draft, quote, ...rest } = prepared;
      return this.createReview(
        snapshot({ body: rest as unknown as Body, context, draft, quote }),
        controller,
      );
    } finally {
      if (this.preparation === controller) this.preparation = null;
    }
  }

  confirm(
    input: ConfirmTransactionReviewInput,
  ): Promise<TransactionReviewConfirmation<Body>> {
    if (
      !input ||
      Object.keys(input).length !== 2 ||
      typeof input.reviewToken !== "string" ||
      !Object.prototype.hasOwnProperty.call(input, "expectedContext")
    ) {
      return Promise.reject(new Error(this.messages.unsupportedFields));
    }
    const entry = this.entries.get(input.reviewToken);
    if (!entry) return Promise.reject(new Error(this.messages.missing));
    if (!contextsMatch(entry.prepared.context, input.expectedContext)) {
      if (entry.state === "prepared" || entry.state === "confirming")
        this.cancel({ reviewToken: input.reviewToken });
      return Promise.reject(new Error(this.messages.contextChanged));
    }
    if (entry.inFlight) return entry.inFlight;
    if (entry.state === "complete" && entry.result)
      return Promise.resolve(structuredClone(entry.result));
    if (
      entry.state === "prepared" &&
      this.now() >= entry.review.reviewExpiresAtMs
    ) {
      this.cancel({ reviewToken: input.reviewToken });
      return Promise.reject(new Error(this.messages.expired));
    }
    // Set state synchronously before starting asynchronous work: duplicate clicks
    // share this promise and never reach a second signing/submission path.
    if (entry.state === "prepared") entry.state = "confirming";
    const work =
      entry.state === "submitted"
        ? this.checkFinality(entry)
        : this.signAndSubmit(entry);
    entry.inFlight = work.finally(() => {
      entry.inFlight = undefined;
    });
    return entry.inFlight;
  }

  getPending(
    context: TransactionReviewContext,
  ): PendingTransactionReview<Body> | null {
    for (const entry of this.entries.values()) {
      if (
        entry.state === "submitted" &&
        entry.hash &&
        contextsMatch(entry.prepared.context, context)
      ) {
        return {
          review: structuredClone(entry.review),
          transactionHash: entry.hash,
        };
      }
    }
    return null;
  }

  cancel(input: CancelTransactionReviewInput): void {
    if (!input.reviewToken) {
      this.preparation?.abort();
      this.preparation = null;
    }
    for (const [token, entry] of this.entries) {
      if (input.reviewToken && token !== input.reviewToken) continue;
      if (entry.state === "prepared" || entry.state === "confirming") {
        entry.controller.abort();
        this.entries.delete(token);
      }
    }
  }

  private assertCurrent(controller: AbortController) {
    if (controller.signal.aborted) throw new Error(this.messages.cancelled);
  }

  private assertConfirmable(entry: Entry<Body>) {
    this.assertCurrent(entry.controller);
    if (this.now() >= entry.review.reviewExpiresAtMs) {
      throw new Error(this.messages.expired);
    }
  }

  private createReview(prepared: Snapshot<Body>, controller: AbortController) {
    const created = prepared.draft.payload.creation_time_ms;
    const ttl = prepared.draft.payload.time_to_live_ms;
    const draftDeadline =
      typeof created === "number" && typeof ttl === "number"
        ? created + ttl
        : Infinity;
    const deadline = Math.min(this.now() + REVIEW_LIFETIME_MS, draftDeadline);
    if (deadline <= this.now()) throw new Error(this.messages.expired);
    const review: TransactionReview<Body> = {
      ...structuredClone(prepared.body),
      reviewToken: this.randomToken(),
      context: structuredClone(prepared.context),
      ...projectReviewFees(
        this.principalOf(prepared.body),
        prepared.quote,
        this.dependencies.decodeQuantity,
        this.messages.payer,
      ),
      observation: {
        ledgerTimeMs: prepared.quote.observation.ledger_time_ms,
        nextBlockHeight: prepared.quote.observation.next_block_height,
        routeDataspaceId: prepared.quote.observation.route_dataspace_id,
      },
      reviewExpiresAtMs: deadline,
    };
    this.entries.set(review.reviewToken, {
      prepared,
      review: freezeReviewData(review),
      controller,
      state: "prepared",
    });
    return structuredClone(review);
  }

  private async signAndSubmit(
    entry: Entry<Body>,
  ): Promise<TransactionReviewConfirmation<Body>> {
    try {
      this.assertConfirmable(entry);
      await this.dependencies.verifyContext(
        entry.prepared.context,
        entry.controller.signal,
        entry.prepared.body,
      );
      this.assertConfirmable(entry);
      const quote = await this.dependencies.quote(
        entry.prepared.draft,
        entry.prepared.context,
        entry.controller.signal,
      );
      this.assertConfirmable(entry);
      if (!isDeepStrictEqual(quote.intent, entry.prepared.quote.intent)) {
        this.entries.delete(entry.review.reviewToken);
        return {
          kind: "review_changed",
          review: this.createReview(
            snapshot({ ...entry.prepared, quote }),
            entry.controller,
          ),
        };
      }
      const signed = await this.dependencies.sign(
        entry.prepared.draft,
        entry.prepared.quote,
        entry.prepared.context,
        entry.controller.signal,
      );
      this.assertConfirmable(entry);
      entry.hash = signed.hash;
      entry.state = "submitted";
      try {
        await this.dependencies.submit(
          signed.signedTransaction,
          entry.prepared.context,
        );
      } catch {
        // A transport failure does not prove that Torii rejected the request.
        // The hash is retained; subsequent confirmations only read finality.
        return { kind: "pending", transactionHash: signed.hash };
      }
      return await this.checkFinality(entry);
    } catch (error) {
      if (entry.state !== "submitted") {
        entry.controller.abort();
        this.entries.delete(entry.review.reviewToken);
      }
      throw error;
    }
  }

  private async checkFinality(
    entry: Entry<Body>,
  ): Promise<TransactionReviewConfirmation<Body>> {
    const hash = entry.hash!;
    try {
      const result = await this.dependencies.waitForFinality(
        hash,
        entry.prepared.context,
      );
      if (
        result.hash !== hash ||
        result.finality.status !== "finalized" ||
        result.finality.transactionHash !== hash
      ) {
        throw new Error(this.messages.finalityMismatch);
      }
      entry.result = { kind: "finalized", result };
      entry.state = "complete";
      return structuredClone(entry.result);
    } catch (error) {
      if (error instanceof TransactionRejectedError) {
        entry.result = {
          kind: "rejected",
          transactionHash: hash,
          message: error.message,
        };
        entry.state = "complete";
        return structuredClone(entry.result);
      }
      return { kind: "pending", transactionHash: hash };
    }
  }

  private prune() {
    for (const [token, entry] of this.entries) {
      if (entry.state === "complete") this.entries.delete(token);
    }
  }
}
