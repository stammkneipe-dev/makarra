import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { deleteExercise } from "../src/db/exercises";
import { rowCount, userIdOf } from "./auth-flow";
import { createOwn, strengthSession } from "./own-exercise-flow";
import { userToken } from "./training-flow";

const PRESS = { name: "Rennpresse", kind: "strength", muscle_group: "chest" };
const EXISTS = "SELECT count(*) AS n FROM exercises WHERE id = ?1";

describe("exercise delete race", () => {
  // A session attached after the route's in-use check must not reach the FK and answer 500.
  it("keeps an exercise that got attached after the check", async () => {
    const token = await userToken("delete-race");
    const own = await createOwn(token, PRESS);

    await strengthSession(token, own.id);

    expect(await deleteExercise(env.DB, own.id, await userIdOf("delete-race"))).toBe("kept");
    expect(await rowCount(EXISTS, own.id)).toBe(1);
  });

  it("deletes an exercise nothing points at", async () => {
    const token = await userToken("delete-race-free");
    const own = await createOwn(token, PRESS);

    expect(await deleteExercise(env.DB, own.id, await userIdOf("delete-race-free"))).toBe(
      "deleted",
    );
    expect(await rowCount(EXISTS, own.id)).toBe(0);
  });
});
