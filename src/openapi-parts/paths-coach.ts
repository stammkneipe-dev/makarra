const security = [{ bearerAuth: [] }, { cookieAuth: [] }];
const text = { type: "string" };
const flag = { type: "boolean" };
const uuid = { type: "string", format: "uuid" };

const token = {
  type: "object",
  additionalProperties: false,
  required: ["token"],
  properties: { token: uuid },
};

const receipt = { type: "object", required: ["ok"], properties: { ok: flag } };

const onboarding = {
  type: "object",
  additionalProperties: false,
  required: ["frequency", "target", "equipment"],
  properties: {
    frequency: { type: "integer", minimum: 1, maximum: 7 },
    target: { type: "integer", minimum: 1, maximum: 14 },
    equipment: { type: "string", maxLength: 50 },
  },
};

const message = {
  type: "object",
  additionalProperties: false,
  required: ["id", "message"],
  properties: {
    id: uuid,
    // Empty only for a kickoff, where the server supplies the instruction.
    message: { type: "string", maxLength: 1000 },
    onboarding,
    kickoff: { type: "string", enum: ["onboarding"] },
  },
};

const card = {
  type: ["object", "null"],
  required: ["kind", "summary", "destructive", "token"],
  properties: {
    kind: {
      enum: ["start", "ready", "days", "targets", "progression", "swap", "end", "delete", "note"],
    },
    summary: text,
    destructive: flag,
    token: uuid,
  },
};

const reply = {
  type: "object",
  required: ["kind", "text", "card"],
  properties: { kind: { const: "reply" }, text, card },
};

const status = {
  type: "object",
  required: ["available", "consent", "remaining", "provider"],
  properties: {
    available: flag,
    consent: flag,
    remaining: { type: "integer" },
    provider: {
      type: ["object", "null"],
      properties: { id: text, name: text, region: text, privacy: text, zdr: flag },
    },
  },
};

const history = {
  type: "object",
  required: ["turns"],
  properties: {
    turns: { type: "array", items: { type: "object", properties: { message: text, reply: text } } },
  },
};

const grant = {
  type: "object",
  additionalProperties: false,
  required: ["provider"],
  properties: { provider: text },
};

function operation(
  summary: string,
  response: Readonly<{ type: string }>,
  input?: Readonly<{ type: string }>,
) {
  const responses = {
    "200": { description: summary, content: { "application/json": { schema: response } } },
    "400": { description: "Invalid request" },
    "401": { description: "Authentication required" },
    "403": { description: "Session writes require same Origin" },
    "409": { description: "Consent required or stale confirmation" },
    "503": {
      description:
        "coach_offline: daily_limit, provider_limit or provider_error; retryAfter in seconds",
    },
  };

  if (!input) return { summary, security, responses };

  return {
    summary,
    security,
    responses,
    requestBody: { required: true, content: { "application/json": { schema: input } } },
  };
}

export const coachPaths = {
  "/api/coach/status": {
    get: operation("Read AI coach availability and Berlin-day quota", status),
  },
  "/api/coach/consent": {
    put: operation("Accept the active provider", receipt, grant),
    delete: operation("Revoke consent and erase history", receipt),
  },
  "/api/coach/history": {
    get: operation("Read the latest 20 turns", history),
    delete: operation("Erase history and proposals", receipt),
  },
  "/api/coach/messages": {
    post: operation("Send a message or ask for an onboarding proposal", reply, message),
  },
  "/api/coach/confirm": {
    post: operation("Confirm one proposal within 15 minutes", receipt, token),
  },
  "/api/coach/dismiss": { post: operation("Discard one proposal", receipt, token) },
};
