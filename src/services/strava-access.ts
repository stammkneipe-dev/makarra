import { findStravaConnection } from "../db/strava";
import type { Locale } from "../domain/locale";
import { stravaIntegration } from "../strava-config";
import type { StravaEnv } from "../strava-config";
import type { StravaExportCreate } from "../strava-schemas";
import {
  createStravaExport,
  type StravaConnectionView,
  type StravaExportOutcome,
} from "./strava-export";
import { createHubExport } from "./strava-export-hub";
import { disconnectStravaHub, hubStart, hubSubject, hubStatus } from "./strava-hub";
import type { HubStartResult, StravaHubDeps } from "./strava-hub";
import { disconnectStrava } from "./strava-tokens";
import type { StravaDeps } from "./strava-tokens";

export type { StravaConnectionView } from "./strava-export";

export const STRAVA_DISABLED_VIEW: StravaConnectionView = {
  enabled: false,
  connected: false,
  connected_at: null,
  scope: null,
};

export type StravaFeature =
  | { readonly kind: "off" }
  | { readonly kind: "legacy"; readonly deps: StravaDeps }
  | { readonly kind: "hub"; readonly deps: StravaHubDeps; readonly subject: string };

type StravaFeatureEnv = Readonly<{ DB: Readonly<D1Database> } & StravaEnv>;

/** True when the deployment has no usable Strava mode (off or invalid partial config). */
export function stravaIntegrationOff(env: StravaEnv): boolean {
  return stravaIntegration(env).kind === "off";
}

/**
 * Resolves the deployment mode and, in hub mode, the trusted Ory subject of this user.
 * A missing Ory link disables the integration for that user; no direct-provider fallback exists.
 */
export async function stravaFeatureFor(
  env: StravaFeatureEnv,
  userId: string,
  now: () => number = Date.now,
): Promise<StravaFeature> {
  const integration = stravaIntegration(env);

  if (integration.kind === "off") return { kind: "off" };

  if (integration.kind === "legacy")
    return { kind: "legacy", deps: { db: env.DB, config: integration.config, fetch, now } };

  const deps: StravaHubDeps = { db: env.DB, config: integration.config, fetch, now };
  const subject = await hubSubject(deps, userId);

  return subject === undefined ? { kind: "off" } : { kind: "hub", deps, subject };
}

/** Legacy connection state from D1, shaped like the shared API view. */
export async function legacyStravaConnectionView(
  db: Readonly<D1Database>,
  userId: string,
  enabled: boolean,
): Promise<StravaConnectionView> {
  const connection = enabled ? await findStravaConnection(db, userId) : undefined;

  return {
    enabled,
    connected: connection !== undefined,
    connected_at: connection?.connected_at ?? null,
    scope: connection?.scope ?? null,
  };
}

/** Hub state from /v1/status; an unreachable hub fails closed as disabled. */
export async function stravaConnectionViewForFeature(
  feature: Readonly<StravaFeature>,
  userId: string,
): Promise<StravaConnectionView> {
  if (feature.kind === "off") return STRAVA_DISABLED_VIEW;

  if (feature.kind === "legacy") return legacyStravaConnectionView(feature.deps.db, userId, true);

  const status = await hubStatus(feature.deps, feature.subject);

  if (status.kind === "connected")
    return { enabled: true, connected: true, connected_at: null, scope: null };

  if (status.kind === "disconnected" || status.kind === "reconnect")
    return { enabled: true, connected: false, connected_at: null, scope: null };

  return STRAVA_DISABLED_VIEW;
}

/** Feature gate plus view in one call, for pages and the overview. */
export async function stravaConnectionFor(
  env: StravaFeatureEnv,
  userId: string,
  now: () => number = Date.now,
): Promise<Readonly<{ feature: StravaFeature; view: StravaConnectionView }>> {
  const feature = await stravaFeatureFor(env, userId, now);

  return { feature, view: await stravaConnectionViewForFeature(feature, userId) };
}

/** Dispatch one export send for the resolved deployment mode. */
export function createStravaExportForFeature(
  feature: Readonly<StravaFeature>,
  userId: string,
  locale: Locale,
  request: Readonly<StravaExportCreate>,
): Promise<StravaExportOutcome> {
  if (feature.kind === "off") return Promise.resolve({ kind: "not_found" });

  if (feature.kind === "legacy") return createStravaExport(feature.deps, userId, locale, request);

  return createHubExport(feature.deps, feature.subject, userId, locale, request);
}

/** Starts the hub authorization for a resolved hub feature; anything else cannot start. */
export function startStravaHubForFeature(
  feature: Readonly<StravaFeature>,
  native: boolean,
): Promise<HubStartResult> {
  return feature.kind === "hub"
    ? hubStart(feature.deps, feature.subject, native)
    : Promise.resolve({ kind: "error", reason: "unavailable" });
}

/** Clears a hub grant or revokes a legacy connection for the resolved feature. */
export function disconnectStravaForFeature(
  feature: Readonly<StravaFeature>,
  userId: string,
): Promise<boolean> {
  if (feature.kind === "off") return Promise.resolve(false);

  if (feature.kind === "hub") return disconnectStravaHub(feature.deps, feature.subject, userId);

  return disconnectStrava(feature.deps, userId);
}
