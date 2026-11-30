// Writes openapi.json from src/openapi.ts. Run with: pnpm openapi
import { writeFileSync } from "node:fs";

import { openApiJson } from "../src/openapi.ts";

writeFileSync(new URL("../openapi.json", import.meta.url), openApiJson());
