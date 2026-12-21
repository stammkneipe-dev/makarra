const security = [{ cookieAuth: [] }];

const responses = {
  "200": { description: "German HTML" },
  "302": { description: "Sign in" },
  "404": { description: "Missing or not shared" },
  "503": { description: "Identity service unavailable" },
};

const id = { name: "id", in: "path", required: true, schema: { type: "string" } };
const owner = { ...id, name: "ownerId" };

function form(summary: string, parameters: readonly object[] = []) {
  return {
    parameters,
    post: {
      summary,
      security,
      description: "Session cookie and same-origin Origin header required.",
      responses: {
        ...responses,
        "303": { description: "Return to dashboard" },
        "400": { description: "Invalid form" },
        "403": { description: "Wrong origin" },
      },
    },
  };
}

export const trainerPages = {
  "/trainer": {
    get: { summary: "Athletes, pending requests and outgoing grants", security, responses },
  },
  "/trainer/templates": {
    get: { summary: "Private trainer template library", security, responses },
    ...form("Save a private trainer template"),
  },
  "/trainer/templates/new": { get: { summary: "Create a program template", security, responses } },
  "/trainer/templates/{id}": {
    get: { summary: "Template and open links", security, responses },
    ...form("Edit a private trainer template", [id]),
  },
  "/trainer/templates/{id}/edit": {
    parameters: [id],
    get: { summary: "Template editor", security, responses },
  },
  "/trainer/templates/{id}/duplicate": form("Copy a template without sharing it", [id]),
  "/trainer/templates/{id}/share": form("Create a single-use link to a snapshot", [id]),
  "/trainer/templates/links/{id}/revoke": form("Withdraw a template link", [id]),
  "/trainer/import": form("Save a program copy without starting it or granting access"),
  "/trainer/{owner}": {
    parameters: [{ ...owner, name: "owner" }],
    get: { summary: "Shared athlete details", security, responses },
  },
  "/trainer/requests": form("Request selected resources"),
  "/trainer/withdraw/{id}": form("Withdraw request", [id]),
  "/trainer/incoming/{id}": form("Leave athlete", [id]),
  "/trainer/outgoing/{id}": form("Revoke trainer access", [id]),
  "/trainer/{ownerId}/plans": form("Create a strength plan", [owner]),
  "/trainer/{ownerId}/plans/{id}": form("Edit an authored plan", [owner, id]),
  "/trainer/{ownerId}/plans/{id}/delete": form("Delete an authored plan", [owner, id]),
  "/share/request": form("Accept selected resources or decline a request"),
};
