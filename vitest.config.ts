import { readFile } from "node:fs/promises";
import { readFileSync } from "node:fs";

import { cloudflareTest, readD1Migrations } from "@cloudflare/vitest-plugin";
import { ModuleKind, ScriptTarget, transpileModule } from "typescript";
import { defineConfig } from "vitest/config";

// The provider Worker takes its issuer from the request origin, so each loopback port is an issuer
// of its own: the default test provider, legacy Access accounts, and Ory (ADR-015).
const OIDC_TEST_ISSUER = "http://127.0.0.1:8788";
const OIDC_ACCESS_ISSUER = "http://127.0.0.1:8789";
const OIDC_ORY_ISSUER = "http://127.0.0.1:8790";

const OIDC_BINDINGS = {
  OIDC_PROVIDERS: "test",
  OIDC_TEST_ISSUER,
  OIDC_TEST_CLIENT_ID: "test-client",
  OIDC_TEST_CLIENT_SECRET: "test-secret",
  OIDC_TEST_REDIRECT_URI: "http://localhost:8787/auth/oidc/test/callback",
  // The Access and Ory providers exist for the ADR-015 tests, which switch them on
  // per request; by default only the test provider is configured and takeover is off.
  OIDC_ACCESS_ISSUER,
  OIDC_ACCESS_CLIENT_ID: "test-client",
  OIDC_ACCESS_CLIENT_SECRET: "test-secret",
  OIDC_ACCESS_REDIRECT_URI: "http://localhost:8787/auth/oidc/access/callback",
  OIDC_ORY_ISSUER,
  OIDC_ORY_CLIENT_ID: "test-client",
  OIDC_ORY_CLIENT_SECRET: "test-secret",
  OIDC_ORY_REDIRECT_URI: "http://localhost:8787/auth/oidc/ory/callback",
  OIDC_LEGACY_LINK_ISSUER: "",
  OAUTH_ISSUER: "http://localhost:8787",
};

async function auxiliaryScript(path: string): Promise<string> {
  return transpileModule(await readFile(path, "utf8"), {
    compilerOptions: { module: ModuleKind.ESNext, target: ScriptTarget.ES2023 },
  }).outputText;
}

/** The outbound router and the signing provider it reaches over a service binding. */
function auxiliaryWorkers(provider: string, router: string) {
  return [
    {
      name: "outbound-router",
      modules: true,
      script: router,
      compatibilityDate: "2026-11-26",
      serviceBindings: { OIDC_PROVIDER: { name: "oidc-provider", entrypoint: "OidcProvider" } },
    },
    { name: "oidc-provider", modules: true, script: provider, compatibilityDate: "2026-11-26" },
  ];
}

export default defineConfig(async () => {
  // Read the D1 migrations on the Node side and hand them to the Workers pool
  // as a test-only binding; test code cannot import the Node-side plugin entry.
  const migrations = await readD1Migrations("migrations");

  // Auxiliary Workers load plain JavaScript; the provider and the router are TypeScript like the tests.
  const provider = await auxiliaryScript("test/oidc-provider.ts");
  const router = await auxiliaryScript("test/outbound.ts");

  return {
    plugins: [
      cloudflareTest({
        wrangler: { configPath: "./wrangler.jsonc" },
        miniflare: {
          bindings: {
            TEST_MIGRATIONS: migrations,
            TEST_OPENAPI_JSON: readFileSync("openapi.json", "utf8"),
            ...OIDC_BINDINGS,
          },
          // Every outbound fetch of the Worker under test, and of the tests that
          // share its isolate, goes through the router in test/outbound.ts.
          outboundService: { name: "outbound-router", entrypoint: "OutboundRouter" },
          workers: auxiliaryWorkers(provider, router),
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
