import { BrokerConflictError } from "@stubborn-sh/broker-client";
import type {
  BrokerClient,
  ContractFileResponse,
  ContractResponse,
} from "@stubborn-sh/broker-client";
import type { ReferencedFile, ScannedContract } from "./scanner.js";
import { scanContractsWithFiles } from "./scanner.js";
import { brokerContractName } from "./content-type.js";

/** Options for publishing contracts. */
export interface PublishOptions {
  /** Application name to publish contracts for. */
  readonly applicationName: string;
  /** Version of the application. */
  readonly version: string;
  /** Directory containing contract files. */
  readonly contractsDir: string;
}

/** Result of a publish operation. */
export interface PublishResult {
  readonly published: readonly ContractResponse[];
  /** The files the contracts reference, published for the version. */
  readonly publishedFiles: readonly ContractFileResponse[];
  /**
   * Paths of referenced files the broker already had for the version (`409`), left as they
   * are: a file is published once per version.
   */
  readonly existingFiles: readonly string[];
  readonly errors: readonly PublishError[];
}

/** A single contract publish failure. */
export interface PublishError {
  /** The contract, as published (see {@link brokerContractName}). */
  readonly contractName: string;
  /** For a failed upload of a file the contract references: the file's path. */
  readonly filePath?: string;
  readonly error: Error;
}

/** Publishes contracts from a directory to the broker. */
export class ContractPublisher {
  private readonly client: BrokerClient;

  constructor(client: BrokerClient) {
    this.client = client;
  }

  /**
   * Scan a directory for contracts and publish them to the broker, then the files they reference
   * (each once, under its path relative to the directory), so that stubs loaded from the broker
   * can resolve them. A contract with a reference that cannot be published (outside the
   * directory, or to a file that cannot be read) is not published but reported as an error.
   * Returns published contracts and files and any errors encountered.
   */
  async publish(options: PublishOptions): Promise<PublishResult> {
    const scan = await scanContractsWithFiles(options.contractsDir);

    const published: ContractResponse[] = [];
    const publishedFiles: ContractFileResponse[] = [];
    const existingFiles: string[] = [];
    const errors: PublishError[] = [];

    const skipped = new Set<string>();
    for (const problem of scan.problems) {
      skipped.add(problem.contractName);
      errors.push({
        contractName: brokerContractName(problem.contractName),
        error: new Error(problem.message),
      });
    }

    for (const contract of scan.contracts) {
      if (skipped.has(contract.contractName)) continue;
      try {
        published.push(await this.publishOne(options.applicationName, options.version, contract));
      } catch (err: unknown) {
        errors.push({
          contractName: brokerContractName(contract.contractName),
          error: toError(err),
        });
      }
    }

    for (const file of scan.files) {
      const referencedBy = file.referencedBy.filter((name) => !skipped.has(name));
      if (referencedBy.length === 0) continue;
      try {
        publishedFiles.push(await this.publishFile(options.applicationName, options.version, file));
      } catch (err: unknown) {
        if (err instanceof BrokerConflictError) {
          existingFiles.push(file.path);
          continue;
        }
        errors.push({
          contractName: brokerContractName(referencedBy[0] ?? file.path),
          filePath: file.path,
          error: toError(err),
        });
      }
    }

    return { published, publishedFiles, existingFiles, errors };
  }

  /**
   * Publish a single pre-scanned contract, under its path without the file extension (see
   * {@link brokerContractName}), as the JVM publisher names it.
   */
  async publishOne(
    applicationName: string,
    version: string,
    contract: ScannedContract,
  ): Promise<ContractResponse> {
    return this.client.publishContract(applicationName, version, {
      contractName: brokerContractName(contract.contractName),
      content: contract.content,
      contentType: contract.contentType,
    });
  }

  private async publishFile(
    applicationName: string,
    version: string,
    file: ReferencedFile,
  ): Promise<ContractFileResponse> {
    return this.client.publishContractFile(applicationName, version, {
      path: file.path,
      content: file.content.toString("base64"),
    });
  }
}

function toError(err: unknown): Error {
  return err instanceof Error ? err : new Error(String(err));
}
