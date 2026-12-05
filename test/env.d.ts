import type { D1Migration } from "cloudflare:test";

declare global {
  namespace Cloudflare {
    interface Env {
      TEST_MIGRATIONS: D1Migration[];
      TEST_OPENAPI_JSON: string;
      TEST_ROUTE_SOURCES: readonly { readonly file: string; readonly source: string }[];
<<<<<<< HEAD
=======
      TEST_COACH_DOC: string;
      TEST_IOS_SWIFT_SOURCES: readonly { readonly path: string; readonly source: string }[];
>>>>>>> 34e0a38 (fix(ios): route Exercise.displayName and detail subtitle through ExerciseName)
    }
  }
}
