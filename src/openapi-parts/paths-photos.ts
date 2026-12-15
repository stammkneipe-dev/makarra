const unauthorized = {
  description: "Unauthorized",
  content: {
    "application/json": {
      schema: {
        $ref: "#/components/schemas/Error",
      },
    },
  },
};

const validation = {
  description: "Validation",
  content: {
    "application/json": {
      schema: {
        $ref: "#/components/schemas/Error",
      },
    },
  },
};

const missing = {
  description: "Missing",
  content: {
    "application/json": {
      schema: {
        $ref: "#/components/schemas/Error",
      },
    },
  },
};

const unavailable = {
  description: "The photo bucket binding is not deployed yet",
  content: {
    "application/json": {
      schema: {
        $ref: "#/components/schemas/Error",
      },
    },
  },
};

const photoJSON = {
  "application/json": {
    schema: {
      $ref: "#/components/schemas/ProgressPhoto",
    },
  },
};

const idParameter = [
  {
    name: "id",
    in: "path",
    required: true,
    schema: {
      type: "string",
    },
  },
];

export const photoPaths = {
  "/api/progress-photos": {
    get: {
      summary: "List progress photos, newest first",
      security: [
        {
          bearerAuth: [],
        },
      ],
      parameters: [
        {
          name: "pose",
          in: "query",
          schema: {
            type: "string",
            enum: ["front", "side", "back"],
          },
        },
        {
          name: "limit",
          in: "query",
          schema: {
            type: "integer",
            minimum: 1,
            maximum: 100,
            default: 20,
          },
        },
      ],
      responses: {
        "200": {
          description: "Photos",
          content: {
            "application/json": {
              schema: {
                $ref: "#/components/schemas/ProgressPhotoList",
              },
            },
          },
        },
        "400": validation,
        "401": unauthorized,
      },
    },
    post: {
      summary: "Upload a progress photo",
      description:
        "multipart/form-data with a JPEG, PNG, or WebP file of at most 10 MB. The bytes go to the private bucket; the response is metadata only.",
      security: [
        {
          bearerAuth: [],
        },
      ],
      requestBody: {
        required: true,
        content: {
          "multipart/form-data": {
            schema: {
              $ref: "#/components/schemas/ProgressPhotoUpload",
            },
          },
        },
      },
      responses: {
        "201": {
          description: "Stored",
          content: photoJSON,
        },
        "400": validation,
        "401": unauthorized,
        "503": unavailable,
      },
    },
  },
  "/api/progress-photos/compare": {
    get: {
      summary: "The oldest and newest photo of one pose for a before/after view",
      security: [
        {
          bearerAuth: [],
        },
      ],
      parameters: [
        {
          name: "pose",
          in: "query",
          required: true,
          schema: {
            type: "string",
            enum: ["front", "side", "back"],
          },
        },
        {
          name: "from",
          in: "query",
          schema: {
            type: "string",
            format: "date",
          },
        },
        {
          name: "to",
          in: "query",
          schema: {
            type: "string",
            format: "date",
          },
        },
      ],
      responses: {
        "200": {
          description: "Compare",
          content: {
            "application/json": {
              schema: {
                $ref: "#/components/schemas/PhotoCompare",
              },
            },
          },
        },
        "400": validation,
        "401": unauthorized,
      },
    },
  },
  "/api/progress-photos/{id}": {
    parameters: idParameter,
    get: {
      summary: "Read photo metadata",
      security: [
        {
          bearerAuth: [],
        },
      ],
      responses: {
        "200": {
          description: "Photo",
          content: photoJSON,
        },
        "401": unauthorized,
        "404": missing,
      },
    },
    delete: {
      summary: "Delete a photo and its bytes",
      security: [
        {
          bearerAuth: [],
        },
      ],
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
        "401": unauthorized,
        "404": missing,
        "503": unavailable,
      },
    },
  },
  "/api/progress-photos/{id}/file": {
    parameters: idParameter,
    get: {
      summary: "Download the private photo bytes",
      description:
        "Authenticated streaming from the private bucket. Never a public URL; the response is no-store.",
      security: [
        {
          bearerAuth: [],
        },
      ],
      responses: {
        "200": {
          description: "The image",
          content: {
            "image/jpeg": {
              schema: {
                type: "string",
                format: "binary",
              },
            },
            "image/png": {
              schema: {
                type: "string",
                format: "binary",
              },
            },
            "image/webp": {
              schema: {
                type: "string",
                format: "binary",
              },
            },
          },
        },
        "401": unauthorized,
        "404": missing,
        "503": unavailable,
      },
    },
  },
};
