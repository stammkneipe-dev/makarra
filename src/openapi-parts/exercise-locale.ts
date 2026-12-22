// The language parts of the exercise contract (ADR-019, issue #52).

export const exerciseDisplayRequired = ["display_name", "display_instructions"];

export const exerciseDisplayProperties = {
  display_name: {
    type: "string",
    description:
      "The name in the language of the request (locale query, else Accept-Language: en, de, es, pt, uk, ar). Falls back to name. Own exercises always show their own name.",
  },
  display_instructions: {
    type: "array",
    items: { type: "string" },
    description:
      "The steps in the language of the request, else the English ones. Empty for own exercises.",
  },
  equipment_free: {
    type: "boolean",
    description:
      "Server-derived and additive: true only for an explicit bodyweight strength exercise with no gear needs. False for null or unknown equipment, cardio and bike, and bodyweight exercises that need equipment such as a pull-up bar, bench or dip bars. Missing in old responses means false.",
  },
};

/** exercise_display_name of entries in sessions, plans, templates, programs, runs and stats. */
export const exerciseDisplayNameProperty = {
  exercise_display_name: {
    type: "string",
    description:
      "The exercise's name in the language of the request (Accept-Language: en, de, es, pt, uk, ar; locale query on program reads). Same fallback as display_name of the exercise; prefer it over exercise_name_de.",
  },
};

/** exercise_equipment of session and plan entries (ADR-029): barbell drives plate hints in the apps. */
export const exerciseEquipmentProperty = {
  exercise_equipment: {
    type: ["string", "null"],
    enum: [
      "barbell",
      "dumbbell",
      "kettlebell",
      "cable",
      "machine",
      "bodyweight",
      "band",
      "other",
      null,
    ],
    description:
      "Equipment of the exercise; null when the catalog snapshot has none and absent from older servers.",
  },
};

export const localeParameter = {
  name: "locale",
  in: "query",
  required: false,
  schema: { type: "string", examples: ["en", "de", "es", "pt", "uk", "ar"] },
  description:
    "Language of display_name and display_instructions; wins over Accept-Language. Unknown values fall back to Accept-Language, then English.",
};
