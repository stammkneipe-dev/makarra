// The OpenAPI 3.1 contract, split into parts under 300 lines each. `pnpm openapi` writes openapi.json
// from it, and a test fails when the committed file drifts. Change routes and these parts together.
import { codePaths, codeSchemas } from "./openapi-parts/codes";
import { entitlementPaths, entitlementSchemas } from "./openapi-parts/entitlement";
import { exerciseSettingsPaths, exerciseSettingsSchemas } from "./openapi-parts/exercise-settings";
import { meta } from "./openapi-parts/meta";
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
      ...entitlementSchemas,
      ...codeSchemas,
    },
  },
  paths: {
    ...pathsa,
    ...pathsb,
    ...programPaths,
    ...pathsShares,
    ...exerciseSettingsPaths,
    ...entitlementPaths,
    ...codePaths,
  },
};

export function openApiJson(): string {
  return JSON.stringify(openApiDocument, null, 2) + "\n";
}
