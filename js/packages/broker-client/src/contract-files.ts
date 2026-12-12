import type { BrokerClient } from "./client.js";
import { BrokerNotFoundError } from "./errors.js";
import { fetchAllPages } from "./pagination.js";
import type { ContractFileResponse } from "./types.js";

/**
 * The broker path of a file a contract references: the reference as written in the contract
 * (relative to the contract), resolved against the directory of the contract name, as
 * `posix.normalize(posix.join(posix.dirname(contractName), relativePath))` does (`orders/get` +
 * `payload.json` → `orders/payload.json`). Returns undefined for a reference the broker cannot
 * hold: empty, absolute, with a `\`, or resolving outside the root of the contracts.
 */
export function resolveContractFilePath(
  contractName: string,
  relativePath: string,
): string | undefined {
  if (relativePath === "" || relativePath.startsWith("/") || relativePath.includes("\\")) {
    return undefined;
  }
  const slash = contractName.lastIndexOf("/");
  const directory = slash === -1 ? [] : contractName.slice(0, slash).split("/");
  const segments: string[] = [];
  for (const segment of [...directory, ...relativePath.split("/")]) {
    if (segment === "" || segment === ".") continue;
    if (segment !== "..") {
      segments.push(segment);
    } else if (segments.pop() === undefined) {
      return undefined;
    }
  }
  return segments.length === 0 ? undefined : segments.join("/");
}

/**
 * Reads the files contracts from the broker reference out of the broker's contract files: given
 * the contract name and the path as written in the contract, returns the file's raw bytes, or
 * undefined when the broker has no such file.
 */
export function brokerContractFileReader(
  files: readonly ContractFileResponse[],
): (contractName: string, relativePath: string) => Uint8Array | undefined {
  const contents = new Map<string, string>(files.map((f) => [f.path, f.content]));
  return (contractName, relativePath) => {
    const path = resolveContractFilePath(contractName, relativePath);
    const content = path === undefined ? undefined : contents.get(path);
    return content === undefined ? undefined : decodeBase64(content);
  };
}

/**
 * Every file published for an application version. A broker without the contract files API
 * answers 404; that is read as no files.
 */
export async function fetchAllContractFiles(
  client: Pick<BrokerClient, "listContractFiles">,
  applicationName: string,
  version: string,
): Promise<readonly ContractFileResponse[]> {
  try {
    return await fetchAllPages((params) =>
      client.listContractFiles(applicationName, version, params),
    );
  } catch (err: unknown) {
    if (err instanceof BrokerNotFoundError) return [];
    throw err;
  }
}

function decodeBase64(value: string): Uint8Array {
  return Uint8Array.from(atob(value), (char) => char.charCodeAt(0));
}
