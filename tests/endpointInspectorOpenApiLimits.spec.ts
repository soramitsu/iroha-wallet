// @vitest-environment node
import {
  createServer,
  type IncomingMessage,
  type Server,
  type ServerResponse,
} from "node:http";
import type { AddressInfo } from "node:net";
import { NetworkId } from "@iroha/iroha-js";
import { afterEach, describe, expect, it, vi } from "vitest";
import {
  assertEndpointFeatureSupported,
  inspectEndpoint,
} from "../electron/endpointInspector";
import {
  NODE_FETCH_MAX_BODY_BYTES,
  NODE_FETCH_MAX_RESPONSE_BYTES_CEILING,
  nodeFetch,
} from "../electron/nodeFetch";

const TAIRA = "https://taira.sora.org";
const networkId = NetworkId.fromBytes(new Uint8Array(32).fill(9)).literal;
const network = {
  toriiUrl: TAIRA,
  chainId: "fc56984b-2be7-431d-840e-21514d1883f0",
  networkId,
  networkPrefix: 369,
};
const operations = {
  "/v1/fees/quote": { post: {} },
  "/v1/pipeline/transactions": { post: {} },
  "/v1/pipeline/transactions/status": { get: {} },
  "/v1/explorer/blocks/{identifier}": { get: {} },
  "/v1/explorer/transactions/{hash}": { get: {} },
};
const OPENAPI_TIMEOUT_MS = 45_000;

type Respond = (request: IncomingMessage, response: ServerResponse) => void;

const sendJson = (response: ServerResponse, value: unknown) => {
  response.writeHead(200, { "Content-Type": "application/json" });
  response.end(JSON.stringify(value));
};

/** An OpenAPI document padded with one description to an exact byte length. */
const openApiOfSize = (bytes: number): string => {
  const document = (padding: string) =>
    JSON.stringify({ openapi: "3.1.0", padding, paths: operations });
  return document("x".repeat(bytes - document("").length));
};

describe("OpenAPI inventory limits over a real socket", () => {
  const servers: Server[] = [];

  afterEach(async () => {
    vi.useRealTimers();
    await Promise.all(
      servers.splice(0).map(
        (server) =>
          new Promise<void>((done) => {
            server.closeAllConnections();
            server.close(() => done());
          }),
      ),
    );
  });

  /**
   * Serves verified TAIRA identity evidence and the given OpenAPI answer. The
   * inspector keeps the official origin; only the socket goes to loopback, and
   * the wallet's own transport applies its limits.
   */
  const inspectWith = async (openApi: Respond) => {
    const server = createServer((request, response) => {
      const { pathname } = new URL(request.url ?? "", "http://127.0.0.1");
      if (pathname === "/v1/accounts/capabilities") {
        sendJson(response, {
          schema_version: 1,
          network_id: networkId,
          network_prefix: 369,
          allowed_signing: ["ed25519"],
        });
      } else if (pathname === "/v1/explorer/blocks/1") {
        sendJson(response, {
          hash: networkId,
          height: 1,
          prev_block_hash: null,
        });
      } else if (pathname === "/openapi.json") {
        openApi(request, response);
      } else {
        response.writeHead(404).end();
      }
    });
    servers.push(server);
    await new Promise<void>((done) => server.listen(0, "127.0.0.1", done));
    const { port } = server.address() as AddressInfo;
    return inspectEndpoint(network, {
      fetchImpl: (input, init, options) =>
        nodeFetch(
          String(input).replace(TAIRA, `http://127.0.0.1:${port}`),
          init,
          options,
        ),
    });
  };

  type Inspection = Awaited<ReturnType<typeof inspectEndpoint>>;
  const expectInventoryUnavailable = (inspection: Inspection) => {
    // The network is still the verified one, but nothing proves that it offers
    // the operations a write needs, so the write stays blocked.
    expect(inspection.identityStatus).toBe("matched");
    expect(inspection.features.assetTransfers).toMatchObject({
      supported: false,
      source: "unavailable",
    });
    expect(() =>
      assertEndpointFeatureSupported(inspection, "assetTransfers"),
    ).toThrow("operation inventory is unavailable");
  };

  it("reads an inventory larger than an ordinary response", async () => {
    const body = openApiOfSize(NODE_FETCH_MAX_BODY_BYTES + 1);
    const inspection = await inspectWith((_request, response) => {
      response.writeHead(200, { "Content-Type": "application/json" });
      response.end(body);
    });
    expect(inspection.identityStatus).toBe("matched");
    expect(inspection.features.assetTransfers).toMatchObject({
      supported: true,
      source: "openapi",
    });
  });

  it("refuses an inventory that declares one byte over the limit", async () => {
    const inspection = await inspectWith((_request, response) => {
      response.writeHead(200, {
        "Content-Type": "application/json",
        "Content-Length": String(NODE_FETCH_MAX_RESPONSE_BYTES_CEILING + 1),
      });
      response.write("{");
    });
    expectInventoryUnavailable(inspection);
  });

  it("stops reading an undeclared inventory that streams past the limit", async () => {
    const chunk = Buffer.alloc(1024 * 1024, 0x20);
    let sent = 0;
    let stopped = false;
    const inspection = await inspectWith((_request, response) => {
      response.writeHead(200, { "Content-Type": "application/json" });
      response.on("close", () => {
        stopped = true;
      });
      const write = () => {
        while (!stopped && response.write(chunk)) sent += chunk.length;
        sent += chunk.length;
      };
      response.on("drain", write);
      write();
    });
    expectInventoryUnavailable(inspection);
    await vi.waitFor(() => expect(stopped).toBe(true));
    expect(sent).toBeGreaterThan(NODE_FETCH_MAX_RESPONSE_BYTES_CEILING);
  });

  it.each([
    ["never answers", () => undefined],
    [
      "sends headers and then stalls in the body",
      (response: ServerResponse) => {
        response.writeHead(200, { "Content-Type": "application/json" });
        response.write('{"openapi":"3.1.0","paths":{');
      },
    ],
  ])(
    "waits the full current timeout, then gives up on an endpoint that %s",
    async (_label, begin) => {
      vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] });
      let reached = false;
      let disconnected = false;
      let settled = false;
      const pending = inspectWith((_request, response) => {
        response.on("close", () => {
          disconnected = true;
        });
        begin(response);
        reached = true;
      }).finally(() => {
        settled = true;
      });
      const flush = () => new Promise<void>((done) => setImmediate(done));
      while (!reached) await flush();
      // Let the two identity probes finish so only the inventory is pending.
      for (let turn = 0; turn < 50; turn += 1) await flush();

      await vi.advanceTimersByTimeAsync(OPENAPI_TIMEOUT_MS - 1);
      for (let turn = 0; turn < 50; turn += 1) await flush();
      expect(settled).toBe(false);
      expect(disconnected).toBe(false);

      await vi.advanceTimersByTimeAsync(1);
      expectInventoryUnavailable(await pending);
      while (!disconnected) await flush();
    },
  );
});
