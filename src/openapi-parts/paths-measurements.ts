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

const conflict = {
  description: "A measurement of that kind already exists on that date",
  content: {
    "application/json": {
      schema: {
        $ref: "#/components/schemas/Error",
      },
    },
  },
};

const measurementJSON = {
  "application/json": {
    schema: {
      $ref: "#/components/schemas/Measurement",
    },
  },
};

export const measurementPaths = {
  "/api/measurements": {
    get: {
      summary: "List measurements, newest first",
      security: [
        {
          bearerAuth: [],
        },
      ],
      parameters: [
        {
          name: "kind",
          in: "query",
          schema: {
            type: "string",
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
          description: "Measurements",
          content: {
            "application/json": {
              schema: {
                $ref: "#/components/schemas/MeasurementList",
              },
            },
          },
        },
        "400": validation,
        "401": unauthorized,
      },
    },
    post: {
      summary: "Record a measurement",
      security: [
        {
          bearerAuth: [],
        },
      ],
      requestBody: {
        required: true,
        content: {
          "application/json": {
            schema: {
              $ref: "#/components/schemas/MeasurementCreate",
            },
          },
        },
      },
      responses: {
        "201": {
          description: "Created",
          content: measurementJSON,
        },
        "400": validation,
        "401": unauthorized,
        "409": conflict,
      },
    },
  },
  "/api/measurements/trend": {
    get: {
      summary: "Measurement window, delta, and slope for one kind",
      security: [
        {
          bearerAuth: [],
        },
      ],
      parameters: [
        {
          name: "kind",
          in: "query",
          required: true,
          schema: {
            type: "string",
          },
        },
        {
          name: "weeks",
          in: "query",
          schema: {
            type: "integer",
            minimum: 1,
            maximum: 104,
            default: 26,
          },
        },
      ],
      responses: {
        "200": {
          description: "Trend",
          content: {
            "application/json": {
              schema: {
                $ref: "#/components/schemas/MeasurementTrendResponse",
              },
            },
          },
        },
        "400": validation,
        "401": unauthorized,
      },
    },
  },
  "/api/measurements/{id}": {
    parameters: [
      {
        name: "id",
        in: "path",
        required: true,
        schema: {
          type: "string",
        },
      },
    ],
    get: {
      summary: "Read a measurement",
      security: [
        {
          bearerAuth: [],
        },
      ],
      responses: {
        "200": {
          description: "Measurement",
          content: measurementJSON,
        },
        "401": unauthorized,
        "404": missing,
      },
    },
    patch: {
      summary: "Update a measurement",
      security: [
        {
          bearerAuth: [],
        },
      ],
      requestBody: {
        required: true,
        content: {
          "application/json": {
            schema: {
              $ref: "#/components/schemas/MeasurementPatch",
            },
          },
        },
      },
      responses: {
        "200": {
          description: "Updated",
          content: measurementJSON,
        },
        "400": validation,
        "401": unauthorized,
        "404": missing,
        "409": conflict,
      },
    },
    delete: {
      summary: "Delete a measurement",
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
      },
    },
  },
};
