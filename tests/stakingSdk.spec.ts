// @vitest-environment node
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import {
  AccountAddress,
  LocalSigningContext,
  ToriiClient,
  decodeValidatorStakingPreparationFrameV1,
  encodeValidatorStakingPreparationFrameV1,
  noritoDecodeInstruction,
  noritoEncodeInstruction,
} from "@iroha/iroha-js";
import { expect, it, vi } from "vitest";
import { createStakingBridge } from "../electron/stakingReview";
import { buildCanonicalInstructionFeeQuoteRequest } from "../electron/transactionFeeQuote";
import { SORA_XOR_ASSET_DEFINITION_ID as xor } from "../src/utils/assetId";

// The same preparation and instruction bytes used by the sibling SDK's Rust
// conformance tests. The fetch stub only serves the preparation frame.
const vectors = readFileSync(
  resolve("../iroha/fixtures/validator_staking/preparation_v1.tsv"),
  "utf8",
).split("\n");
function frame(name: string) {
  const hex = vectors
    .find((line) => line.startsWith(name + "\t"))
    ?.split("\t")[1];
  if (!hex) throw new Error("Missing staking fixture " + name);
  return Buffer.from(hex, "hex");
}

it.each([null, 0, 10_000])(
  "prepares the SDK's exact unsigned stake and quote draft (commission in bps %s)",
  async (commissionBps) => {
    const nomination = commissionBps !== null;
    const prepared = decodeValidatorStakingPreparationFrameV1(
      "Preparation",
      frame("prepare_bond_response"),
    );
    const { request, plan, network_id: network } = prepared;
    if (
      request.operation.kind !== "bond" ||
      plan.kind !== "monetary" ||
      plan.value.precondition.kind !== "bond"
    )
      throw new Error("Expected a bond fixture");
    const { staker, amount } = request.operation.value;
    const { peer_id, activation_height } = plan.value.precondition.value;
    // As in the SDK fixture, use the second account to turn a self-bond into a nomination.
    if (nomination)
      request.operation.value.validator = plan.value.destination_asset.account;
    const asTaira = (id: string) =>
      AccountAddress.parseEncoded(id).address.toI105(369);
    const validator = asTaira(request.operation.value.validator);
    const context = {
      accountId: asTaira(staker),
      networkId: network.literal,
      networkPrefix: 369,
      toriiUrl: "https://staking.invalid",
      chainId: "display",
      laneId: 0,
    };
    const client = new ToriiClient(context.toriiUrl, {
      localSigningContext: new LocalSigningContext(
        network,
        context.networkPrefix,
      ),
      fetchImpl: async (url, init) => {
        expect(String(url)).toBe(
          context.toriiUrl + "/v1/nexus/staking/prepare",
        );
        expect(init?.method).toBe("POST");
        expect(Buffer.from(init?.body as Uint8Array)).toEqual(
          encodeValidatorStakingPreparationFrameV1(
            "PreparationRequest",
            request,
          ),
        );
        return new Response(
          new Uint8Array(
            encodeValidatorStakingPreparationFrameV1("Preparation", prepared),
          ),
          { headers: { "Content-Type": "application/x-norito" } },
        );
      },
    });
    const submit = vi.fn();
    const bridge = createStakingBridge({
      client: () => client,
      verify: async () => {},
      validators: async () => ({
        lane_id: 0,
        total: 1,
        items: [
          {
            lane_id: 0,
            validator,
            peer_id: peer_id.public_key,
            stake_account: validator,
            total_stake: "20",
            self_stake: "20",
            status: { type: "Active" },
            activation_height: Number(activation_height),
            deactivation_height: null,
            election_exit_height: null,
            authority_source: "staking",
            metadata: nomination
              ? { operator_commission_bps: commissionBps }
              : {},
          },
        ],
      }),
      stake: async () => ({ lane_id: 0, total: 0, items: [] }),
      quote: async (wallet, instruction) => {
        const encoded = noritoEncodeInstruction(instruction, 369);
        if (!nomination)
          expect(encoded).toEqual(frame("bond_stake_instruction"));
        const { payload: draft } = buildCanonicalInstructionFeeQuoteRequest({
          authority: wallet.accountId,
          networkId: wallet.networkId,
          networkPrefix: wallet.networkPrefix,
          instructions: [instruction],
          privateKey: Buffer.alloc(32, 17),
          privateKeyAlgorithm: "ed25519",
        });
        expect(draft.payload.instructions).toEqual({
          Instructions: [encoded.toString("base64")],
        });
        if (nomination) {
          const decoded = noritoDecodeInstruction(encoded, 369);
          expect(decoded).toMatchObject({
            BondPublicLaneStake: {
              validator,
              staker: wallet.accountId,
              amount,
            },
          });
          expect(decoded).toHaveProperty("BondPublicLaneStake.metadata", {
            operator_commission_bps: commissionBps,
          });
        }
        return {
          draft,
          quote: {
            components: [],
            intent: {
              payer: "authority",
              value: { charge_limits: [], gas_limit: null },
            },
            observation: {
              ledger_time_ms: 20000,
              next_block_height: 201,
              route_dataspace_id: 0,
            },
            capacities: [],
            decision: {
              status: "accepted",
              value: {
                debit_source: { kind: "account", value: wallet.accountId },
                program_revision: null,
              },
            },
          },
        };
      },
      submit,
    });
    const review = await bridge.prepareStaking({
      context,
      action: {
        kind: "bond",
        validator,
        peerId: peer_id.public_key,
        amount,
        delegation: nomination ? { commissionBps } : null,
      },
    });
    expect(review.validUntilHeight).toBe("210");
    expect(review.maximumDebits).toEqual([
      { assetDefinitionId: xor, maximumAmount: amount },
    ]);
    expect(submit).not.toHaveBeenCalled();
    bridge.cancelStaking();
  },
);
