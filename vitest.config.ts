import { execFileSync } from "node:child_process";
import { mkdir, readFile, writeFile } from "node:fs/promises";
import { readdirSync, readFileSync } from "node:fs";
import { resolve } from "node:path";

import { cloudflareTest, readD1Migrations } from "@cloudflare/vitest-plugin";
import { kotlinMainSources, weekDisplayHistory } from "./vitest.week-display.ts";
import { ModuleKind, ScriptTarget, transpileModule } from "typescript";
import { defineConfig } from "vitest/config";
import { experimental_readRawConfig } from "wrangler";
import { kotlinBangHistory, kotlinSources } from "./vitest.kotlin-bang.ts";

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
  // Access never asserted email_verified; production no longer configures Access (03.12.2026).
  OIDC_ACCESS_REQUIRE_EMAIL_VERIFIED: "false",
  OIDC_ORY_ISSUER,
  OIDC_ORY_CLIENT_ID: "test-client",
  OIDC_ORY_CLIENT_SECRET: "test-secret",
  OIDC_ORY_REDIRECT_URI: "http://localhost:8787/auth/oidc/ory/callback",
  OIDC_LEGACY_LINK_ISSUER: "",
  OAUTH_ISSUER: "http://localhost:8787",
};

// The Strava integration is on in tests with throwaway values; the provider double in
// test/strava-provider.ts answers over the outbound router, never the real API.
const STRAVA_BINDINGS = {
  STRAVA_CLIENT_ID: "test-client",
  STRAVA_CLIENT_SECRET: "test-secret",
  STRAVA_TOKEN_KEY: "test-token-key",
};

// The identity gate double (test/identity-gate.ts) checks the header secret like Traefik does.
const IDENTITY_GATE_SECRET = "test-gate-secret";

/**
 * wrangler.jsonc without its mTLS certificate binding and its service bindings. Miniflare can only
 * run the certificate remotely, against the live gate, and stammkneipe-billing is another repo, so
 * the tests bind IDENTITY_GATE and BILLING to doubles instead. Paths become absolute because the
 * copy lives under .wrangler/.
 */
async function testWranglerConfig(): Promise<string> {
  const { rawConfig } = experimental_readRawConfig({ config: "wrangler.jsonc" });

  const {
    mtls_certificates: _remoteOnly,
    services: _otherRepos,
    $schema: _schema,
    ...config
  } = rawConfig;

  const path = resolve(".wrangler/vitest/wrangler.json");

  await mkdir(resolve(".wrangler/vitest"), { recursive: true });
  await writeFile(
    path,
    JSON.stringify({
      ...config,
      main: resolve(config.main ?? "src/index.ts"),
      assets: { ...config.assets, directory: resolve(config.assets?.directory ?? "public") },
    }),
  );

  return path;
}

async function auxiliaryScript(path: string): Promise<string> {
  return transpileModule(await readFile(path, "utf8"), {
    compilerOptions: { module: ModuleKind.ESNext, target: ScriptTarget.ES2023 },
  }).outputText;
}

interface AuxiliaryScripts {
  readonly provider: string;
  readonly router: string;
  readonly gate: string;
  readonly talos: string;
  readonly keto: string;
  readonly billing: string;
  readonly strava: string;
  readonly hub: string;
}

/**
 * The outbound router and the signing provider; the identity gate with Talos and Keto behind it;
 * the billing double.
 */
function auxiliaryWorkers(scripts: AuxiliaryScripts) {
  return [
    {
      name: "outbound-router",
      modules: true,
      script: scripts.router,
      compatibilityDate: "2026-11-26",
      serviceBindings: {
        OIDC_PROVIDER: { name: "oidc-provider", entrypoint: "OidcProvider" },
        STRAVA_PROVIDER: { name: "strava-provider", entrypoint: "StravaProvider" },
        HUB_PROVIDER: { name: "hub-provider", entrypoint: "HubProvider" },
      },
    },
    {
      name: "strava-provider",
      modules: true,
      script: scripts.strava,
      compatibilityDate: "2026-11-26",
    },
    { name: "hub-provider", modules: true, script: scripts.hub, compatibilityDate: "2026-11-26" },
    {
      name: "oidc-provider",
      modules: true,
      script: scripts.provider,
      compatibilityDate: "2026-11-26",
    },
    {
      name: "identity-gate",
      modules: true,
      script: scripts.gate,
      compatibilityDate: "2026-11-26",
      bindings: { GATE_SECRET: IDENTITY_GATE_SECRET },
      serviceBindings: {
        TALOS: { name: "talos", entrypoint: "TalosDouble" },
        KETO: { name: "keto", entrypoint: "KetoDouble" },
      },
    },
    { name: "talos", modules: true, script: scripts.talos, compatibilityDate: "2026-11-26" },
    { name: "keto", modules: true, script: scripts.keto, compatibilityDate: "2026-11-26" },
    { name: "billing", modules: true, script: scripts.billing, compatibilityDate: "2026-11-26" },
  ];
}

interface RouteSource {
  readonly file: string;
  readonly source: string;
}

function routeSources(): readonly RouteSource[] {
  const sources: RouteSource[] = [];

  for (const file of readdirSync("src/routes"))
    if (file.endsWith(".ts"))
      sources.push({ file, source: readFileSync(resolve("src/routes", file), "utf8") });

  return sources;
}

function capabilitySources(dir: string, prefix: string): readonly RouteSource[] {
  const sources: RouteSource[] = [];

  for (const entry of readdirSync(dir, { withFileTypes: true })) {
    if (entry.name === "build" || entry.name.endsWith(".xcodeproj")) continue;

    const full = resolve(dir, entry.name);
    const rel = prefix + "/" + entry.name;

    const listed =
      entry.name.endsWith(".plist") ||
      entry.name.endsWith(".entitlements") ||
      entry.name === "project.yml";

    if (entry.isDirectory()) sources.push(...capabilitySources(full, rel));
    else if (listed) sources.push({ file: rel, source: readFileSync(full, "utf8") });
  }

  return sources;
}

function serverSources(dir: string, prefix: string): readonly RouteSource[] {
  const sources: RouteSource[] = [];

  for (const entry of readdirSync(dir, { withFileTypes: true })) {
    const full = resolve(dir, entry.name);
    const rel = prefix + "/" + entry.name;

    if (entry.isDirectory()) sources.push(...serverSources(full, rel));
    else if (entry.name.endsWith(".ts"))
      sources.push({ file: rel, source: readFileSync(full, "utf8") });
  }

  return sources;
}

// 2ebabb67 is main when listPrograms still defaulted to German, against ADR-019's English fallback.
const LOCALE_BYPASS_COMMIT = "2ebabb677bf644104ff27d2de64e4d6629166a93";

function localeBypassHistory(): readonly RouteSource[] {
  const file = "src/db/programs.ts";

  return [
    {
      file,
      source: execFileSync("git", ["show", LOCALE_BYPASS_COMMIT + ":" + file], {
        encoding: "utf8",
      }),
    },
  ];
}

interface SwiftSource {
  readonly path: string;
  readonly source: string;
}

function swiftSources(dir: string, prefix: string): readonly SwiftSource[] {
  const out: SwiftSource[] = [];

  for (const entry of readdirSync(dir, { withFileTypes: true })) {
    const full = resolve(dir, entry.name);
    const rel = prefix + "/" + entry.name;

    if (entry.isDirectory()) out.push(...swiftSources(full, rel));
    else if (entry.name.endsWith(".swift"))
      out.push({ path: rel, source: readFileSync(full, "utf8") });
  }

  return out;
}

/** The test-only bindings: files and route sources read on the Node side. */
function testFileBindings(
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- The migrations binding is typed mutable by cloudflare:test; this helper only hands it through.
  migrations: readonly Readonly<Awaited<ReturnType<typeof readD1Migrations>>[number]>[],
) {
  return {
    TEST_MIGRATIONS: migrations,
    TEST_OPENAPI_JSON: readFileSync("openapi.json", "utf8"),
    TEST_PLATES_VECTORS: readFileSync("data/plates-vectors.json", "utf8"),
    TEST_CALCULATOR_VECTORS: readFileSync("data/calculators-vectors.json", "utf8"),
    TEST_ROUTE_SOURCES: routeSources(),
    TEST_SERVER_SOURCES: serverSources("src", "src"),
    TEST_LOCALE_HISTORY: localeBypassHistory(),
    TEST_COACH_DOC: readFileSync("docs/coach-agent.md", "utf8"),
    TEST_IOS_SWIFT_SOURCES: swiftSources("ios/Makarra", "ios/Makarra"),
    TEST_IOS_CAPABILITY_SOURCES: capabilitySources("ios", "ios"),
    TEST_KOTLIN_SOURCES: kotlinSources("android", "android"),
    TEST_KOTLIN_BANG_HISTORY: kotlinBangHistory(),
    TEST_KOTLIN_MAIN_SOURCES: kotlinMainSources("android", "android"),
    TEST_WEEK_DISPLAY_HISTORY: weekDisplayHistory(),
    ...OIDC_BINDINGS,
    ...STRAVA_BINDINGS,
    IDENTITY_GATE_SECRET,
  };
}

export default defineConfig(async () => {
  // Read the D1 migrations on the Node side and hand them to the Workers pool
  // as a test-only binding; test code cannot import the Node-side plugin entry.
  const migrations = await readD1Migrations("migrations");

  // Auxiliary Workers load plain JavaScript; the provider and the router are TypeScript like the tests.
  const scripts: AuxiliaryScripts = {
    provider: await auxiliaryScript("test/oidc-provider.ts"),
    router: await auxiliaryScript("test/outbound.ts"),
    gate: await auxiliaryScript("test/identity-gate.ts"),
    talos: await auxiliaryScript("test/talos-double.ts"),
    keto: await auxiliaryScript("test/keto-double.ts"),
    billing: await auxiliaryScript("test/billing-double.ts"),
    strava: await auxiliaryScript("test/strava-provider.ts"),
    hub: await auxiliaryScript("test/hub-provider.ts"),
  };

  return {
    plugins: [
      cloudflareTest({
        wrangler: { configPath: await testWranglerConfig() },
        miniflare: {
          bindings: testFileBindings(migrations),
          serviceBindings: {
            IDENTITY_GATE: { name: "identity-gate", entrypoint: "IdentityGateDouble" },
            BILLING: { name: "billing", entrypoint: "BillingDouble" },
          },
          // Every outbound fetch of the Worker under test, and of the tests that
          // share its isolate, goes through the router in test/outbound.ts.
          outboundService: { name: "outbound-router", entrypoint: "OutboundRouter" },
          workers: auxiliaryWorkers(scripts),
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
