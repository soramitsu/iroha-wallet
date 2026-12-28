import { NetworkId } from "@iroha/iroha-js";
import { normalizeEndpointUrl } from "../src/utils/endpoint";
import { accountNotOnLedgerError } from "../src/utils/ledgerAccount";
import { isAccountNotRegistered } from "./ledgerAccount";
import { normalizeCanonicalAccountIdLiteral } from "./accountAddress";
import {
  parseGovernanceCapabilitiesV1,
  type GovernanceCapabilitiesV1,
} from "./governanceCapabilities";
import { nodeFetch } from "./nodeFetch";
import { buildSignedToriiRequest } from "./signedToriiRequest";

/** Torii requires canonical account authentication for governance capabilities. */
export const GOVERNANCE_CAPABILITIES_PATH = "/v1/gov/capabilities";

/**
 * Canonically authenticated `GET /v1/gov/capabilities` for one exact
 * NetworkId.
 *
 * The caller resolves the endpoint's trusted pin before it reads a key and
 * passes that pinned NetworkId and prefix. The request is signed for exactly
 * that NetworkId; there is no unsigned fallback and redirects are refused. A
 * response for any other NetworkId or prefix is rejected here, so no caller
 * receives a contract that belongs to another network.
 *
 * `privateKey` is consumed: it is wiped after its one signature, before
 * anything is sent, and on every failure.
 */
export const fetchSignedGovernanceCapabilities = async (input: {
  toriiUrl: string;
  accountId: string;
  networkId: string;
  networkPrefix: number;
  privateKey: Buffer;
  signingAlgorithm: string;
  createRequestError(response: Response): Promise<Error>;
}): Promise<GovernanceCapabilitiesV1> => {
  let headers;
  let networkId: NetworkId;
  let baseUrl: string;
  try {
    networkId = NetworkId.parse(input.networkId);
    baseUrl = normalizeEndpointUrl(input.toriiUrl);
    ({ headers } = await buildSignedToriiRequest({
      accountId: normalizeCanonicalAccountIdLiteral(
        input.accountId,
        "accountId",
        input.networkPrefix,
      ),
      networkId,
      method: "GET",
      path: GOVERNANCE_CAPABILITIES_PATH,
      baseUrl,
      privateKey: input.privateKey,
      signingAlgorithm: input.signingAlgorithm,
    }));
  } finally {
    input.privateKey.fill(0);
  }
  const response = await nodeFetch(
    `${baseUrl}${GOVERNANCE_CAPABILITIES_PATH}`,
    { method: "GET", headers, redirect: "error" },
  );
  if (!response.ok) {
    if (response.status === 403) {
      const refusal = await response
        .clone()
        .json()
        .catch(() => null);
      if (
        isAccountNotRegistered({ status: response.status, code: refusal?.code })
      ) {
        throw accountNotOnLedgerError();
      }
    }
    throw await input.createRequestError(response);
  }
  const capabilities = parseGovernanceCapabilitiesV1(await response.json());
  if (
    capabilities.networkId !== networkId.literal ||
    capabilities.networkPrefix !== input.networkPrefix
  ) {
    throw new Error(
      "Governance capabilities belong to a different network than the trusted wallet endpoint.",
    );
  }
  return capabilities;
};
