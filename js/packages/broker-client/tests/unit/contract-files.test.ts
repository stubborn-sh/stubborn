import { describe, it, expect, vi } from "vitest";
import {
  brokerContractFileReader,
  fetchAllContractFiles,
  resolveContractFilePath,
} from "../../src/contract-files.js";
import { BrokerApiError, BrokerNotFoundError } from "../../src/errors.js";
import type { BrokerClient } from "../../src/client.js";
import type { ContractFileResponse } from "../../src/types.js";

function file(path: string, text: string): ContractFileResponse {
  return {
    id: path,
    version: "1.0.0",
    path,
    content: Buffer.from(text, "utf-8").toString("base64"),
    contentHash: "hash",
    branch: null,
    createdAt: "2026-01-01",
  };
}

describe("resolveContractFilePath", () => {
  it.each([
    ["get", "payload.json", "payload.json"],
    ["orders/get", "payload.json", "orders/payload.json"],
    ["orders/get", "./payload.json", "orders/payload.json"],
    ["orders/get", "bodies/payload.json", "orders/bodies/payload.json"],
    ["orders/v2/get", "../bodies//payload.json", "orders/bodies/payload.json"],
    ["orders/get", "../payload.json", "payload.json"],
  ])("should_resolve_%s_referencing_%s_to_%s", (contractName, reference, expected) => {
    expect(resolveContractFilePath(contractName, reference)).toBe(expected);
  });

  it.each([
    ["get", "../payload.json"],
    ["orders/get", "../../payload.json"],
    ["orders/get", "/etc/passwd"],
    ["orders/get", "bodies\\payload.json"],
    ["orders/get", ""],
    ["orders/get", ".."],
  ])("should_not_resolve_%s_referencing_%s_outside_the_contracts", (contractName, reference) => {
    expect(resolveContractFilePath(contractName, reference)).toBeUndefined();
  });
});

describe("brokerContractFileReader", () => {
  const read = brokerContractFileReader([
    file("orders/payload.json", '{"id":1}'),
    file("shared.json", "shared"),
  ]);

  it("should_read_a_file_relative_to_the_contract", () => {
    expect(new TextDecoder().decode(read("orders/get", "payload.json"))).toBe('{"id":1}');
    expect(new TextDecoder().decode(read("orders/get", "../shared.json"))).toBe("shared");
  });

  it("should_return_the_raw_bytes", () => {
    const binary = brokerContractFileReader([
      { ...file("photo.png", ""), content: Buffer.from([0, 255, 128]).toString("base64") },
    ]);
    expect(binary("get", "photo.png")).toEqual(new Uint8Array([0, 255, 128]));
  });

  it("should_return_undefined_for_a_file_the_broker_does_not_have", () => {
    expect(read("get", "payload.json")).toBeUndefined();
    expect(read("orders/get", "../../payload.json")).toBeUndefined();
  });
});

describe("fetchAllContractFiles", () => {
  it("should_fetch_every_page", async () => {
    const listContractFiles = vi
      .fn()
      .mockResolvedValueOnce({ content: [file("a.json", "a")], totalPages: 2 })
      .mockResolvedValueOnce({ content: [file("b.json", "b")], totalPages: 2 });
    const client = { listContractFiles } as unknown as BrokerClient;

    const files = await fetchAllContractFiles(client, "my-app", "1.0.0");

    expect(files.map((f) => f.path)).toEqual(["a.json", "b.json"]);
    expect(listContractFiles).toHaveBeenNthCalledWith(1, "my-app", "1.0.0", { page: 0, size: 20 });
    expect(listContractFiles).toHaveBeenNthCalledWith(2, "my-app", "1.0.0", { page: 1, size: 20 });
  });

  it("should_return_no_files_when_the_broker_has_no_files_endpoint", async () => {
    const client = {
      listContractFiles: vi.fn().mockRejectedValue(new BrokerNotFoundError()),
    } as unknown as BrokerClient;

    await expect(fetchAllContractFiles(client, "my-app", "1.0.0")).resolves.toEqual([]);
  });

  it("should_propagate_other_errors", async () => {
    const error = new BrokerApiError(500, "boom");
    const client = {
      listContractFiles: vi.fn().mockRejectedValue(error),
    } as unknown as BrokerClient;

    await expect(fetchAllContractFiles(client, "my-app", "1.0.0")).rejects.toBe(error);
  });
});
