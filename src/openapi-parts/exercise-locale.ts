// The language parts of the exercise contract (ADR-019, issue #52).

export const exerciseDisplayRequired = ["display_name", "display_instructions"];

export const exerciseDisplayProperties = {
  display_name: {
    type: "string",
    description:
      "The name in the language of the request (locale query, else Accept-Language: en, de, es). Falls back to name. Own exercises always show their own name.",
  },
  display_instructions: {
    type: "array",
    items: { type: "string" },
    description:
      "The steps in the language of the request, else the English ones. Empty for own exercises.",
  },
};

export const localeParameter = {
  name: "locale",
  in: "query",
  required: false,
  schema: { type: "string", examples: ["en", "de", "es"] },
  description:
    "Language of display_name and display_instructions; wins over Accept-Language. Unknown values fall back to Accept-Language, then English.",
};
