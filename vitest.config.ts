import { readFile } from "node:fs/promises";
import { readFileSync } from "node:fs";

import { cloudflareTest, readD1Migrations } from "@cloudflare/vitest-plugin";
import { ModuleKind, ScriptTarget, transpileModule } from "typescript";
import { defineConfig } from "vitest/config";

// Any loopback origin works: the provider Worker answers every outbound fetch.
const OIDC_TEST_ISSUER = "http://127.0.0.1:8788";

export default defineConfig(async () => {
  // Read the D1 migrations on the Node side and hand them to the Workers pool
  // as a test-only binding; test code cannot import the Node-side plugin entry.
  const migrations = await readD1Migrations("migrations");

  // Auxiliary Workers load plain JavaScript; the provider is TypeScript like the tests.
  const provider = transpileModule(await readFile("test/oidc-provider.ts", "utf8"), {
    compilerOptions: { module: ModuleKind.ESNext, target: ScriptTarget.ES2023 },
  }).outputText;

  return {
    plugins: [
      cloudflareTest({
        wrangler: { configPath: "./wrangler.jsonc" },
        miniflare: {
          bindings: {
            TEST_MIGRATIONS: migrations,
            TEST_OPENAPI_JSON: readFileSync("openapi.json", "utf8"),
            OIDC_PROVIDERS: "test",
            OIDC_TEST_ISSUER,
            OIDC_TEST_CLIENT_ID: "test-client",
            OIDC_TEST_CLIENT_SECRET: "test-secret",
            OIDC_TEST_REDIRECT_URI: "http://localhost:8787/auth/oidc/test/callback",
            OAUTH_ISSUER: "http://localhost:8787",
          },
          // Every outbound fetch of the Worker under test, and of the tests that
          // share its isolate, reaches the local signing provider.
          outboundService: { name: "oidc-provider", entrypoint: "OidcProvider" },
          workers: [
            {
              name: "oidc-provider",
              modules: true,
              script: provider,
              compatibilityDate: "2026-11-26",
            },
          ],
        },
      }),
    ],
    test: {
      include: ["test/**/*.spec.ts"],
      setupFiles: ["test/setup.ts"],
      passWithNoTests: true,
    },
  };
});
