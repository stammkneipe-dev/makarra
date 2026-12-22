// Verifies the persisted live Maestro scenario through the local Worker API (local D1 only).
import { berlinToday, LIVE_PLAN_ID, LIVE_TOKEN } from "./maestro-live-fixture.mjs";

const baseIndex = process.argv.indexOf("--base-url");
const baseUrl = (baseIndex === -1 ? "http://127.0.0.1:8787" : process.argv[baseIndex + 1]).replace(
  /\/$/u,
  "",
);
const headers = { Authorization: `Bearer ${LIVE_TOKEN}` };

function fail(message) {
  console.error(`maestro-live verify: ${message}`);
  process.exit(1);
}

async function get(path) {
  const response = await fetch(baseUrl + path, { headers });
  if (!response.ok) fail(`GET ${path} returned HTTP ${response.status}`);
  return response.json();
}

async function waitReady() {
  const deadline = Date.now() + 60_000;
  while (Date.now() < deadline) {
    try {
      const response = await fetch(`${baseUrl}/api/health`);
      if (response.ok) return;
    } catch {
      // The Worker is still starting.
    }
    await new Promise((resolve) => setTimeout(resolve, 500));
  }
  fail(`local Worker did not become ready at ${baseUrl}`);
}

if (process.argv.includes("--wait")) {
  await waitReady();
  console.log(`maestro-live verify: local Worker ready at ${baseUrl}`);
  process.exit(0);
}

const profile = await get("/api/profile");
if (profile.display_name !== "Maestro Live") fail("seeded profile is missing");

const sessions = await get("/api/sessions?limit=50");
const strength = sessions.sessions.find(
  (session) =>
    session.type === "strength" &&
    session.exercises.some(
      (exercise) =>
        exercise.exercise_id === "barbell-squat" &&
        exercise.sets.some((set) => set.reps === 8 && set.weight_kg === 80),
    ),
);
if (strength === undefined) fail("strength workout with 8 x 80 kg barbell-squat is missing");

const bodyweight = await get("/api/bodyweight?limit=50");
const today = berlinToday();
const weighIn = bodyweight.entries.find(
  (entry) => entry.measured_on === today && entry.weight_kg === 82.3,
);
if (weighIn === undefined) fail(`bodyweight 82.3 kg for ${today} is missing`);

const plans = await get(`/api/plans?from=${today}&to=${today}`);
const plan = plans.plans.find((entry) => entry.id === LIVE_PLAN_ID);
if (plan === undefined) fail("seeded plan is missing");
if (plan.status !== "done") fail(`plan status is ${plan.status}, expected done`);
if (plan.session_id === null) fail("done plan has no session_id");

const catalog = await get("/api/exercises?fields=summary&locale=de");
const free = catalog.exercises.filter((exercise) => exercise.equipment_free === true);
if (free.length === 0) fail("catalog returned no equipment_free rows");
if (!free.some((exercise) => exercise.id === "pushups")) {
  fail("catalog equipment_free rows do not include pushups");
}

console.log(
  `maestro-live verify: ok (strength ${strength.id}, weigh-in ${weighIn.id}, plan ${plan.id} done, ${free.length} equipment_free rows)`,
);
