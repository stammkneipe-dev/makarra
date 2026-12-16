import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";

const LOCALE_BYPASS = /locale:\s*Locale\s*=|,\s*["'](?:en|de|es|pt|ar)["']\s*\)/u;

const REQUEST_LOCALE_OWNERS = [
  "src/domain/locale.ts",
  "src/routes/export-page.ts",
  "src/routes/training-support.ts",
  "src/scheduled.ts",
  "src/worker.ts",
];

type SourceFile = { readonly file: string; readonly source: string };

function lineHits(sources: readonly SourceFile[], pattern: Readonly<RegExp>): string[] {
  const hits: string[] = [];

  for (const { file, source } of sources)
    for (const [index, line] of source.split("\n").entries())
      if (pattern.test(line)) hits.push(file + ":" + String(index + 1));

  return hits;
}

function filesMatching(sources: readonly SourceFile[], pattern: Readonly<RegExp>): string[] {
  const hits: string[] = [];

  for (const { file, source } of sources) if (pattern.test(source)) hits.push(file);

  return hits.toSorted();
}

describe("request locale is required", () => {
  it("does not default a locale or pass a language literal", () => {
    expect(
      lineHits(env.TEST_SERVER_SOURCES, LOCALE_BYPASS),
      'Pass the request locale: c.get(\'locale\') behind requireUser, ToolContext.locale in a tool, or requestLocale() where no user middleware ran. Do not default a Locale parameter and do not pass a language literal ("en", "de", "es", "pt", "uk", "ar").',
    ).toEqual([]);
  });

  it("calls requestLocale only at the edges that resolve a request", () => {
    expect(
      filesMatching(env.TEST_SERVER_SOURCES, /\brequestLocale\s*\(/u),
      "Call requestLocale() only in domain/locale.ts, requireUser, the export page, the MCP handler, and the cron. Everywhere else, pass that locale through.",
    ).toEqual(REQUEST_LOCALE_OWNERS);
  });

  it("shrunk: flags the German locale default committed in 2ebabb67", () => {
    expect(
      lineHits(env.TEST_LOCALE_HISTORY, LOCALE_BYPASS),
      'Pass the request locale: c.get(\'locale\') behind requireUser, ToolContext.locale in a tool, or requestLocale() where no user middleware ran. Do not default a Locale parameter and do not pass a language literal ("en", "de", "es", "pt", "uk", "ar").',
    ).toEqual([
      "src/db/programs.ts:127",
      "src/db/programs.ts:137",
      "src/db/programs.ts:145",
      "src/db/programs.ts:157",
    ]);
  });
});
