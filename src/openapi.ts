// The OpenAPI 3.1 contract, split into parts under 300 lines each. `pnpm openapi` writes openapi.json;
// test/openapi.spec.ts checks both the committed file and parity with every Hono route.
import { codePaths, codeSchemas } from "./openapi-parts/codes";
import { entitlementPaths, entitlementSchemas } from "./openapi-parts/entitlement";
import {
  exerciseSettingsPaths,
  exerciseSettingsSchemas,
  gymPaths,
  gymSchemas,
} from "./openapi-parts/exercise-settings";
import {
  endurancePlanPaths,
  endurancePlanSchemas,
  meta,
  planEditingPaths,
  planEditingSchemas,
} from "./openapi-parts/plan-editing";
import { pathsa } from "./openapi-parts/paths-a";
import { pathsb } from "./openapi-parts/paths-b";
import { programPaths, programSchemas } from "./openapi-parts/programs";
import { pathsShares } from "./openapi-parts/paths-shares";
import { schemas } from "./openapi-parts/schemas";
import { shareSchemas } from "./openapi-parts/schemas-shares";

export const openApiDocument = {
  openapi: meta.openapi,
  info: meta.info,
  security: meta.security,
  components: {
    securitySchemes: meta.securitySchemes,
    schemas: {
      ...schemas,
      ...programSchemas,
      ...shareSchemas,
      ...exerciseSettingsSchemas,
      ...gymSchemas,
      ...entitlementSchemas,
      ...codeSchemas,
      ...planEditingSchemas,
      ...endurancePlanSchemas,
    },
  },
  paths: {
    ...pathsa,
    ...pathsb,
    ...programPaths,
    ...pathsShares,
    ...exerciseSettingsPaths,
    ...gymPaths,
    ...entitlementPaths,
    ...codePaths,
    ...planEditingPaths,
    ...endurancePlanPaths,
  },
};

export function openApiJson(): string {
  return JSON.stringify(openApiDocument, null, 2) + "\n";
}
