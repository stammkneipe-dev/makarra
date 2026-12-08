import { z } from "zod";
import { muscleVolumeFor } from "../services/muscle-volume";
import type { MuscleSummary } from "../muscle-types";
import type { ToolContext, ToolRegistration, ToolRegistry } from "./tool-kit";
import { READ_ONLY, toolResult } from "./tool-kit";

function topMuscle(
  summary: readonly Readonly<MuscleSummary>[],
): Readonly<MuscleSummary> | undefined {
  let top: Readonly<MuscleSummary> | undefined;

  for (const entry of summary)
    if (top === undefined || entry.current_sets > top.current_sets) top = entry;

  return top;
}

function muscleVolumeTool(registry: ToolRegistry, context: ToolContext): void {
  registry.add({
    name: "get_muscle_volume",
    title: "Muscle volume",
    description:
      "Sets per muscle group and ISO week (Europe/Berlin), ending with the current week. A set " +
      "counts 1 for a primary muscle and 0.5 for a secondary one; tonnage_kg (kg) covers primary " +
      "sets only. summary compares this week with the mean of the earlier trained weeks.",
    annotations: READ_ONLY,
    input: z.strictObject({ weeks: z.number().int().min(1).max(52).default(8) }),
    run: async (input) => {
      const volume = await muscleVolumeFor(
        context.db,
        context.userId,
        context.clock(),
        input.weeks,
      );

      const top = topMuscle(volume.summary);

      const text =
        top === undefined || top.current_sets === 0
          ? "No strength sets this week."
          : top.muscle +
            ": " +
            String(top.current_sets) +
            " sets this week, average " +
            (top.average_sets === null ? "none" : String(top.average_sets)) +
            ".";

      return toolResult(text, { ...volume });
    },
  });
}

export const muscleTools: readonly ToolRegistration[] = [muscleVolumeTool];
