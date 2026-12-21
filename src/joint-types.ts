// Joint and body-area shapes for physical limitations (issue #438).

/** A joint or body area a user can mark as limited in the profile. */
export type LimitedJoint =
  | "knee"
  | "shoulder"
  | "lower_back"
  | "hip"
  | "ankle"
  | "wrist"
  | "elbow"
  | "neck";

/** How an exercise loads a joint. High counts against a limitation; low is a reviewed gentler option. */
export type JointLoadLevel = "high" | "low";

export type ExerciseJointLoad = { readonly joint: LimitedJoint; readonly load: JointLoadLevel };
