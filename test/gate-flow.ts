import { env } from "cloudflare:workers";
import { z } from "zod";

// Switches of the identity gate double in test/identity-gate.ts. Test files share one double, so
// every switch is scoped to a string that only one test puts into its gate requests.

const SWITCH_ORIGIN = "https://gate.test";

function control(path: string, init?: Readonly<{ method: string; body: string }>) {
  return env.IDENTITY_GATE.fetch(SWITCH_ORIGIN + path, init);
}

/** Fails every gate request that contains `match` with a 502, the way an outage at the VPS does. */
export async function setGateDown(match: string, down: boolean): Promise<void> {
  await control("/__test/down", { method: "POST", body: JSON.stringify({ match, down }) });
}

/** How many authenticated gate requests contained `match`. */
export async function gateCalls(match: string): Promise<number> {
  const response = await control("/__test/calls?match=" + encodeURIComponent(match));

  return z.object({ calls: z.number() }).parse(await response.json()).calls;
}

/** Moves a Talos key's expiry, as if it had been issued long ago. */
export async function setKeyExpiry(keyId: string, expireTime: string): Promise<void> {
  await control("/__test/expire", {
    method: "POST",
    body: JSON.stringify({ key_id: keyId, expire_time: expireTime }),
  });
}
