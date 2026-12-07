import { describe, it, expect, vi, beforeEach } from "vitest";

const mockReaddir = vi.fn();
const mockReadFile = vi.fn();

vi.mock("node:fs/promises", () => ({
  readdir: (...args: unknown[]) => mockReaddir(...args),
  readFile: (...args: unknown[]) => mockReadFile(...args),
}));

vi.mock("@stubborn-sh/stub-server", () => ({
  parseContracts: vi.fn().mockImplementation((name: string) => [
    {
      name,
      request: { method: "GET", urlPath: "/api" },
      response: { status: 200 },
    },
  ]),
  contractFileReader: vi.fn().mockReturnValue(() => undefined),
}));

vi.mock("@stubborn-sh/broker-client", async () => ({
  // The real content-type check, so loaders are tested against the broker's actual types.
  isYamlContract: (await import("../../../broker-client/src/content-types.js")).isYamlContract,
  // The real contract file helpers, reading the files through the client's listContractFiles.
  ...(await import("../../../broker-client/src/contract-files.js")),
  fetchAllPages: vi.fn().mockResolvedValue([
    {
      contractName: "contract1.yaml",
      content: "request:\n  method: GET\n  url: /api\nresponse:\n  status: 200",
      contentType: "application/x-yaml",
    },
    {
      contractName: "contract2.json",
      content: "{}",
      contentType: "application/json",
    },
    {
      // What the Java (Maven/Gradle) publisher sends.
      contractName: "published-from-jvm",
      content: "request:\n  method: GET\n  url: /api\nresponse:\n  status: 200",
      contentType: "application/x-spring-cloud-contract+yaml",
    },
  ]),
}));

import { loadFromDirectory, loadFromBroker } from "../../src/contract-loader.js";
import { parseContracts } from "@stubborn-sh/stub-server";
import { BrokerNotFoundError } from "../../../broker-client/src/errors.js";
import type { BrokerClient } from "@stubborn-sh/broker-client";

describe("loadFromDirectory", () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it("should_load_yaml_files_from_directory", async () => {
    mockReaddir.mockResolvedValueOnce([
      { name: "contract.yaml", isFile: () => true, isDirectory: () => false },
      { name: "contract.yml", isFile: () => true, isDirectory: () => false },
    ]);
    mockReadFile.mockResolvedValue(
      "request:\n  method: GET\n  url: /api\nresponse:\n  status: 200",
    );

    const contracts = await loadFromDirectory("/contracts");
    expect(contracts).toHaveLength(2);
  });

  it("should_skip_non_yaml_files", async () => {
    mockReaddir.mockResolvedValueOnce([
      { name: "readme.md", isFile: () => true, isDirectory: () => false },
      { name: "contract.yaml", isFile: () => true, isDirectory: () => false },
    ]);
    mockReadFile.mockResolvedValue("yaml content");

    const contracts = await loadFromDirectory("/contracts");
    expect(contracts).toHaveLength(1);
  });

  it("should_recurse_into_subdirectories", async () => {
    mockReaddir
      .mockResolvedValueOnce([{ name: "sub", isFile: () => false, isDirectory: () => true }])
      .mockResolvedValueOnce([
        { name: "nested.yaml", isFile: () => true, isDirectory: () => false },
      ]);
    mockReadFile.mockResolvedValue("yaml content");

    const contracts = await loadFromDirectory("/contracts");
    expect(contracts).toHaveLength(1);
  });

  it("should_skip_non_file_entries", async () => {
    mockReaddir.mockResolvedValueOnce([
      { name: "symlink.yaml", isFile: () => false, isDirectory: () => false },
    ]);

    const contracts = await loadFromDirectory("/contracts");
    expect(contracts).toHaveLength(0);
  });

  it("should_return_empty_array_for_empty_directory", async () => {
    mockReaddir.mockResolvedValueOnce([]);
    const contracts = await loadFromDirectory("/empty");
    expect(contracts).toHaveLength(0);
  });
});

describe("loadFromBroker", () => {
  function clientWithFiles(listContractFiles: ReturnType<typeof vi.fn>): BrokerClient {
    return { listContractFiles } as unknown as BrokerClient;
  }

  function readFileGivenToTheParser(): ((path: string) => Uint8Array | undefined) | undefined {
    return vi.mocked(parseContracts).mock.calls.at(-1)?.[2]?.readFile;
  }

  it("should_give_the_parser_the_files_published_with_the_contracts", async () => {
    const listContractFiles = vi.fn().mockResolvedValue({
      content: [
        { path: "published-from-jvm.json", content: Buffer.from("{}").toString("base64") },
      ],
      totalPages: 1,
    });

    await loadFromBroker(clientWithFiles(listContractFiles), "my-app", "1.0.0");

    expect(listContractFiles).toHaveBeenCalledWith("my-app", "1.0.0", { page: 0, size: 20 });
    const readFile = readFileGivenToTheParser();
    expect(new TextDecoder().decode(readFile?.("published-from-jvm.json"))).toBe("{}");
    expect(readFile?.("missing.json")).toBeUndefined();
  });

  it("should_load_contracts_from_a_broker_without_contract_files", async () => {
    const listContractFiles = vi.fn().mockRejectedValue(new BrokerNotFoundError());

    const contracts = await loadFromBroker(clientWithFiles(listContractFiles), "my-app", "1.0.0");

    expect(contracts).toHaveLength(2);
  });

  it("should_filter_to_yaml_contracts_only", async () => {
    const client = clientWithFiles(vi.fn().mockResolvedValue({ content: [], totalPages: 0 }));
    const contracts = await loadFromBroker(client, "my-app", "1.0.0");

    // The YAML contracts are loaded — including the one the Java publisher stored — but not JSON.
    expect(contracts.map((c) => c.name)).toEqual(["contract1.yaml", "published-from-jvm"]);
  });
});
