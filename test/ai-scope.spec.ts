import { expect, it } from "vitest";
import { LOCALES } from "../src/domain/locale";
import { PLAN_SCOPES, parseScope, scopeLabel } from "../src/services/ai-card-copy";

it("labels every scope in every supported language", () => {
  for (const scope of PLAN_SCOPES)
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
