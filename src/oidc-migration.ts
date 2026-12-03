import { z } from "zod";
import type { OidcVars } from "./oidc";
import { parseOidcProviders, ProviderIdSchema, safeOidcUrl } from "./oidc";

// Settings of the move from Cloudflare Access to Ory (ADR-015). Both go once the move is done:
// the takeover var with its code, the alias never, because installed app builds start "access".

/**
 * The issuer whose accounts a first login of another issuer may take over by verified email.
 * Unset or empty switches the takeover off, and ADR-002 holds: email never links.
 */
export function legacyLinkIssuer(vars: OidcVars): string | undefined {
  const value = vars["OIDC_LEGACY_LINK_ISSUER"];

  if (value === undefined || value === "") return undefined;

  return z.string().refine(safeOidcUrl).parse(value);
}

const ProviderAliasesSchema = z.array(z.tuple([ProviderIdSchema, ProviderIdSchema]));

/**
 * Where the start path of a removed provider points, from OIDC_PROVIDER_ALIASES="access=ory". An
 * alias applies only while its source is not configured and its target is.
 */
export function providerAlias(vars: OidcVars, providerId: string): string | undefined {
  const raw = vars["OIDC_PROVIDER_ALIASES"] ?? "";

  if (raw === "") return undefined;

  const aliases = new Map(
    ProviderAliasesSchema.parse(raw.split(",").map((pair) => pair.trim().split("="))),
  );

  const configured = new Set(parseOidcProviders(vars).map((provider) => provider.id));
  const target = aliases.get(providerId);

  if (configured.has(providerId) || target === undefined || !configured.has(target))
    return undefined;

  return target;
}
