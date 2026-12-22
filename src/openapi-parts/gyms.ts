// Gym profiles (#291): REST CRUD and the one active choice.
import { gymDetailProperties, gymDetailSchemas } from "./gym-detail";

const EQUIPMENT = [
  "barbell",
  "dumbbell",
  "kettlebell",
  "cable",
  "machine",
  "bodyweight",
  "band",
  "other",
];

const bearer = [
  {
    bearerAuth: [],
  },
];

function errorResponse(description: string) {
  return {
    description,
    content: {
      "application/json": {
        schema: {
          $ref: "#/components/schemas/Error",
        },
      },
    },
  };
}

function gymResponse(description: string) {
  return {
    description,
    content: {
      "application/json": {
        schema: {
          $ref: "#/components/schemas/Gym",
        },
      },
    },
  };
}

const idParameter = {
  name: "id",
  in: "path",
  required: true,
  schema: {
    type: "string",
  },
};

export const gymSchemas = {
  ...gymDetailSchemas,
  Gym: {
    type: "object",
    required: [
      "id",
      "name",
      "equipment",
      "equipment_detail",
      "weights",
      "exercise_allow",
      "exercise_deny",
      "active",
      "created_at",
    ],
    properties: {
      id: {
        type: "string",
      },
      name: {
        type: "string",
      },
      equipment: {
        type: "array",
        maxItems: 8,
        description:
          "Coarse equipment for older apps, canonical order, no duplicates, derived from equipment_detail. Empty when nothing is saved.",
        items: {
          type: "string",
          enum: EQUIPMENT,
        },
      },
      ...gymDetailProperties,
      active: {
        type: "boolean",
        description:
          "The location the exercise picker and swap suggestions prefer. At most one per user.",
      },
      created_at: {
        type: "string",
        format: "date-time",
      },
    },
  },
  GymCreate: {
    type: "object",
    required: ["name"],
    additionalProperties: false,
    properties: {
      name: {
        type: "string",
        minLength: 1,
        maxLength: 80,
      },
      equipment: {
        type: "array",
        maxItems: 8,
        items: {
          type: "string",
          enum: EQUIPMENT,
        },
      },
      ...gymDetailProperties,
    },
  },
  GymPatch: {
    type: "object",
    additionalProperties: false,
    minProperties: 1,
    properties: {
      name: {
        type: "string",
        minLength: 1,
        maxLength: 80,
      },
      equipment: {
        type: "array",
        maxItems: 8,
        items: {
          type: "string",
          enum: EQUIPMENT,
        },
      },
      ...gymDetailProperties,
    },
  },
};

export const gymPaths = {
  "/api/gyms": {
    get: {
      summary: "The user's gyms, active first",
      security: bearer,
      responses: {
        "200": {
          description: "Gyms",
          content: {
            "application/json": {
              schema: {
                type: "object",
                required: ["gyms"],
                properties: {
                  gyms: {
                    type: "array",
                    items: {
                      $ref: "#/components/schemas/Gym",
                    },
                  },
                },
              },
            },
          },
        },
        "401": errorResponse("Unauthorized"),
      },
    },
    post: {
      summary: "Create a gym; the first one becomes active",
      security: bearer,
      requestBody: {
        required: true,
        content: {
          "application/json": {
            schema: {
              $ref: "#/components/schemas/GymCreate",
            },
          },
        },
      },
      responses: {
        "201": gymResponse("Created"),
        "400": errorResponse("Validation"),
        "401": errorResponse("Unauthorized"),
        "409": errorResponse("A gym with that name already exists"),
      },
    },
  },
  "/api/gyms/{id}": {
    parameters: [idParameter],
    get: {
      summary: "One gym",
      security: bearer,
      responses: {
        "200": gymResponse("Gym"),
        "401": errorResponse("Unauthorized"),
        "404": errorResponse("Missing gym"),
      },
    },
    patch: {
      summary: "Rename a gym or replace its equipment",
      security: bearer,
      requestBody: {
        required: true,
        content: {
          "application/json": {
            schema: {
              $ref: "#/components/schemas/GymPatch",
            },
          },
        },
      },
      responses: {
        "200": gymResponse("Updated"),
        "400": errorResponse("Validation"),
        "401": errorResponse("Unauthorized"),
        "404": errorResponse("Missing gym"),
        "409": errorResponse("A gym with that name already exists"),
      },
    },
    delete: {
      summary: "Delete a gym",
      security: bearer,
      responses: {
        "200": {
          description: "Deleted",
          content: {
            "application/json": {
              schema: {
                $ref: "#/components/schemas/Deleted",
              },
            },
          },
        },
        "401": errorResponse("Unauthorized"),
        "404": errorResponse("Missing gym"),
      },
    },
  },
  "/api/gyms/{id}/active": {
    parameters: [idParameter],
    put: {
      summary: "Make this gym the active one",
      description:
        "Clears the previous active gym in the same batch. Exercise lists with gym=active, swaps, session proposals and progression follow this gym (ADR-038).",
      security: bearer,
      responses: {
        "200": gymResponse("The active gym"),
        "401": errorResponse("Unauthorized"),
        "404": errorResponse("Missing gym"),
      },
    },
  },
  "/api/gyms/active": {
    delete: {
      summary: "Clear the active gym choice",
      description:
        "Idempotently clears the active flag for the current user without deleting any gym profiles. The next newly created gym stays inactive while profiles already exist.",
      security: bearer,
      responses: {
        "204": { description: "No active gym" },
        "401": errorResponse("Unauthorized"),
      },
    },
  },
};
