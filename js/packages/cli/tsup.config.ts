import { defineConfig } from "tsup";

export default defineConfig({
  entry: ["src/index.ts"],
  format: ["esm"],
  // tsup passes only the entry files to TypeScript, which a composite project rejects.
  dts: { compilerOptions: { composite: false } },
  clean: true,
  sourcemap: true,
  banner: { js: "#!/usr/bin/env node" },
  external: ["@stubborn-sh/broker-client"],
});
