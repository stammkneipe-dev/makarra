// Reviewed joint loads for the limitation filter (issue #438).
//
// Only entries listed here carry a load. An exercise without an entry is NOT COVERED: it is never
// excluded and never offered as a gentler alternative, so a missing entry can only be too cautious.
//
// Review basis (2026-12-21): catalog exercise ids whose name is a deep squat, a lunge or a jump
// family movement are "high" for the knee; hip-dominant bridges and the dead bug are "low". No
// other joint has a reviewed load yet. Everything else in the catalog, including step-ups, leg
// press, leg extension and wall sits, is not covered.

import type { ExerciseJointLoad, JointLoadLevel, LimitedJoint } from "../joint-types";

type ReviewedLoad = readonly [joint: LimitedJoint, load: JointLoadLevel, ids: readonly string[]];

const REVIEWED: readonly ReviewedLoad[] = [
  [
    "knee",
    "high",
    [
      "alternate-leg-diagonal-bound",
      "barbell-full-squat",
      "barbell-hack-squat",
      "barbell-lunge",
      "barbell-side-split-squat",
      "barbell-squat",
      "barbell-squat-to-a-bench",
      "barbell-walking-lunge",
      "bench-jump",
      "bodyweight-squat",
      "bodyweight-walking-lunge",
      "box-jump-multiple-response",
      "box-squat",
      "box-squat-with-bands",
      "box-squat-with-chains",
      "chair-squat",
      "depth-jump-leap",
      "dumbbell-lunges",
      "dumbbell-rear-lunge",
      "dumbbell-seated-box-jump",
      "dumbbell-squat",
      "dumbbell-squat-to-a-bench",
      "elevated-back-lunge",
      "frankenstein-squat",
      "freehand-jump-squat",
      "front-barbell-squat",
      "front-barbell-squat-to-a-bench",
      "front-box-jump",
      "front-cone-hops-or-hurdle-hops",
      "front-squat-clean-grip",
      "front-squats-with-two-kettlebells",
      "goblet-squat",
      "hack-squat",
      "hurdle-hops",
      "incline-push-up-depth-jump",
      "jefferson-squats",
      "jerk-dip-squat",
      "jump-rope",
      "kettlebell-pistol-squat",
      "kettlebell-turkish-get-up-lunge-style",
      "kettlebell-turkish-get-up-squat-style",
      "knee-tuck-jump",
      "kneeling-jump-squat",
      "kneeling-squat",
      "lateral-bound",
      "lateral-box-jump",
      "lateral-cone-hops",
      "linear-depth-jump",
      "lunge-pass-through",
      "lunge-sprint",
      "lying-machine-squat",
      "narrow-stance-hack-squats",
      "narrow-stance-squats",
      "olympic-squat",
      "one-arm-overhead-kettlebell-squats",
      "one-leg-barbell-squat",
      "overhead-squat",
      "plie-dumbbell-squat",
      "quick-leap",
      "reverse-band-box-squat",
      "reverse-band-power-squat",
      "rocket-jump",
      "scissors-jump",
      "side-hop-sprint",
      "side-standing-long-jump",
      "single-leg-high-box-squat",
      "single-leg-hop-progression",
      "single-leg-lateral-hop",
      "single-leg-stride-jump",
      "smith-machine-pistol-squat",
      "smith-machine-squat",
      "smith-single-leg-split-squat",
      "speed-box-squat",
      "speed-squats",
      "split-jump",
      "split-squat-with-dumbbells",
      "squat-jerk",
      "squat-with-bands",
      "squat-with-chains",
      "squat-with-plate-movers",
      "squats-with-bands",
    ],
  ],
  [
    "knee",
    "low",
    [
      "barbell-glute-bridge",
      "barbell-hip-thrust",
      "butt-lift-bridge",
      "dead-bug",
      "single-leg-glute-bridge",
    ],
  ],
];

function loadOf(joint: LimitedJoint, exerciseId: string): JointLoadLevel | undefined {
  for (const [reviewedJoint, load, ids] of REVIEWED)
    if (reviewedJoint === joint && ids.includes(exerciseId)) return load;

  return undefined;
}

/** The reviewed loads of one exercise; empty when it is not covered. */
export function jointLoadsOf(exerciseId: string): readonly ExerciseJointLoad[] {
  const loads: ExerciseJointLoad[] = [];

  for (const [joint, load, ids] of REVIEWED)
    if (ids.includes(exerciseId)) loads.push({ joint, load });

  return loads;
}

/** True when a marked joint has a reviewed high load for this exercise. */
export function isExcludedFor(limited: readonly LimitedJoint[], exerciseId: string): boolean {
  return limited.some((joint) => loadOf(joint, exerciseId) === "high");
}

/** True when every marked joint has a reviewed low load; the exercise is a known gentler option. */
export function isReviewedGentleFor(limited: readonly LimitedJoint[], exerciseId: string): boolean {
  return limited.length > 0 && limited.every((joint) => loadOf(joint, exerciseId) === "low");
}
