import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";

const RUN_BLOCKING = /\brunBlocking\b/u;

const OUTBOX_LISTENER =
  "android/app/src/play/kotlin/dev/stammkneipe/makarra/wear/WatchOutboxListenerService.kt";

const SIDE_LISTENERS =
  "android/app/src/play/kotlin/dev/stammkneipe/makarra/wear/WatchSideListenerServices.kt";

type SourceFile = { readonly file: string; readonly source: string };

/** Production Kotlin: every source set except the test ones (unit and instrumented). */
function production(sources: readonly SourceFile[]): SourceFile[] {
  return sources.filter(
    ({ file }) => !file.includes("/src/test/") && !file.includes("/src/androidTest/"),
  );
}

/** Code before an end-of-line comment. A `//` or block-comment line is not a use. */
function codeOf(line: string): string {
  const marker = line.indexOf("//");
  const code = marker === -1 ? line : line.slice(0, marker);
  const trimmed = code.trim();

  if (trimmed.startsWith("*") || trimmed.startsWith("/*")) return "";

  return code;
}

/** One entry per runBlocking call, so a fourth call in an allowed file still fails. */
function runBlockingHits(sources: readonly SourceFile[]): string[] {
  const hits: string[] = [];

  for (const { file, source } of sources)
    for (const line of source.split("\n")) {
      const code = codeOf(line).trim();

      if (code.startsWith("import ")) continue;

      if (RUN_BLOCKING.test(code)) hits.push(file);
    }

  return hits.toSorted();
}

describe("Kotlin runBlocking is allowed only in the watch listener receive paths", () => {
  it("does not block anywhere else in production", () => {
    expect(
      runBlockingHits(production(env.TEST_KOTLIN_SOURCES)),
      "Do not use runBlocking in production code. A WearableListenerService may block on its own thread because onDataChanged is not a coroutine and the work must finish before the process may die; everything else uses a suspend function or a scope. docs/android/PLAN.md section 12.",
    ).toEqual([OUTBOX_LISTENER, SIDE_LISTENERS, SIDE_LISTENERS]);
  });

  it("flags a runBlocking outside the listeners, and ignores a comment about one", () => {
    const viewModel = "android/app/src/main/kotlin/dev/stammkneipe/makarra/ui/ExampleViewModel.kt";
    const commented = "android/wear/src/main/kotlin/dev/stammkneipe/makarra/wear/Example.kt";

    expect(
      runBlockingHits([
        { file: viewModel, source: "fun load() = runBlocking { repo.load() }" },
        { file: commented, source: "// runBlocking would be wrong here\nfun f() = Unit" },
      ]),
    ).toEqual([viewModel]);
  });
});
