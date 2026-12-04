import { readdir, readFile } from "node:fs/promises";
import { join, relative } from "node:path";
import { resolveContractFilePath } from "@stubborn-sh/broker-client";
import { detectContentType, knownExtensions } from "./content-type.js";

/** A contract file discovered by the scanner. */
export interface ScannedContract {
  /**
   * Path of the file relative to the scan root, with `/` separators (e.g. `orders/get.yaml`).
   * The publisher publishes it under {@link brokerContractName} of this path.
   */
  readonly contractName: string;
  /** Raw file content as a string. */
  readonly content: string;
  /** Detected content type (e.g., "application/x-spring-cloud-contract+yaml"). */
  readonly contentType: string;
}

/** A file that one or more YAML contracts reference, read from disk. */
export interface ReferencedFile {
  /**
   * Path of the file relative to the scan root, with `/` separators: the reference resolved
   * against the contract's directory (`payload.json` in `orders/get.yaml` →
   * `orders/payload.json`), as the broker stores it next to the contract names.
   */
  readonly path: string;
  /** The raw bytes of the file. */
  readonly content: Buffer;
  /** The contracts referencing it, as {@link ScannedContract.contractName}. */
  readonly referencedBy: readonly string[];
}

/** A file reference in a contract that cannot be published. */
export interface ReferenceProblem {
  /** The referencing contract, as {@link ScannedContract.contractName}. */
  readonly contractName: string;
  /** The reference as written in the contract. */
  readonly reference: string;
  readonly message: string;
}

/** The contracts in a directory and the files they reference. */
export interface ContractScan {
  readonly contracts: readonly ScannedContract[];
  /** The referenced files that could be read, sorted by path. */
  readonly files: readonly ReferencedFile[];
  /** References outside the scan root and referenced files that cannot be read. */
  readonly problems: readonly ReferenceProblem[];
}

/** A file reference of a contract, resolved against the scan root (undefined if outside it). */
interface Reference {
  readonly contractName: string;
  readonly reference: string;
  readonly path: string | undefined;
}

/** A referenced file while its referencing contracts are collected. */
interface CollectingFile {
  readonly path: string;
  readonly content: Buffer;
  readonly referencedBy: string[];
}

/** The contracts in a directory and the file references of its YAML contracts. */
interface Collected {
  readonly contracts: readonly ScannedContract[];
  readonly references: readonly Reference[];
}

/**
 * Recursively scan a directory for contract files, sorted by name as the JVM publisher walks it.
 * Only files with known contract extensions are included, and files that a YAML contract
 * references (`bodyFromFile`, `bodyFromFileAsBytes`, `fileContentFromFileAsBytes`,
 * `metadata.kafka.avro.schemaFromFile`, relative to the contract) are left out: they are
 * payloads and schemas, not contracts.
 */
export async function scanContracts(directory: string): Promise<readonly ScannedContract[]> {
  return (await collect(directory)).contracts;
}

/**
 * {@link scanContracts}, plus the files the YAML contracts reference, read from disk as raw
 * bytes so the publisher can publish them next to the contracts for stubs loaded from the broker
 * to resolve. A reference outside the scan root, or to a file that cannot be read, is reported
 * as a problem of the referencing contract.
 */
export async function scanContractsWithFiles(directory: string): Promise<ContractScan> {
  const { contracts, references } = await collect(directory);
  const reads = new Map<string, Buffer | Error>();
  const files = new Map<string, CollectingFile>();
  const problems: ReferenceProblem[] = [];

  for (const { contractName, reference, path } of references) {
    if (path === undefined) {
      problems.push({
        contractName,
        reference,
        message: `Referenced file "${reference}" is outside the contracts directory`,
      });
      continue;
    }
    let content = reads.get(path);
    if (content === undefined) {
      content = await readBytes(join(directory, ...path.split("/")));
      reads.set(path, content);
    }
    if (content instanceof Error) {
      problems.push({
        contractName,
        reference,
        message: `Referenced file "${reference}" cannot be read: ${content.message}`,
      });
      continue;
    }
    const file: CollectingFile = files.get(path) ?? { path, content, referencedBy: [] };
    if (!file.referencedBy.includes(contractName)) file.referencedBy.push(contractName);
    files.set(path, file);
  }

  return { contracts, files: [...files.values()].sort(byPath), problems };
}

function byPath(a: ReferencedFile, b: ReferencedFile): number {
  return a.path < b.path ? -1 : a.path > b.path ? 1 : 0;
}

async function readBytes(path: string): Promise<Buffer | Error> {
  try {
    return await readFile(path);
  } catch (err: unknown) {
    return err instanceof Error ? err : new Error(String(err));
  }
}

async function collect(directory: string): Promise<Collected> {
  const extensions = new Set(knownExtensions());
  const contracts: ScannedContract[] = [];

  await walk(directory, directory, extensions, contracts);

  const references = contracts
    .filter((c) => isYaml(c.contractName))
    .flatMap((c) =>
      referencedFiles(c.content).map((reference) => ({
        contractName: c.contractName,
        reference,
        path: resolveContractFilePath(c.contractName, reference),
      })),
    );
  const referenced = new Set(references.map((r) => r.path));
  return { contracts: contracts.filter((c) => !referenced.has(c.contractName)), references };
}

async function walk(
  rootDir: string,
  currentDir: string,
  extensions: ReadonlySet<string>,
  contracts: ScannedContract[],
): Promise<void> {
  const entries = await readdir(currentDir, { withFileTypes: true });
  entries.sort((a, b) => (a.name < b.name ? -1 : a.name > b.name ? 1 : 0));

  for (const entry of entries) {
    const fullPath = join(currentDir, entry.name);

    if (entry.isDirectory()) {
      await walk(rootDir, fullPath, extensions, contracts);
      continue;
    }

    if (!entry.isFile()) {
      continue;
    }

    const contentType = detectContentType(entry.name);
    if (contentType === null) {
      continue;
    }

    const content = await readFile(fullPath, "utf-8");
    const contractName = relative(rootDir, fullPath).replace(/\\/g, "/");

    contracts.push({ contractName, content, contentType });
  }
}

function isYaml(path: string): boolean {
  return /\.ya?ml$/i.test(path);
}

const FILE_KEYS = [
  "bodyFromFile",
  "bodyFromFileAsBytes",
  "fileContentFromFileAsBytes",
  // metadata.kafka.avro.schemaFromFile: the Avro schema the JVM Kafka sender serializes with.
  "schemaFromFile",
];

/**
 * The files a YAML contract references, as written in it. The keys are found line by line in
 * block style (as contracts are written), so the publisher needs no YAML parser.
 */
function referencedFiles(content: string): string[] {
  const paths: string[] = [];
  for (const line of content.split(/\r?\n/)) {
    let entry = line.trimStart();
    if (entry.startsWith("- ")) entry = entry.slice(2).trimStart();
    for (const key of FILE_KEYS) {
      if (!entry.startsWith(key)) continue;
      const rest = entry.slice(key.length).trimStart();
      if (!rest.startsWith(":")) continue;
      const path = scalar(rest.slice(1).trim());
      if (path !== "") paths.push(path);
    }
  }
  return paths;
}

/** The value of a single-line YAML scalar: quoted, or plain with an optional comment. */
function scalar(value: string): string {
  if (value.startsWith('"')) {
    const end = /^"((?:[^"\\]|\\.)*)"/.exec(value);
    if (end === null) return "";
    try {
      return JSON.parse(`"${end[1] ?? ""}"`) as string;
    } catch {
      return end[1] ?? "";
    }
  }
  if (value.startsWith("'")) {
    const end = /^'((?:[^']|'')*)'/.exec(value);
    return end === null ? "" : (end[1] ?? "").replace(/''/g, "'");
  }
  return value.replace(/[ \t]+#.*$/, "");
}
