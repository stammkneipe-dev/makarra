import { exerciseTools } from "./exercise-tools";
import { muscleTools } from "./muscle-tools";
import { planEditTools } from "./plan-edit-tools";
import { planningTools } from "./schedule-tools";
import { programTools } from "./program-tools";
import { readTools } from "./read-tools";
import { statsTools } from "./stats-tools";
import { templateTools } from "./template-tools";
import type { ToolRegistration } from "./tool-kit";
import { writeTools } from "./write-tools";

/** Every tool of the MCP server, in registration order; the in-app coach uses the same list. */
export const allTools: readonly ToolRegistration[] = [
  ...readTools,
  ...statsTools,
  ...muscleTools,
  ...planningTools,
  ...planEditTools,
  ...templateTools,
  ...programTools,
  ...writeTools,
  ...exerciseTools,
];
