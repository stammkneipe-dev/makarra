import { describe, expect, it } from "vitest";
import {
  ConflictSchema,
  getAt,
  MeasurementListSchema,
  MeasurementSchema,
  MeasurementTrendSchema,
  measure,
} from "./read-flow";
import { DeletedSchema, failure, send, userToken } from "./training-flow";

const NOT_FOUND = { status: 404, code: "not_found" };

describe("measurements api", () => {
  it("creates, lists by kind, reads, patches, and deletes a measurement", async () => {
    const token = await userToken("m-crud");
    const waist = await measure(token, "2026-11-01", "waist", 84.5);
    await measure(token, "2026-11-01", "chest", 102);
    await measure(token, "2026-11-03", "waist", 84);

    const list = await send(token, "GET", "/api/measurements?limit=10&kind=waist");
    expect(list.status).toBe(200);
    expect(
      MeasurementListSchema.parse(await list.json()).entries.map((entry) => entry.measured_on),
    ).toEqual(["2026-11-03", "2026-11-01"]);

    const path = "/api/measurements/" + waist.id;
    const read = await send(token, "GET", path);
    expect(read.status).toBe(200);
    expect(MeasurementSchema.parse(await read.json()).value_cm).toBe(84.5);

    const patched = await send(token, "PATCH", path, JSON.stringify({ notes: "Morgens" }));
    expect(patched.status).toBe(200);
    expect(MeasurementSchema.parse(await patched.json())).toMatchObject({
      notes: "Morgens",
      value_cm: 84.5,
      kind: "waist",
    });

    const cleared = await send(token, "PATCH", path, JSON.stringify({ notes: null }));
    expect(MeasurementSchema.parse(await cleared.json()).notes).toBeNull();

    const deleted = await send(token, "DELETE", path);
    expect(deleted.status).toBe(200);
    expect(DeletedSchema.parse(await deleted.json()).id).toBe(waist.id);
    expect(await failure(token, "GET", path)).toEqual(NOT_FOUND);
  });
});

describe("measurement conflicts", () => {
  it("answers 409 with the existing id for a second waist on the same date", async () => {
    const token = await userToken("m-taken");
    const existing = await measure(token, "2026-11-05", "waist", 80);
    const body = JSON.stringify({ measured_on: "2026-11-05", kind: "waist", value_cm: 81 });
    const second = await send(token, "POST", "/api/measurements", body);
    expect(second.status).toBe(409);
    expect(ConflictSchema.parse(await second.json()).error.details.id).toBe(existing.id);

    // A different kind is a different fact, also on the same day.
    const chest = await measure(token, "2026-11-05", "chest", 100);
    expect(chest.measured_on).toBe("2026-11-05");

    const other = await measure(token, "2026-11-06", "waist", 80.5);
    const move = JSON.stringify({ measured_on: "2026-11-05" });
    const moved = await send(token, "PATCH", "/api/measurements/" + other.id, move);
    expect(moved.status).toBe(409);
    expect(ConflictSchema.parse(await moved.json()).error.details.id).toBe(existing.id);
  });

  it("rejects an unknown kind and a value outside 1..500 cm", async () => {
    const token = await userToken("m-invalid");
    const unknownKind = JSON.stringify({ measured_on: "2026-11-07", kind: "tail", value_cm: 40 });
    expect(await failure(token, "POST", "/api/measurements", unknownKind)).toEqual({
      status: 400,
      code: "validation",
    });

    const failures = await Promise.all(
      [0, 500.5].map((value) => {
        const body = JSON.stringify({ measured_on: "2026-11-07", kind: "waist", value_cm: value });

        return failure(token, "POST", "/api/measurements", body);
      }),
    );

    expect(failures).toEqual([
      { status: 400, code: "validation" },
      { status: 400, code: "validation" },
    ]);
  });
});

describe("measurement isolation", () => {
  it("answers 404 to user B for user A's measurement and keeps B's list empty", async () => {
    const tokenA = await userToken("m-iso-a");
    const tokenB = await userToken("m-iso-b");
    const entry = await measure(tokenA, "2026-11-08", "waist", 79);
    const path = "/api/measurements/" + entry.id;

    expect(await failure(tokenB, "GET", path)).toEqual(NOT_FOUND);
    expect(await failure(tokenB, "PATCH", path, JSON.stringify({ value_cm: 90 }))).toEqual(
      NOT_FOUND,
    );
    expect(await failure(tokenB, "DELETE", path)).toEqual(NOT_FOUND);

    const listB = await send(tokenB, "GET", "/api/measurements");
    expect(MeasurementListSchema.parse(await listB.json()).entries).toEqual([]);

    const intact = await send(tokenA, "GET", path);
    expect(MeasurementSchema.parse(await intact.json()).value_cm).toBe(79);
  });
});

describe("measurement trend", () => {
  it("reports one kind's window ending on Berlin today with deltas and slope", async () => {
    const token = await userToken("m-trend");
    await measure(token, "2026-05-20", "waist", 82);
    await measure(token, "2026-06-01", "waist", 80.5);
    await measure(token, "2026-06-04", "waist", 80);
    await measure(token, "2026-06-08", "waist", 79.5);
    await measure(token, "2026-06-11", "waist", 79);
    // Another kind in the window must not leak into the waist trend.
    await measure(token, "2026-06-09", "chest", 101);

    const response = await getAt(
      Date.UTC(2026, 5, 11, 12),
      token,
      "/api/measurements/trend?kind=waist&weeks=2",
    );

    expect(response.status).toBe(200);
    const trend = MeasurementTrendSchema.parse(await response.json());
    expect(trend).toMatchObject({
      kind: "waist",
      from: "2026-05-29",
      to: "2026-06-11",
      delta_cm: -0.5,
    });
    expect(trend.points).toHaveLength(4);
    expect(trend.window_delta_cm).toBe(-1.5);
    expect(trend.slope_cm_per_week).toBe(-1.026);
  });

  it("requires a kind", async () => {
    const token = await userToken("m-trend-kind");
    const response = await getAt(Date.UTC(2026, 5, 11, 12), token, "/api/measurements/trend");
    expect(response.status).toBe(400);
  });
});
