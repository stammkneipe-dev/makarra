// ADR-038: detailed equipment, available weights and exercise rules of a gym.
import { EQUIPMENT_IDS } from "../domain/equipment";

const ids = { type: "array", maxItems: 500, items: { type: "string" } };

export const gymDetailSchemas = {
  EquipmentId: {
    type: "string",
    enum: [...EQUIPMENT_IDS],
    description:
      "Detailed equipment id. Apps own the labels and must skip ids they do not know; new ids are only appended.",
  },
  WeightRange: {
    type: "object",
    required: ["min_kg", "max_kg", "step_kg"],
    additionalProperties: false,
    description: "Loads min_kg, min_kg + step_kg, … up to max_kg. At most 400 steps.",
    properties: {
      min_kg: { type: "number", minimum: 0, maximum: 500 },
      max_kg: { type: "number", minimum: 0, maximum: 500 },
      step_kg: { type: "number", minimum: 0.25, maximum: 100 },
    },
  },
  GymWeights: {
    type: "object",
    required: ["equipment", "ranges"],
    additionalProperties: false,
    description:
      "Available loads for one equipment id; with exercise_id they apply to that exercise only and win over the equipment entry. Barbells use the plate settings instead.",
    properties: {
      equipment: { $ref: "#/components/schemas/EquipmentId" },
      exercise_id: { type: ["string", "null"], default: null },
      ranges: {
        type: "array",
        minItems: 1,
        maxItems: 10,
        items: { $ref: "#/components/schemas/WeightRange" },
      },
    },
  },
};

/** The ADR-038 properties, shared by Gym, GymCreate and GymPatch. */
export const gymDetailProperties = {
  equipment_detail: {
    type: "array",
    maxItems: 100,
    description:
      "Detailed equipment in canonical order, no duplicates. Given on a write, it replaces equipment, which is then derived from it.",
    items: { $ref: "#/components/schemas/EquipmentId" },
  },
  weights: {
    type: "array",
    maxItems: 100,
    description: "One entry per equipment and exercise_id.",
    items: { $ref: "#/components/schemas/GymWeights" },
  },
  exercise_allow: {
    ...ids,
    description: "Exercise ids shown at this gym even without their equipment.",
  },
  exercise_deny: {
    ...ids,
    description:
      "Exercise ids hidden at this gym in lists with gym=active, swaps and session proposals. Never also in exercise_allow.",
  },
};
