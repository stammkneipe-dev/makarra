import { enduranceTrainerApiPaths, trainerPages } from "./paths-trainer";
import { paths7 } from "./paths-7";
import { paths8 } from "./paths-8";
import { paths10 } from "./paths-10";
import { paths11 } from "./paths-11";
import { paths12 } from "./paths-12";
import { paths13 } from "./paths-13";

const bearer = [{ bearerAuth: [] }];

function errorResponse(description: string) {
  return {
    description,
    content: { "application/json": { schema: { $ref: "#/components/schemas/Error" } } },
  };
}

function jsonResponse(description: string, ref: string) {
  return {
    description,
    content: { "application/json": { schema: { $ref: "#/components/schemas/" + ref } } },
  };
}

const UNAUTHORIZED = errorResponse("Unauthorized");
const UNAVAILABLE = errorResponse("Identity service unreachable; retry");
const GONE = errorResponse("Unknown, used, or expired invitation");

const codeParameter = {
  name: "code",
  in: "path",
  required: true,
  schema: { type: "string", pattern: "^[A-Za-z0-9_-]{43}$" },
};

const userParameter = { name: "userId", in: "path", required: true, schema: { type: "string" } };

const ownerParameter = {
  name: "ownerId",
  in: "path",
  required: true,
  description: "The user who shares this area with the caller, or the caller.",
  schema: { type: "string" },
};

const resourceQuery = {
  name: "resource",
  in: "query",
  description: "Which area to end; without it both end.",
  schema: { type: "string", enum: ["training", "bodyweight", "plans"] },
};

function endShare(summary: string) {
  return {
    parameters: [userParameter, resourceQuery],
    delete: {
      summary,
      security: bearer,
      responses: {
        "200": jsonResponse("Ended, or there was nothing to end", "Deleted"),
        "400": errorResponse("Validation"),
        "401": UNAUTHORIZED,
        "503": UNAVAILABLE,
      },
    },
  };
}

/** The user's own read with `ownerId` in front: a share or one's own id, else 404 like others' data. */
function sharedRead<Op extends { readonly summary: string; readonly responses: object }>(
  own: Readonly<Op>,
  area: string,
  parameters: readonly object[] = [],
) {
  return {
    parameters: [ownerParameter, ...parameters],
    get: {
      ...own,
      summary: own.summary + " of a user who shares their " + area + " (read-only)",
      responses: {
        ...own.responses,
        "404": errorResponse("Not shared with the caller, or missing"),
        "503": UNAVAILABLE,
      },
    },
  };
}

const session = [{ cookieAuth: [] }];

const sessionErrors = {
  "401": UNAUTHORIZED,
  "403": errorResponse("Same-origin Origin header required for writes"),
  "404": GONE,
};

const selection = {
  required: true,
  content: { "application/json": { schema: { $ref: "#/components/schemas/RequestSelection" } } },
};

const done = { description: "Completed" };
const plans = paths12["/api/plans"];
const item = paths13["/api/plans/{id}"];

const planErrors = {
  "404": errorResponse("Not granted or not authored by caller"),
  "503": UNAVAILABLE,
};

export const pathsShares = {
  ...trainerPages,
  ...enduranceTrainerApiPaths,
  "/api/shares/requests": {
    get: {
      summary: "Pending requests without codes",
      security: session,
      responses: { "200": jsonResponse("Links", "PendingRequests"), "401": UNAUTHORIZED },
    },
    post: {
      summary: "Request access via a single-use link valid for seven days",
      security: session,
      requestBody: selection,
      responses: {
        ...sessionErrors,
        "201": jsonResponse("Link shown once", "RequestLink"),
        "400": errorResponse("Validation"),
        "429": errorResponse("Rate limit"),
      },
    },
  },
  "/api/shares/requests/{code}": {
    parameters: [codeParameter],
    get: {
      summary: "Preview trainer identity and requested areas",
      security: session,
      responses: {
        "200": jsonResponse("Preview", "RequestPreview"),
        "401": UNAUTHORIZED,
        "404": GONE,
      },
    },
  },
  "/api/shares/requests/{code}/accept": {
    parameters: [codeParameter],
    post: {
      summary: "Grant a nonempty subset of requested areas",
      security: session,
      requestBody: selection,
      responses: {
        ...sessionErrors,
        "204": done,
        "400": errorResponse("Validation"),
        "503": UNAVAILABLE,
      },
    },
  },
  "/api/shares/requests/{code}/decline": {
    parameters: [codeParameter],
    post: {
      summary: "Decline access",
      security: session,
      responses: { ...sessionErrors, "204": done },
    },
  },
  "/api/shares/requests/pending/{id}": {
    parameters: item.parameters,
    delete: {
      summary: "Withdraw own pending link by id",
      security: session,
      responses: { ...sessionErrors, "204": done },
    },
  },
  "/api/users/{ownerId}/plans": {
    parameters: [ownerParameter],
    get: {
      ...plans.get,
      summary: "List only plans authored by this trainer",
      responses: { ...plans.get.responses, ...planErrors },
    },
    post: {
      ...plans.post,
      summary: "Create a plan for an athlete using catalog exercises",
      responses: { ...plans.post.responses, ...planErrors },
    },
  },
  "/api/users/{ownerId}/plans/{id}": {
    parameters: [ownerParameter, ...item.parameters],
    patch: {
      ...item.patch,
      summary: "Change the date, title or notes of an open plan authored by this trainer",
      requestBody: {
        content: {
          "application/json": {
            schema: {
              type: "object",
              additionalProperties: false,
              properties: {
                title: { type: "string", maxLength: 120 },
                planned_on: { type: "string", format: "date" },
                notes: { type: ["string", "null"] },
              },
            },
          },
        },
      },
      responses: { ...item.patch.responses, ...planErrors },
    },
    delete: {
      ...item.delete,
      summary: "Delete an open plan authored by this trainer",
      responses: { ...item.delete.responses, ...planErrors },
    },
  },
  "/api/shares/invitations": {
    post: {
      summary: "Create an invite link for the training log and/or bodyweight. 7 days, single use.",
      security: bearer,
      requestBody: {
        content: { "application/json": { schema: { $ref: "#/components/schemas/ShareCreate" } } },
      },
      responses: {
        "201": jsonResponse("The link; the code is in it and nowhere else", "ShareInvitation"),
        "400": errorResponse("Validation"),
        "401": UNAUTHORIZED,
      },
    },
  },
  "/api/shares/invitations/{code}": {
    parameters: [codeParameter],
    get: {
      summary: "Who invites and to what, before accepting",
      security: bearer,
      responses: {
        "200": jsonResponse("Preview", "ShareInvitationPreview"),
        "401": UNAUTHORIZED,
        "404": GONE,
      },
    },
  },
  "/api/shares/invitations/{code}/accept": {
    parameters: [codeParameter],
    post: {
      summary: "Accept an invitation; the owner cannot accept their own",
      security: bearer,
      responses: {
        "200": jsonResponse("Accepted", "ShareInvitationPreview"),
        "401": UNAUTHORIZED,
        "404": GONE,
        "503": UNAVAILABLE,
      },
    },
  },
  "/api/shares": {
    get: {
      summary: "Who the user shares with (outgoing) and who shares with the user (incoming)",
      security: bearer,
      responses: {
        "200": jsonResponse("Shares", "SharesResponse"),
        "401": UNAUTHORIZED,
        "503": UNAVAILABLE,
      },
    },
  },
  "/api/shares/outgoing/{userId}": endShare("Revoke a viewer's access"),
  "/api/shares/incoming/{userId}": endShare("Stop viewing another user's data"),
  "/api/users/{ownerId}/sessions": sharedRead(paths7["/api/sessions"].get, "training log"),
  "/api/users/{ownerId}/sessions/{id}": sharedRead(
    paths8["/api/sessions/{id}"].get,
    "training log",
    paths8["/api/sessions/{id}"].parameters,
  ),
  "/api/users/{ownerId}/stats/weeks": sharedRead(paths12["/api/stats/weeks"].get, "training log"),
  "/api/users/{ownerId}/bodyweight": sharedRead(paths10["/api/bodyweight"].get, "bodyweight"),
  "/api/users/{ownerId}/bodyweight/trend": sharedRead(
    paths11["/api/bodyweight/trend"].get,
    "bodyweight",
  ),
  "/share/accept": {
    get: {
      summary: "German invite page; signed out it keeps the code in ft_share and goes to /login",
      security: [{ cookieAuth: [] }],
      parameters: [{ ...codeParameter, in: "query" }],
      responses: {
        "200": { description: "HTML with the Annehmen button" },
        "302": { description: "To /login" },
        "404": { description: "HTML: unknown, used, or expired" },
      },
    },
    post: {
      summary: "Accept from the invite page (form field code)",
      security: [{ cookieAuth: [] }],
      responses: {
        "200": { description: "HTML: accepted" },
        "404": { description: "HTML: unknown, used, or expired" },
        "503": { description: "HTML: identity service unreachable" },
      },
    },
  },
};
