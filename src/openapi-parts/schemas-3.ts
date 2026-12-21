export const schemas3 = {
  ApiTokenInfo: {
    type: "object",
    required: ["id", "name", "created_at", "last_used_at", "revoked_at"],
    properties: {
      id: {
        type: "string",
      },
      name: {
        type: "string",
      },
      created_at: {
        type: "string",
        format: "date-time",
      },
      last_used_at: {
        type: ["string", "null"],
        format: "date-time",
      },
      revoked_at: {
        type: ["string", "null"],
        format: "date-time",
      },
      kind: {
        type: "string",
        enum: ["talos", "legacy"],
        description:
          "talos: an stk_ key in Ory Talos, id is its key id, valid one year. legacy: an ft_ token in D1, id is its hash, no expiry.",
      },
      expires_at: {
        type: ["string", "null"],
        format: "date-time",
        description: "When a talos key stops working. Null for legacy tokens.",
      },
    },
  },
  ApiTokenCreated: {
    allOf: [
      {
        $ref: "#/components/schemas/ApiTokenInfo",
      },
      {
        type: "object",
        required: ["token"],
        properties: {
          token: {
            type: "string",
            description: "The token value, shown exactly once.",
          },
        },
      },
    ],
  },
  AuthConfig: {
    type: "object",
    required: ["providers"],
    properties: {
      providers: {
        type: "array",
        items: {
          type: "object",
          required: ["id", "display_name"],
          properties: {
            id: {
              type: "string",
            },
            display_name: {
              type: "string",
            },
          },
        },
      },
    },
  },
  Export: {
    type: "object",
    description:
      "One JSON document with everything the user owns: user, profile, identities, custom exercises, all training sessions with entries and sets, all bodyweight rows, all training plans, and all templates and routines.",
    required: ["user"],
    properties: {
      user: {
        $ref: "#/components/schemas/User",
      },
      profile: {
        $ref: "#/components/schemas/Profile",
      },
      identities: {
        type: "array",
        items: {
          type: "object",
          required: ["issuer", "subject"],
          properties: {
            issuer: {
              type: "string",
            },
            subject: {
              type: "string",
            },
            email: {
              type: ["string", "null"],
            },
          },
        },
      },
      exercises: {
        type: "array",
        items: {
          $ref: "#/components/schemas/Exercise",
        },
      },
      sessions: {
        type: "array",
        items: {
          $ref: "#/components/schemas/Session",
        },
      },
      bodyweight: {
        type: "array",
        items: {
          $ref: "#/components/schemas/Bodyweight",
        },
      },
      measurements: {
        type: "array",
        items: {
          $ref: "#/components/schemas/Measurement",
        },
      },
      progress_photos: {
        type: "array",
        description: "Metadata only; the image bytes stay in the private bucket.",
        items: {
          $ref: "#/components/schemas/ProgressPhoto",
        },
      },
      plans: {
        type: "array",
        items: {
          $ref: "#/components/schemas/Plan",
        },
      },
      endurance_plans: {
        type: "array",
        description: "Private endurance drafts, recipe parsed; summaries stay computed.",
        items: {
          $ref: "#/components/schemas/EndurancePlan",
        },
      },
      templates: {
        type: "array",
        items: {
          $ref: "#/components/schemas/Template",
        },
      },
      programs: {
        type: "array",
        description: "The user's own programs; built-in ones are not exported.",
        items: {
          $ref: "#/components/schemas/Program",
        },
      },
      trainer_templates: {
        type: "array",
        description: "Private trainer templates, without invitation codes.",
        items: {
          type: "object",
          properties: {
            id: { type: "string" },
            definition: { type: "object" },
            updated_at: { type: "string" },
          },
        },
      },
      program_runs: {
        type: "array",
        items: {
          $ref: "#/components/schemas/ProgramRun",
        },
      },
      exercise_settings: {
        type: "array",
        description: "Machine settings per exercise; exercises without any are left out.",
        items: { $ref: "#/components/schemas/ExerciseSettings" },
      },
    },
  },
  PersonalBest: {
    type: "object",
    required: ["exercise_id", "best_weight", "best_reps", "best_epley", "best_duration"],
    properties: {
      exercise_id: {
        type: "string",
      },
      best_weight: {
        oneOf: [
          {
            $ref: "#/components/schemas/SetSnapshot",
          },
          {
            type: "null",
          },
        ],
      },
      best_reps: {
        oneOf: [
          {
            $ref: "#/components/schemas/SetSnapshot",
          },
          {
            type: "null",
          },
        ],
      },
      best_epley: {
        oneOf: [
          {
            allOf: [
              {
                $ref: "#/components/schemas/SetSnapshot",
              },
              {
                type: "object",
                required: ["epley_1rm"],
                properties: {
                  epley_1rm: {
                    type: "number",
                  },
                },
              },
            ],
          },
          {
            type: "null",
          },
        ],
      },
      best_duration: {
        description: "Longest time set (seconds held), heavier on a tie. Null on a rep exercise.",
        oneOf: [
          {
            $ref: "#/components/schemas/SetSnapshot",
          },
          {
            type: "null",
          },
        ],
      },
    },
  },
};
