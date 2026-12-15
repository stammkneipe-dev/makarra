const pose = {
  type: "string",
  enum: ["front", "side", "back"],
};

const photoProperties = {
  id: {
    type: "string",
  },
  taken_on: {
    type: "string",
    format: "date",
  },
  pose,
  content_type: {
    type: "string",
    enum: ["image/jpeg", "image/png", "image/webp"],
  },
  bytes: {
    type: "integer",
  },
  notes: {
    type: ["string", "null"],
  },
};

export const photoSchemas = {
  ProgressPhoto: {
    type: "object",
    required: ["id", "taken_on", "pose", "content_type", "bytes", "notes", "created_at"],
    properties: {
      ...photoProperties,
      created_at: {
        type: "string",
        format: "date-time",
      },
    },
  },
  ProgressPhotoList: {
    type: "object",
    required: ["entries"],
    properties: {
      entries: {
        type: "array",
        items: {
          $ref: "#/components/schemas/ProgressPhoto",
        },
      },
    },
  },
  PhotoCompare: {
    type: "object",
    required: ["pose", "before", "after"],
    properties: {
      pose,
      before: {
        oneOf: [
          {
            $ref: "#/components/schemas/ProgressPhoto",
          },
          {
            type: "null",
          },
        ],
      },
      after: {
        oneOf: [
          {
            $ref: "#/components/schemas/ProgressPhoto",
          },
          {
            type: "null",
          },
        ],
      },
    },
  },
  ProgressPhotoUpload: {
    type: "object",
    required: ["taken_on", "pose", "file"],
    properties: {
      taken_on: {
        type: "string",
        format: "date",
      },
      pose,
      notes: {
        type: "string",
      },
      file: {
        type: "string",
        format: "binary",
      },
    },
  },
};
