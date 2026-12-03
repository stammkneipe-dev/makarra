import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { z } from "zod";
import { gateJson, gateSend, identityGate } from "../src/identity-gate";
import { gateCalls, setGateDown } from "./gate-flow";

const TupleListSchema = z.object({ relation_tuples: z.array(z.object({ object: z.string() })) });

describe("identity gate client", () => {
  it("sends the header secret through the IDENTITY_GATE binding", async () => {
    const object = "gate-client-" + crypto.randomUUID();
    const path = "/relation-tuples?namespace=MakarraTrainingLog&object=" + object;
    const listed = await gateJson(identityGate(env), "GET", path, TupleListSchema);

    expect(listed).toEqual({ kind: "ok", value: { relation_tuples: [] } });
    expect(await gateCalls(object)).toBe(1);
  });

  it("reads a wrong header secret, a gate outage, and a foreign body as unavailable", async () => {
    const object = "gate-down-" + crypto.randomUUID();
    const path = "/relation-tuples?namespace=MakarraTrainingLog&object=" + object;
    const wrongSecret = { fetcher: env.IDENTITY_GATE, secret: "not-the-secret" };

    expect(await gateJson(wrongSecret, "GET", path, TupleListSchema)).toEqual({
      kind: "unavailable",
    });

    expect(
      await gateJson(identityGate(env), "GET", path, z.object({ allowed: z.boolean() })),
    ).toEqual({ kind: "unavailable" });

    await setGateDown(object, true);

    expect(
      await gateSend(
        identityGate(env),
        "DELETE",
        "/admin/relation-tuples?namespace=MakarraTrainingLog&object=" + object,
      ),
    ).toEqual({ kind: "unavailable" });

    await setGateDown(object, false);

    expect(
      await gateSend(
        identityGate(env),
        "DELETE",
        "/admin/relation-tuples?namespace=MakarraTrainingLog&object=" + object,
      ),
    ).toEqual({ kind: "ok", value: true });
  });

  it("refuses an unlisted path like Traefik", async () => {
    const result = await gateSend(identityGate(env), "GET", "/admin/identities");

    expect(result).toEqual({ kind: "unavailable" });
  });
});
