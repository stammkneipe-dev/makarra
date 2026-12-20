import { expect, it } from "vitest";
import { LOCALES } from "../src/domain/locale";
import type { PlanScope } from "../src/services/ai-schema";
import { parseScope } from "../src/services/ai-schema";
import { scopeLabel, seriesSummary, type SeriesSummaryInput } from "../src/services/ai-card-copy";

const SCOPES: readonly PlanScope[] = ["unit", "week", "permanent"];

it("labels every scope in every supported language", () => {
  for (const scope of SCOPES)
    for (const locale of LOCALES) expect(scopeLabel(scope, locale).trim()).not.toBe("");

  expect(scopeLabel("week", "de")).toBe("Nur diese Woche");
  expect(scopeLabel("permanent", "en")).toBe("Permanent");
  expect(scopeLabel("unit", "ar")).not.toBe(scopeLabel("unit", "uk"));
});

it("reads the spellings a tool argument may use", () => {
  expect(parseScope(" Once ")).toBe("unit");
  expect(parseScope("this_week")).toBe("week");
  expect(parseScope("series")).toBe("permanent");
  expect(parseScope("tomorrow")).toBeUndefined();
});

const preview: SeriesSummaryInput = {
  entries: [
    { action: "move", from_on: "2026-12-23", to_on: "2026-12-22" },
    { action: "keep", from_on: "2026-12-21", to_on: "2026-12-21" },
  ],
  conflicts: [],
  summary: { move: 1, edit: 0, skip: 0, keep: 1, create: 1 },
};

it("leads a series card with its scope, never with the counts", () => {
  const permanent = seriesSummary(preview, undefined, "en");

  expect(permanent.startsWith("Permanent")).toBe(true);
  expect(permanent).toContain("→");
  expect(permanent).toContain("1 moved");

  const week = seriesSummary(preview, "2026-12-21", "de");

  expect(week.startsWith("Nur diese Woche")).toBe(true);
  expect(week).toContain("21. Dez.");
  expect(week).not.toContain("Dauerhaft");
  expect(permanent).not.toContain("Only this week");
});

it("counts conflicts in a series card", () => {
  const withConflict = {
    ...preview,
    conflicts: [{ target_on: "2026-12-22" }],
  };

  expect(seriesSummary(withConflict, undefined, "en")).toContain("1 conflict");
});
