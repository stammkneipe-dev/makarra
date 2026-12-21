import type { LimitedJoint } from "../joint-types";

/** The joints a profile can mark, in display order (issue #438). */
export const LIMITED_JOINTS = [
  "knee",
  "shoulder",
  "lower_back",
  "hip",
  "ankle",
  "wrist",
  "elbow",
  "neck",
] as const satisfies readonly LimitedJoint[];

export function isLimitedJoint(value: string): value is LimitedJoint {
  return LIMITED_JOINTS.some((joint) => joint === value);
}

/** Known ids of a stored or requested list, in display order; unknown ones drop out. */
export function knownJoints(values: readonly string[]): LimitedJoint[] {
  const known = new Set(values.filter((value) => isLimitedJoint(value)));

  return LIMITED_JOINTS.filter((joint) => known.has(joint));
}
