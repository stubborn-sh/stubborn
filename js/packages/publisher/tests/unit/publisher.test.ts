import { describe, it, expect, vi } from "vitest";
import { ContractPublisher } from "../../src/publisher.js";
import { BrokerApiError, BrokerConflictError } from "@stubborn-sh/broker-client";
import type { BrokerClient, ContractResponse } from "@stubborn-sh/broker-client";
import type { ReferencedFile, ReferenceProblem, ScannedContract } from "../../src/scanner.js";

function mockClient(
  publishFn?: (appName: string, version: string, req: unknown) => Promise<ContractResponse>,
  publishFileFn?: (appName: string, version: string, req: unknown) => Promise<unknown>,
): BrokerClient {
  return {
    publishContractFile:
      publishFileFn ?? vi.fn().mockImplementation((_a, _v, req: { path: string }) => ({ ...req })),
    publishContract:
      publishFn ??
      vi.fn().mockResolvedValue({
        id: "1",
        contractName: "test.yaml",
        version: "1.0.0",
        content: "",
        contentType: "application/x-spring-cloud-contract+yaml",
        createdAt: "2026-01-01",
      }),
  } as unknown as BrokerClient;
}

// We need to mock scanContracts since publisher depends on it
vi.mock("../../src/scanner.js", () => ({
  scanContractsWithFiles: vi.fn(),
}));

import { scanContractsWithFiles } from "../../src/scanner.js";
const mockScanWithFiles = vi.mocked(scanContractsWithFiles);

const mockScan = {
  mockResolvedValueOnce(
    contracts: ScannedContract[],
    files: ReferencedFile[] = [],
    problems: ReferenceProblem[] = [],
  ): void {
    mockScanWithFiles.mockResolvedValueOnce({ contracts, files, problems });
  },
};

const YAML = "application/x-spring-cloud-contract+yaml";

function referencedFile(
  path: string,
  content: string | Buffer,
  ...referencedBy: string[]
): ReferencedFile {
  return {
    path,
    content: typeof content === "string" ? Buffer.from(content, "utf-8") : content,
    referencedBy,
  };
}

describe("ContractPublisher", () => {
  it("should_publish_scanned_contracts", async () => {
    const publishFn = vi.fn().mockResolvedValue({
      id: "1",
      contractName: "test.yaml",
      version: "1.0.0",
      content: "content",
      contentType: "application/x-spring-cloud-contract+yaml",
      createdAt: "2026-01-01",
    });
    const client = mockClient(publishFn);
    const publisher = new ContractPublisher(client);

    mockScan.mockResolvedValueOnce([
      {
        contractName: "test.yaml",
        content: "request:\n  method: GET",
        contentType: "application/x-spring-cloud-contract+yaml",
      },
    ]);

    const result = await publisher.publish({
      applicationName: "my-app",
      version: "1.0.0",
      contractsDir: "/contracts",
    });

    expect(result.published).toHaveLength(1);
    expect(result.errors).toHaveLength(0);
    expect(publishFn).toHaveBeenCalledWith("my-app", "1.0.0", {
      contractName: "test",
      content: "request:\n  method: GET",
      contentType: "application/x-spring-cloud-contract+yaml",
    });
  });

  it("should_return_empty_when_no_contracts_found", async () => {
    const publisher = new ContractPublisher(mockClient());
    mockScan.mockResolvedValueOnce([]);

    const result = await publisher.publish({
      applicationName: "my-app",
      version: "1.0.0",
      contractsDir: "/empty",
    });

    expect(result.published).toHaveLength(0);
    expect(result.errors).toHaveLength(0);
  });

  it("should_capture_errors_without_failing_others", async () => {
    const publishFn = vi
      .fn()
      .mockResolvedValueOnce({
        id: "1",
        contractName: "good.yaml",
        version: "1.0.0",
        content: "",
        contentType: "application/x-spring-cloud-contract+yaml",
        createdAt: "2026-01-01",
      })
      .mockRejectedValueOnce(new Error("Conflict"));
    const client = mockClient(publishFn);
    const publisher = new ContractPublisher(client);

    mockScan.mockResolvedValueOnce([
      {
        contractName: "good.yaml",
        content: "c1",
        contentType: "application/x-spring-cloud-contract+yaml",
      },
      {
        contractName: "bad.yaml",
        content: "c2",
        contentType: "application/x-spring-cloud-contract+yaml",
      },
    ]);

    const result = await publisher.publish({
      applicationName: "my-app",
      version: "1.0.0",
      contractsDir: "/contracts",
    });

    expect(result.published).toHaveLength(1);
    expect(result.errors).toHaveLength(1);
    expect(result.errors[0]?.contractName).toBe("bad");
    expect(result.errors[0]?.error.message).toBe("Conflict");
  });

  it("should_publish_one_contract", async () => {
    const publishFn = vi.fn().mockResolvedValue({
      id: "1",
      contractName: "single.yaml",
      version: "1.0.0",
      content: "c",
      contentType: "application/x-spring-cloud-contract+yaml",
      createdAt: "2026-01-01",
    });
    const client = mockClient(publishFn);
    const publisher = new ContractPublisher(client);

    const result = await publisher.publishOne("my-app", "1.0.0", {
      contractName: "single.yaml",
      content: "content",
      contentType: "application/x-spring-cloud-contract+yaml",
    });

    expect(result.contractName).toBe("single.yaml");
  });

  it("should_publish_contracts_under_their_path_without_extension_as_the_jvm", async () => {
    const publishFn = vi.fn().mockResolvedValue({});
    const publisher = new ContractPublisher(mockClient(publishFn));
    mockScan.mockResolvedValueOnce([
      {
        contractName: "orders/get.v2.yml",
        content: "c1",
        contentType: "application/x-spring-cloud-contract+yaml",
      },
      {
        contractName: "orders/Create.groovy",
        content: "c2",
        contentType: "application/x-spring-cloud-contract+groovy",
      },
    ]);

    await publisher.publish({ applicationName: "my-app", version: "1.0.0", contractsDir: "/c" });

    expect(publishFn).toHaveBeenNthCalledWith(1, "my-app", "1.0.0", {
      contractName: "orders/get.v2",
      content: "c1",
      contentType: "application/x-spring-cloud-contract+yaml",
    });
    expect(publishFn).toHaveBeenNthCalledWith(2, "my-app", "1.0.0", {
      contractName: "orders/Create",
      content: "c2",
      contentType: "application/x-spring-cloud-contract+groovy",
    });
  });

  describe("referenced files", () => {
    const options = { applicationName: "my-app", version: "1.0.0", contractsDir: "/c" };

    it("should_publish_each_referenced_file_once_after_the_contracts_base64_encoded", async () => {
      const calls: string[] = [];
      const publishFn = vi.fn().mockImplementation((_a, _v, req: { contractName: string }) => {
        calls.push(`contract ${req.contractName}`);
        return Promise.resolve({ contractName: req.contractName });
      });
      const publishFileFn = vi.fn().mockImplementation((_a, _v, req: { path: string }) => {
        calls.push(`file ${req.path}`);
        return Promise.resolve({ id: "f", path: req.path });
      });
      const publisher = new ContractPublisher(mockClient(publishFn, publishFileFn));
      mockScan.mockResolvedValueOnce(
        [
          { contractName: "orders/get.yaml", content: "c1", contentType: YAML },
          { contractName: "orders/list.yaml", content: "c2", contentType: YAML },
        ],
        [
          referencedFile("orders/photo.png", Buffer.from([0, 255, 128]), "orders/get.yaml"),
          referencedFile("shared.json", "{}", "orders/get.yaml", "orders/list.yaml"),
        ],
      );

      const result = await publisher.publish(options);

      expect(calls).toEqual([
        "contract orders/get",
        "contract orders/list",
        "file orders/photo.png",
        "file shared.json",
      ]);
      expect(publishFileFn).toHaveBeenNthCalledWith(1, "my-app", "1.0.0", {
        path: "orders/photo.png",
        content: "AP+A",
      });
      expect(publishFileFn).toHaveBeenNthCalledWith(2, "my-app", "1.0.0", {
        path: "shared.json",
        content: "e30=",
      });
      expect(result.publishedFiles.map((f) => f.path)).toEqual(["orders/photo.png", "shared.json"]);
      expect(result.existingFiles).toEqual([]);
      expect(result.errors).toEqual([]);
    });

    it("should_count_a_file_the_broker_already_has_as_published", async () => {
      const publishFileFn = vi
        .fn()
        .mockRejectedValue(new BrokerConflictError("Contract file already exists"));
      const publisher = new ContractPublisher(mockClient(undefined, publishFileFn));
      mockScan.mockResolvedValueOnce(
        [{ contractName: "get.yaml", content: "c", contentType: YAML }],
        [referencedFile("body.json", "{}", "get.yaml")],
      );

      const result = await publisher.publish(options);

      expect(result.existingFiles).toEqual(["body.json"]);
      expect(result.publishedFiles).toEqual([]);
      expect(result.errors).toEqual([]);
    });

    it("should_report_a_failed_file_upload_for_the_referencing_contract", async () => {
      const error = new BrokerApiError(500, "boom");
      const publishFileFn = vi.fn().mockRejectedValue(error);
      const publisher = new ContractPublisher(mockClient(undefined, publishFileFn));
      mockScan.mockResolvedValueOnce(
        [{ contractName: "orders/get.yaml", content: "c", contentType: YAML }],
        [referencedFile("orders/body.json", "{}", "orders/get.yaml")],
      );

      const result = await publisher.publish(options);

      expect(result.published).toHaveLength(1);
      expect(result.errors).toEqual([
        { contractName: "orders/get", filePath: "orders/body.json", error },
      ]);
    });

    it("should_skip_a_contract_whose_reference_cannot_be_published", async () => {
      const publishFn = vi.fn().mockResolvedValue({});
      const publishFileFn = vi.fn().mockResolvedValue({});
      const publisher = new ContractPublisher(mockClient(publishFn, publishFileFn));
      mockScan.mockResolvedValueOnce(
        [
          { contractName: "orders/bad.yaml", content: "c1", contentType: YAML },
          { contractName: "orders/good.yaml", content: "c2", contentType: YAML },
        ],
        [
          referencedFile("orders/only-bad.json", "{}", "orders/bad.yaml"),
          referencedFile("orders/good.json", "{}", "orders/good.yaml", "orders/bad.yaml"),
        ],
        [
          {
            contractName: "orders/bad.yaml",
            reference: "../../outside.json",
            message: 'Referenced file "../../outside.json" is outside the contracts directory',
          },
          {
            contractName: "orders/bad.yaml",
            reference: "missing.json",
            message: 'Referenced file "missing.json" cannot be read: ENOENT',
          },
        ],
      );

      const result = await publisher.publish(options);

      expect(publishFn).toHaveBeenCalledTimes(1);
      expect(publishFn).toHaveBeenCalledWith("my-app", "1.0.0", {
        contractName: "orders/good",
        content: "c2",
        contentType: YAML,
      });
      expect(publishFileFn).toHaveBeenCalledTimes(1);
      expect(publishFileFn).toHaveBeenCalledWith("my-app", "1.0.0", {
        path: "orders/good.json",
        content: "e30=",
      });
      expect(result.errors.map((e) => [e.contractName, e.error.message])).toEqual([
        ["orders/bad", 'Referenced file "../../outside.json" is outside the contracts directory'],
        ["orders/bad", 'Referenced file "missing.json" cannot be read: ENOENT'],
      ]);
    });
  });
});
