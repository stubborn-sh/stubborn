import { describe, it, expect, vi, beforeEach } from "vitest";
import { scanContracts, scanContractsWithFiles } from "../../src/scanner.js";
import * as fs from "node:fs/promises";

vi.mock("node:fs/promises");

const mockReaddir = vi.mocked(fs.readdir);
const mockReadFile = vi.mocked(fs.readFile);

function dirent(name: string, isDir: boolean): fs.Dirent {
  return {
    name,
    isFile: () => !isDir,
    isDirectory: () => isDir,
    isBlockDevice: () => false,
    isCharacterDevice: () => false,
    isFIFO: () => false,
    isSocket: () => false,
    isSymbolicLink: () => false,
    parentPath: "",
    path: "",
  };
}

describe("scanContracts", () => {
  beforeEach(() => {
    vi.resetAllMocks();
  });

  it("should_scan_yaml_files", async () => {
    mockReaddir.mockResolvedValueOnce([
      dirent("contract.yaml", false),
      dirent("readme.md", false),
    ] as unknown as fs.Dirent[]);
    mockReadFile.mockResolvedValueOnce("request:\n  method: GET\n  url: /api");

    const contracts = await scanContracts("/contracts");

    expect(contracts).toHaveLength(1);
    expect(contracts[0]?.contractName).toBe("contract.yaml");
    expect(contracts[0]?.contentType).toBe("application/x-spring-cloud-contract+yaml");
    expect(contracts[0]?.content).toBe("request:\n  method: GET\n  url: /api");
  });

  it("should_scan_nested_directories", async () => {
    mockReaddir
      .mockResolvedValueOnce([dirent("subdir", true)] as unknown as fs.Dirent[])
      .mockResolvedValueOnce([dirent("nested.yaml", false)] as unknown as fs.Dirent[]);
    mockReadFile.mockResolvedValueOnce("response:\n  status: 200");

    const contracts = await scanContracts("/contracts");

    expect(contracts).toHaveLength(1);
    expect(contracts[0]?.contractName).toBe("subdir/nested.yaml");
  });

  it("should_return_empty_for_no_contracts", async () => {
    mockReaddir.mockResolvedValueOnce([
      dirent("readme.md", false),
      dirent("image.png", false),
    ] as unknown as fs.Dirent[]);

    const contracts = await scanContracts("/contracts");
    expect(contracts).toHaveLength(0);
  });

  it("should_return_empty_for_empty_directory", async () => {
    mockReaddir.mockResolvedValueOnce([] as unknown as fs.Dirent[]);

    const contracts = await scanContracts("/contracts");
    expect(contracts).toHaveLength(0);
  });

  it("should_scan_json_contracts", async () => {
    mockReaddir.mockResolvedValueOnce([dirent("contract.json", false)] as unknown as fs.Dirent[]);
    mockReadFile.mockResolvedValueOnce('{"request": {}}');

    const contracts = await scanContracts("/contracts");
    expect(contracts).toHaveLength(1);
    expect(contracts[0]?.contentType).toBe("application/json");
  });

  function mockFiles(files: Record<string, string>): void {
    mockReadFile.mockImplementation((path) => {
      const content = files[String(path)];
      return content === undefined
        ? Promise.reject(new Error(`ENOENT ${String(path)}`))
        : Promise.resolve(content);
    });
  }

  it("should_skip_files_referenced_by_a_yaml_contract_body", async () => {
    mockReaddir.mockResolvedValueOnce([
      dirent("order.yaml", false),
      dirent("request.json", false),
      dirent("response.json", false),
      dirent("unrelated.json", false),
    ] as unknown as fs.Dirent[]);
    mockFiles({
      "/contracts/order.yaml": [
        "request:",
        "  method: POST",
        "  url: /orders",
        "  bodyFromFile: request.json",
        "response:",
        "  status: 200",
        "  bodyFromFileAsBytes: 'response.json' # the payload",
      ].join("\n"),
      "/contracts/request.json": '{"id": 1}',
      "/contracts/response.json": '{"ok": true}',
      "/contracts/unrelated.json": '{"request": {}}',
    });

    const contracts = await scanContracts("/contracts");

    expect(contracts.map((c) => c.contractName)).toEqual(["order.yaml", "unrelated.json"]);
  });

  it("should_skip_files_referenced_from_other_directories_and_documents", async () => {
    mockReaddir
      .mockResolvedValueOnce([
        dirent("bodies", true),
        dirent("messaging", true),
      ] as unknown as fs.Dirent[])
      .mockResolvedValueOnce([
        dirent("event.json", false),
        dirent("photo.json", false),
      ] as unknown as fs.Dirent[])
      .mockResolvedValueOnce([dirent("events.yml", false)] as unknown as fs.Dirent[]);
    mockFiles({
      "/contracts/bodies/event.json": '{"type": "created"}',
      "/contracts/bodies/photo.json": "{}",
      "/contracts/messaging/events.yml": [
        "label: created",
        "outputMessage:",
        "  sentTo: events",
        '  bodyFromFile: "../bodies/event.json"',
        "---",
        "request:",
        "  method: POST",
        "  url: /photos",
        "  multipart:",
        "    named:",
        "      - paramName: photo",
        "        fileName: photo.json",
        "        fileContentFromFileAsBytes: ./../bodies/photo.json",
        "response:",
        "  status: 201",
      ].join("\n"),
    });

    const contracts = await scanContracts("/contracts");

    expect(contracts.map((c) => c.contractName)).toEqual(["messaging/events.yml"]);
  });

  it("should_scan_files_sorted_by_name", async () => {
    mockReaddir.mockResolvedValueOnce([
      dirent("b.yaml", false),
      dirent("a.yaml", false),
      dirent("c.groovy", false),
    ] as unknown as fs.Dirent[]);
    mockFiles({ "/contracts/a.yaml": "a", "/contracts/b.yaml": "b", "/contracts/c.groovy": "c" });

    const contracts = await scanContracts("/contracts");

    expect(contracts.map((c) => c.contractName)).toEqual(["a.yaml", "b.yaml", "c.groovy"]);
    expect(contracts[2]?.contentType).toBe("application/x-spring-cloud-contract+groovy");
  });

  it("should_not_scan_kotlin_or_java_contracts_as_the_jvm_publisher", async () => {
    mockReaddir.mockResolvedValueOnce([
      dirent("Contract.kts", false),
      dirent("Contract.java", false),
    ] as unknown as fs.Dirent[]);

    const contracts = await scanContracts("/contracts");

    expect(contracts).toHaveLength(0);
    expect(mockReadFile).not.toHaveBeenCalled();
  });
});

describe("scanContractsWithFiles", () => {
  beforeEach(() => {
    vi.resetAllMocks();
  });

  /** Files on disk: text read as UTF-8 when an encoding is asked, as raw bytes otherwise. */
  function mockDisk(files: Record<string, string | Buffer>): void {
    mockReadFile.mockImplementation(((path: unknown, encoding?: unknown) => {
      const content = files[String(path)];
      if (content === undefined) return Promise.reject(new Error(`ENOENT ${String(path)}`));
      const bytes = typeof content === "string" ? Buffer.from(content, "utf-8") : content;
      return Promise.resolve(encoding === undefined ? bytes : bytes.toString("utf-8"));
    }) as unknown as typeof fs.readFile);
  }

  it("should_return_the_referenced_files_relative_to_the_scan_root_as_raw_bytes", async () => {
    mockReaddir
      .mockResolvedValueOnce([
        dirent("orders", true),
        dirent("shared.json", false),
      ] as unknown as fs.Dirent[])
      .mockResolvedValueOnce([
        dirent("get.yaml", false),
        dirent("photo.png", false),
      ] as unknown as fs.Dirent[]);
    const photo = Buffer.from([0, 255, 128]);
    mockDisk({
      "/contracts/orders/get.yaml": [
        "request:",
        "  method: POST",
        "  url: /orders",
        "  multipart:",
        "    named:",
        "      - paramName: photo",
        "        fileName: photo.png",
        "        fileContentFromFileAsBytes: photo.png",
        "response:",
        "  status: 200",
        "  bodyFromFile: ../shared.json",
      ].join("\n"),
      "/contracts/orders/photo.png": photo,
      "/contracts/shared.json": '{"ok": true}',
    });

    const scan = await scanContractsWithFiles("/contracts");

    expect(scan.contracts.map((c) => c.contractName)).toEqual(["orders/get.yaml"]);
    expect(scan.files.map((f) => f.path)).toEqual(["orders/photo.png", "shared.json"]);
    expect(scan.files[0]?.content).toEqual(photo);
    expect(scan.files[1]?.content.toString("utf-8")).toBe('{"ok": true}');
    expect(scan.files[0]?.referencedBy).toEqual(["orders/get.yaml"]);
    expect(scan.problems).toEqual([]);
  });

  it("should_return_the_avro_schema_a_kafka_contract_references", async () => {
    mockReaddir
      .mockResolvedValueOnce([
        dirent("messaging", true),
        dirent("schemas", true),
      ] as unknown as fs.Dirent[])
      .mockResolvedValueOnce([dirent("order_created.yml", false)] as unknown as fs.Dirent[])
      .mockResolvedValueOnce([dirent("order.avsc", false)] as unknown as fs.Dirent[]);
    const schema = '{"type": "record", "name": "Order", "fields": []}';
    mockDisk({
      "/contracts/messaging/order_created.yml": [
        "label: order_created",
        "outputMessage:",
        "  sentTo: orders",
        "  body:",
        "    id: 1",
        "metadata:",
        "  kafka:",
        "    avro:",
        "      schemaFromFile: '../schemas/order.avsc'",
      ].join("\n"),
      "/contracts/schemas/order.avsc": schema,
    });

    const scan = await scanContractsWithFiles("/contracts");

    expect(scan.contracts.map((c) => c.contractName)).toEqual(["messaging/order_created.yml"]);
    expect(scan.files.map((f) => [f.path, f.content.toString("utf-8")])).toEqual([
      ["schemas/order.avsc", schema],
    ]);
  });

  it("should_read_a_file_referenced_by_several_contracts_once", async () => {
    mockReaddir.mockResolvedValueOnce([
      dirent("a.yaml", false),
      dirent("b.yaml", false),
      dirent("body.json", false),
    ] as unknown as fs.Dirent[]);
    mockDisk({
      "/contracts/a.yaml": "response:\n  bodyFromFile: body.json",
      "/contracts/b.yaml": "response:\n  bodyFromFileAsBytes: ./body.json",
      "/contracts/body.json": "{}",
    });

    const scan = await scanContractsWithFiles("/contracts");

    expect(scan.files.map((f) => [f.path, f.referencedBy])).toEqual([
      ["body.json", ["a.yaml", "b.yaml"]],
    ]);
    const byteReads = mockReadFile.mock.calls.filter(
      ([path, encoding]) => path === "/contracts/body.json" && encoding === undefined,
    );
    expect(byteReads).toHaveLength(1);
  });

  it("should_report_a_referenced_file_missing_on_disk", async () => {
    mockReaddir.mockResolvedValueOnce([dirent("a.yaml", false)] as unknown as fs.Dirent[]);
    mockDisk({ "/contracts/a.yaml": "response:\n  bodyFromFile: missing.json" });

    const scan = await scanContractsWithFiles("/contracts");

    expect(scan.files).toEqual([]);
    expect(scan.problems).toEqual([
      {
        contractName: "a.yaml",
        reference: "missing.json",
        message: 'Referenced file "missing.json" cannot be read: ENOENT /contracts/missing.json',
      },
    ]);
  });

  it.each(["../../outside.json", "/etc/passwd"])(
    "should_report_a_reference_outside_the_contracts_directory_without_reading_it_%s",
    async (reference) => {
      mockReaddir.mockResolvedValueOnce([
        dirent("orders", true),
      ] as unknown as fs.Dirent[]);
      mockReaddir.mockResolvedValueOnce([dirent("a.yaml", false)] as unknown as fs.Dirent[]);
      mockDisk({ "/contracts/orders/a.yaml": `response:\n  bodyFromFile: ${reference}` });

      const scan = await scanContractsWithFiles("/contracts");

      expect(scan.files).toEqual([]);
      expect(scan.problems).toEqual([
        {
          contractName: "orders/a.yaml",
          reference,
          message: `Referenced file "${reference}" is outside the contracts directory`,
        },
      ]);
      expect(mockReadFile).toHaveBeenCalledTimes(1);
    },
  );
});
