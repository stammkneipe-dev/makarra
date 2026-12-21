import { z } from "zod";
import { LIMITED_JOINTS, knownJoints } from "./domain/joints";
import type { LimitedJoint } from "./joint-types";

/** A profile's marked joints: at most one entry per known joint. */
export const limitedJointsSchema = z
  .array(z.enum(LIMITED_JOINTS))
  .max(LIMITED_JOINTS.length)
  .readonly();

const columnSchema = z.array(z.string());

/** profiles.limited_joints as JSON. A broken value reads as no limitations; unknown ids drop out. */
export function jointsFromColumn(column: string): readonly LimitedJoint[] {
  try {
    const parsed = columnSchema.safeParse(JSON.parse(column));

    return parsed.success ? knownJoints(parsed.data) : [];
  } catch {
    return [];
  }
}
