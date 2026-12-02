import { describe, expect, it } from "vitest";

import { rowCount } from "./auth-flow";
import {
  createTemplate,
  sendAt,
  NOW,
  TemplateListSchema,
  TemplateSchema,
  templateBody,
} from "./template-flow";
import {
  createBike,
  createStrength,
  DeletedSchema,
  failure,
  send,
  userToken,
} from "./training-flow";

const CONFLICT = { status: 409, code: "conflict" };
const NOT_FOUND = { status: 404, code: "not_found" };
const VALIDATION = { status: 400, code: "validation" };

describe("template create and read", () => {
  it("creates a template with defaults and lists it", async () => {
    const token = await userToken("tp-create");
    const created = await send(token, "POST", "/api/templates", templateBody({}));

    expect(created.status).toBe(201);

    const template = TemplateSchema.parse(await created.json());

    expect(template).toMatchObject({
      title: "Beine",
      weekdays: [],
      weights: "progressive",
      paused: false,
    });
    expect(template.exercises[0]?.sets.map((set) => set.rest_seconds)).toEqual([120, 120]);

    const list = TemplateListSchema.parse(
      await (await send(token, "GET", "/api/templates")).json(),
    );

    expect(list.templates).toMatchObject([{ id: template.id }]);
  });

  it("sorts and dedupes weekdays and refuses a weekday outside 1..7", async () => {
    const token = await userToken("tp-weekdays");
    const template = await createTemplate(token, { weekdays: [4, 1, 4], paused: true });

    expect(template.weekdays).toEqual([1, 4]);
    expect(await failure(token, "POST", "/api/templates", templateBody({ weekdays: [0] }))).toEqual(
      VALIDATION,
    );
  });
});

describe("template idempotency and refusals", () => {
  it("inserts once for a repeated client_request_id and marks the replay", async () => {
    const token = await userToken("tp-replay");
    const body = templateBody({ client_request_id: "coach-beine" });
    const first = await send(token, "POST", "/api/templates", body);
    const replay = await send(token, "POST", "/api/templates", body);

    expect(first.status).toBe(201);
    expect(replay.status).toBe(200);
    expect(replay.headers.get("X-Idempotent-Replay")).toBe("true");
    expect(
      await rowCount(
        "SELECT count(*) AS n FROM templates WHERE client_request_id = ?1",
        "coach-beine",
      ),
    ).toBe(1);
  });

  it("refuses a bike exercise with 409", async () => {
    const token = await userToken("tp-bike");

    const bike = JSON.stringify({
      title: "Rad",
      exercises: [{ exercise_id: "ergometer", sets: [{ reps: 1 }] }],
    });

    expect(await failure(token, "POST", "/api/templates", bike)).toEqual(CONFLICT);
  });
});

describe("template patch and delete", () => {
  it("replaces the exercises and keeps omitted fields", async () => {
    const token = await userToken("tp-patch");
    const template = await createTemplate(token, { weights: "fixed" });

    const patch = JSON.stringify({
      title: "Beine B",
      exercises: [
        { exercise_id: "barbell-squat", sets: [{ reps: 5, weight_kg: 80, rest_seconds: 180 }] },
      ],
    });

    const response = await send(token, "PATCH", "/api/templates/" + template.id, patch);
    const updated = TemplateSchema.parse(await response.json());

    expect(updated).toMatchObject({ title: "Beine B", weights: "fixed" });
    expect(updated.exercises).toHaveLength(1);
    expect(updated.exercises[0]?.sets).toMatchObject([
      { reps: 5, weight_kg: 80, rest_seconds: 180 },
    ]);

    const sql =
      "SELECT count(*) AS n FROM template_sets ts JOIN template_exercises te" +
      " ON te.id = ts.template_exercise_id WHERE te.template_id = ?1";

    expect(await rowCount(sql, template.id)).toBe(1);
  });
});

describe("template delete and ownership", () => {
  it("refuses a bike exercise in a patch and deletes with cascade", async () => {
    const token = await userToken("tp-delete");
    const template = await createTemplate(token, {});
    const path = "/api/templates/" + template.id;
    const bike = JSON.stringify({ exercises: [{ exercise_id: "ergometer", sets: [{ reps: 1 }] }] });

    expect(await failure(token, "PATCH", path, bike)).toEqual(CONFLICT);
    expect(DeletedSchema.parse(await (await send(token, "DELETE", path)).json()).id).toBe(
      template.id,
    );
    expect(
      await rowCount(
        "SELECT count(*) AS n FROM template_exercises WHERE template_id = ?1",
        template.id,
      ),
    ).toBe(0);
    expect(await failure(token, "GET", path)).toEqual(NOT_FOUND);
  });

  it("answers 404 to another user on every item route", async () => {
    const owner = await userToken("tp-owner");
    const stranger = await userToken("tp-stranger");
    const template = await createTemplate(owner, {});
    const path = "/api/templates/" + template.id;

    expect(await failure(stranger, "GET", path)).toEqual(NOT_FOUND);
    expect(await failure(stranger, "PATCH", path, JSON.stringify({ title: "x" }))).toEqual(
      NOT_FOUND,
    );
    expect(await failure(stranger, "DELETE", path)).toEqual(NOT_FOUND);

    const list = TemplateListSchema.parse(
      await (await send(stranger, "GET", "/api/templates")).json(),
    );

    expect(list.templates).toEqual([]);
  });

  it("needs a bearer token", async () => {
    const response = await sendAt(NOW, "not-a-token", "GET", "/api/templates");

    expect(response.status).toBe(401);
  });
});

describe("template from session", () => {
  it("copies order, set count, reps, and weights with 120 s rest", async () => {
    const token = await userToken("tp-from");
    const session = await createStrength(token, "2026-12-01");
    const body = JSON.stringify({ title: "Wie Dienstag" });
    const response = await send(token, "POST", "/api/sessions/" + session.id + "/template", body);

    expect(response.status).toBe(201);

    const template = TemplateSchema.parse(await response.json());

    expect(template).toMatchObject({ title: "Wie Dienstag", weekdays: [], weights: "progressive" });
    expect(template.exercises).toMatchObject([{ exercise_id: "barbell-squat", position: 1 }]);
    expect(template.exercises[0]?.sets).toMatchObject([
      { set_number: 1, reps: 8, weight_kg: 60, rest_seconds: 120 },
      { set_number: 2, reps: 6, weight_kg: 70, rest_seconds: 120 },
    ]);
  });

  it("refuses a bike session, a foreign session, and a missing title", async () => {
    const token = await userToken("tp-from-bad");
    const other = await userToken("tp-from-other");
    const ride = await createBike(token, "2026-12-01");
    const foreign = await createStrength(other, "2026-12-01");
    const own = await createStrength(token, "2026-12-01");
    const title = JSON.stringify({ title: "x" });

    expect(await failure(token, "POST", "/api/sessions/" + ride.id + "/template", title)).toEqual(
      CONFLICT,
    );
    expect(
      await failure(token, "POST", "/api/sessions/" + foreign.id + "/template", title),
    ).toEqual(NOT_FOUND);
    expect(await failure(token, "POST", "/api/sessions/" + own.id + "/template", "{}")).toEqual(
      VALIDATION,
    );
  });
});
