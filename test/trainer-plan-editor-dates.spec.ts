import { describe, expect, it } from "vitest";

import { berlinToday, isoWeekStart } from "../src/domain/dates";

import { planDay, planDefinition, planMonday } from "./trainer-plan-editor-flow";

describe("trainer plan editor dates stay relative to Berlin today", () => {
  it("keeps create, move, and stale days in next week and never in the past", () => {
    const today = berlinToday(Date.now());
    const monday = planMonday();

    expect(
      monday >= today,
      "Derive trainer editor planned_on from planDay(), which starts at next ISO Monday. Frozen days such as 2026-12-22 expired on 2026-12-28 and made the editor return 400.",
    ).toBe(true);
    expect(isoWeekStart(planDay(0))).toBe(monday);
    expect(isoWeekStart(planDay(4))).toBe(monday);
    expect(
      planDefinition().planned_on,
      "planDefinition must use planDay(0), not a frozen calendar day.",
    ).toBe(monday);
    expect(planDay(0) >= today).toBe(true);
    expect(planDay(4) >= today).toBe(true);
  });
});
