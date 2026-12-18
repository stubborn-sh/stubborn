import { defineConfig } from "tsup";

export default defineConfig({
  entry: ["src/index.ts", "src/supertest.ts"],
  format: ["esm", "cjs"],
  // tsup passes only the entry files to TypeScript, which a composite project rejects.
  dts: { compilerOptions: { composite: false } },
  clean: true,
  sourcemap: true,
  // supertest is an optional peer dependency, loaded at run time.
  external: ["@stubborn-sh/broker-client", "@stubborn-sh/stub-server", "supertest"],
});
