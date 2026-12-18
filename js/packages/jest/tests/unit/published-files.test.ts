import { describe, it, expect } from "vitest";
import { existsSync, readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";
import { fileURLToPath } from "node:url";

const packagesDir = fileURLToPath(new URL("../../../", import.meta.url));

interface ExportTarget {
  readonly types: string;
  readonly default: string;
}

interface PackageManifest {
  readonly main?: string;
  readonly types?: string;
  readonly exports?: Readonly<Record<string, Readonly<Record<string, ExportTarget>>>>;
}

function promisedFiles(packageName: string): readonly string[] {
  const manifest = JSON.parse(
    readFileSync(join(packagesDir, packageName, "package.json"), "utf-8"),
  ) as PackageManifest;
  const exported = Object.values(manifest.exports ?? {}).flatMap((entry) =>
    Object.values(entry).flatMap((target) => [target.types, target.default]),
  );
  return [...new Set([manifest.main, manifest.types, ...exported])].filter(
    (file) => file !== undefined,
  );
}

describe("published files", () => {
  // These files come from the build, so the packages have to be built first.
  it.each(readdirSync(packagesDir))("should build every file package.json of %s names", (name) => {
    const missing = promisedFiles(name).filter(
      (file) => !existsSync(join(packagesDir, name, file)),
    );

    expect(missing).toEqual([]);
  });
});
