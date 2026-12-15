import { defineConfig } from "tsup";

export default defineConfig({
  entry: ["src/index.ts"],
  format: ["esm", "cjs"],
  // tsup passes only the entry files to TypeScript, which a composite project rejects.
  dts: { compilerOptions: { composite: false } },
  clean: true,
  sourcemap: true,
  external: ["@stubborn-sh/broker-client", "@stubborn-sh/stub-server", "@stubborn-sh/verifier"],
});
