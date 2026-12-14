import { z } from "zod";

/**
 * The four apps that may send `X-Makarra-Client`. Watch apps proxy their commands through the
 * phone today, but the Worker accepts their platform so a watch that calls directly later is not
 * a surprise.
 */
export const CLIENT_PLATFORMS = ["ios", "watchos", "android", "wearos"] as const;

export type ClientPlatform = (typeof CLIENT_PLATFORMS)[number];

/**
 * What `X-Makarra-Client: <platform>/<versionName> (<build>)` says. Anything absent, malformed, or
 * from another platform is `unknown`, which is never gated: web, MCP, and API-key callers send no
 * header at all.
 */
export type ClientVersion =
  | {
      readonly kind: "known";
      readonly platform: ClientPlatform;
      readonly version: string;
      readonly build: string;
    }
  | { readonly kind: "unknown" };

const UNKNOWN: ClientVersion = { kind: "unknown" };

/** Dotted digits only. A suffix like `-beta` is not comparable, so it parses as unknown. */
const VERSION = /^\d+(?:\.\d+)*$/u;

const HEADER =
  /^(ios|watchos|android|wearos)\/(\d+(?:\.\d+)*)(?: \(([0-9A-Za-z][0-9A-Za-z.+-]*)\))?$/u;

function isPlatform(value: string): value is ClientPlatform {
  return CLIENT_PLATFORMS.some((platform) => platform === value);
}

export function parseClientVersion(header: string | null | undefined): ClientVersion {
  const match = HEADER.exec(header?.trim() ?? "");

  if (match === null) return UNKNOWN;

  const [, platform, version, build = ""] = match;

  if (platform === undefined || version === undefined || !isPlatform(platform)) return UNKNOWN;

  return { kind: "known", platform, version, build };
}

/**
 * Compares two dotted-digit versions, missing parts counting as 0: `1.2` equals `1.2.0`, and
 * `1.10` is above `1.9`. Returns a negative number, zero, or a positive number like a comparator.
 */
export function compareVersions(left: string, right: string): number {
  const leftParts = left.split(".").map(Number);
  const rightParts = right.split(".").map(Number);
  const length = Math.max(leftParts.length, rightParts.length);

  for (let index = 0; index < length; index += 1) {
    const leftPart = leftParts[index] ?? 0;
    const rightPart = rightParts[index] ?? 0;

    if (leftPart !== rightPart) return leftPart < rightPart ? -1 : 1;
  }

  return 0;
}

export type MinimumVersion = {
  readonly minimum: string;
  readonly storeUrl?: string;
};

/** Per platform, from `CLIENT_VERSION_GATE`. Empty means nothing is enforced. */
export type VersionGate = ReadonlyMap<ClientPlatform, MinimumVersion>;

/** The gate plus what the config lost on the way: platforms with an unusable entry, or `json`. */
export type VersionGateConfig = {
  readonly gate: VersionGate;
  readonly ignored: readonly string[];
};

const NO_PLATFORMS: VersionGate = new Map();

const NO_CONFIG: VersionGateConfig = { gate: NO_PLATFORMS, ignored: [] };

const gateEntrySchema = z.object({
  minimum: z.string().regex(VERSION),
  store: z.string().min(1).optional(),
});

const gateSchema = z.record(z.string(), z.unknown());

/**
 * Reads the deploy-time JSON, e.g. `{"ios":{"minimum":"1.2","store":"https://…"},"android":{"minimum":"0.2.0"}}`.
 * A missing, malformed, or invalid value enforces nothing, so a typo can never lock out an app; the
 * `ignored` list lets the caller say so in the log.
 */
export function readVersionGate(raw: string | undefined): VersionGateConfig {
  if (raw === undefined || raw.trim() === "") return NO_CONFIG;

  let value: unknown;

  try {
    value = JSON.parse(raw);
  } catch {
    return { gate: NO_PLATFORMS, ignored: ["json"] };
  }

  const parsed = gateSchema.safeParse(value);

  if (!parsed.success) return { gate: NO_PLATFORMS, ignored: ["json"] };

  const gate = new Map<ClientPlatform, MinimumVersion>();
  const ignored: string[] = [];

  for (const platform of CLIENT_PLATFORMS) {
    const entry = gateEntrySchema.safeParse(parsed.data[platform]);

    if (entry.success) {
      gate.set(
        platform,
        entry.data.store === undefined
          ? { minimum: entry.data.minimum }
          : { minimum: entry.data.minimum, storeUrl: entry.data.store },
      );
    } else if (parsed.data[platform] !== undefined) {
      ignored.push(platform);
    }
  }

  return { gate, ignored };
}

/** Just the enforceable minimums; [readVersionGate] also says what was ignored. */
export function parseVersionGate(raw: string | undefined): VersionGate {
  return readVersionGate(raw).gate;
}

export type ClientVerdict =
  | { readonly kind: "pass" }
  | {
      readonly kind: "outdated";
      readonly platform: ClientPlatform;
      readonly minimum: string;
      readonly storeUrl?: string;
    };

/** Below the platform's minimum is outdated; equal, above, unknown, or unconfigured pass. */
export function evaluateClient(
  client: ClientVersion,
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- ReadonlyMap is already the readonly view of the gate; the rule does not recognise the utility type.
  gate: ReadonlyMap<ClientPlatform, MinimumVersion>,
): ClientVerdict {
  if (client.kind === "unknown") return { kind: "pass" };

  const entry = gate.get(client.platform);

  if (entry === undefined) return { kind: "pass" };

  if (compareVersions(client.version, entry.minimum) >= 0) return { kind: "pass" };

  return entry.storeUrl === undefined
    ? { kind: "outdated", platform: client.platform, minimum: entry.minimum }
    : {
        kind: "outdated",
        platform: client.platform,
        minimum: entry.minimum,
        storeUrl: entry.storeUrl,
      };
}
