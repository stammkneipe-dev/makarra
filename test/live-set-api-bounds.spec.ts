import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";

const LIVE_VM =
  "android/app/src/main/kotlin/dev/stammkneipe/makarra/ui/training/LiveWorkoutViewModel.kt";

const SET_ENTRY =
  "android/core/model/src/main/kotlin/dev/stammkneipe/makarra/model/SetEntryInput.kt";

type SourceFile = { readonly file: string; readonly source: string };

function sourceOf(sources: readonly SourceFile[], file: string): string {
  for (const entry of sources) if (entry.file === file) return entry.source;

  return "";
}

function schemaMax(source: string, name: string): string | undefined {
  const pattern =
    name + String.raw`\s*=\s*z\.number\(\)(?:\.int\(\))?\.min\([^)]+\)\.max\((\d+(?:\.\d+)?)\)`;

  const match = new RegExp(pattern, "u").exec(source);

  return match?.[1];
}

describe("live set edits stay inside the API bounds", () => {
  it("keeps SetEntryInput maxima equal to repsSchema and liftSchema", () => {
    const schemas = sourceOf(env.TEST_SERVER_SOURCES, "src/set-schemas.ts");
    const entry = sourceOf(env.TEST_KOTLIN_SOURCES, SET_ENTRY);
    const reps = schemaMax(schemas, "repsSchema");
    const weight = schemaMax(schemas, "liftSchema");

    expect(reps, "src/set-schemas.ts must declare repsSchema max").toBe("100");
    expect(weight, "src/set-schemas.ts must declare liftSchema max").toBe("500");
    expect(entry).toContain("const val MAX_REPS = " + reps);
    expect(entry).toContain("const val MAX_WEIGHT_KG = " + weight + ".0");
  });

  it("rejects a live edit above SetEntryInput.MAX_REPS", () => {
    expect(
      sourceOf(env.TEST_KOTLIN_SOURCES, LIVE_VM).includes("SetEntryInput.MAX_REPS"),
      "LiveWorkoutViewModel.edit must refuse reps above SetEntryInput.MAX_REPS. The keyboard already uses that bound; the +/- stepper used to write 101 reps until the Worker rejected the finished session. iOS clamps with SetLimits.",
    ).toBe(true);
  });

  it("rejects a live edit above SetEntryInput.MAX_WEIGHT_KG", () => {
    expect(
      sourceOf(env.TEST_KOTLIN_SOURCES, LIVE_VM).includes("SetEntryInput.MAX_WEIGHT_KG"),
      "LiveWorkoutViewModel.edit must refuse weight above SetEntryInput.MAX_WEIGHT_KG. The keyboard already uses that bound; the +/- stepper used to write 501 kg until the Worker rejected the finished session. iOS clamps with SetLimits.",
    ).toBe(true);
  });

  it("shrunk: flags LiveWorkoutViewModel.edit before this change", () => {
    const historical =
      "fun edit(...) {\n        if (reps < 1 || (weightKg != null && weightKg < 0.0)) return\n";

    expect(historical.includes("SetEntryInput.MAX_REPS")).toBe(false);
    expect(historical.includes("SetEntryInput.MAX_WEIGHT_KG")).toBe(false);
  });
});
