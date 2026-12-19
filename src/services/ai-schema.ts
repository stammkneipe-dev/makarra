import { z } from "zod";
import { weekdaysSchema } from "../template-schemas";

const id = z.string().min(1).max(100);

const action = z.discriminatedUnion("kind", [
  z.strictObject({ kind: z.literal("start"), id, weekdays: weekdaysSchema }),
  z.strictObject({ kind: z.literal("ready"), id, date: z.iso.date() }),
  z.strictObject({ kind: z.literal("note"), id, text: z.string().trim().min(1).max(400) }),
  z.strictObject({ kind: z.literal("delete"), id }),
  z.strictObject({ kind: z.literal("end") }),
  z.strictObject({ kind: z.literal("days"), weekdays: weekdaysSchema }),
  z.strictObject({ kind: z.literal("progression"), enabled: z.boolean() }),
  z.strictObject({ kind: z.literal("swap"), id, replacement: id }),
  z.strictObject({
    kind: z.literal("targets"),
    id,
    sets: z.int().min(1).max(10),
    reps: z.int().min(1).max(50),
  }),
]);

export const writeRequest = z.strictObject({ action });

export type Action = Readonly<z.infer<typeof action>>;

export const stored = z.object({ action, run: id.nullable(), summary: z.string() });
