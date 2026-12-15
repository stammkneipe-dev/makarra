import type { D1Migration } from "cloudflare:test";

declare global {
  namespace Cloudflare {
    interface Env {
      TEST_MIGRATIONS: D1Migration[];
      TEST_OPENAPI_JSON: string;
      TEST_PLATES_VECTORS: string;
      TEST_CALCULATOR_VECTORS: string;
      TEST_ROUTE_SOURCES: readonly { readonly file: string; readonly source: string }[];
      TEST_SERVER_SOURCES: readonly { readonly file: string; readonly source: string }[];
      TEST_LOCALE_HISTORY: readonly { readonly file: string; readonly source: string }[];
      TEST_COACH_DOC: string;
      TEST_IOS_SWIFT_SOURCES: readonly { readonly path: string; readonly source: string }[];
      TEST_IOS_CAPABILITY_SOURCES: readonly { readonly file: string; readonly source: string }[];
      TEST_KOTLIN_SOURCES: readonly { readonly file: string; readonly source: string }[];
      TEST_KOTLIN_BANG_HISTORY: readonly { readonly file: string; readonly source: string }[];
      TEST_KOTLIN_MAIN_SOURCES: readonly { readonly file: string; readonly source: string }[];
      TEST_WEEK_DISPLAY_HISTORY: readonly { readonly file: string; readonly source: string }[];
    }
  }
}
