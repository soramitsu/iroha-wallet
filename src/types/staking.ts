import type { TransactionSubmissionResult } from "./iroha";

export interface StakingContext {
  toriiUrl: string;
  chainId: string;
  networkId: string;
  networkPrefix: number;
  accountId: string;
  laneId: number;
}

export interface DelegationTerms {
  commissionBps: number;
}

export type StakingAction =
  | {
      kind: "bond";
      validator: string;
      peerId: string;
      amount: string;
      delegation: DelegationTerms | null;
    }
  | {
      kind: "registration";
      peerId: string;
      endpoint: string;
      amount: string;
      delegation: DelegationTerms | null;
    }
  | { kind: "finalize_unbond"; validator: string; requestId: string }
  | { kind: "claim_rewards" };

export interface StakingRequest {
  context: StakingContext;
  action: StakingAction;
}

export interface StakingReview extends StakingRequest {
  token: string;
  amount: string;
  validUntilHeight: string;
  fees: {
    kind: "nexus" | "pipeline_gas";
    assetDefinitionId: string;
    maximumAmount: string;
  }[];
  maximumDebits: { assetDefinitionId: string; maximumAmount: string }[];
}

export interface StakingBridge {
  prepareStaking(input: StakingRequest): Promise<StakingReview>;
  confirmStaking(input: {
    token: string;
    context: StakingContext;
  }): Promise<TransactionSubmissionResult>;
  cancelStaking(): void;
}
