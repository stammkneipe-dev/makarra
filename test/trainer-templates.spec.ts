import { linked } from "./trainer-plan-editor-flow";
import { env } from "cloudflare:workers";
import { expect, it } from "vitest";
import { z } from "zod";
import { appFetch, loginSessionCookie } from "./auth-flow";
import { shareUser } from "./share-flow";
import { send, createExercise } from "./training-flow";
import { ProgramListSchema } from "./program-flow";
import { startRun, readRun, runPlans } from "./program-run-flow";

const root = "/trainer/templates";
const origin = "http://localhost:8787";

const squat = {
  exercise_id: "barbell-squat",
  sets: 3,
  reps: 8,
  suggested_weight_kg: 42.5,
  rest_seconds: 90,
};

const plan = {
  title: "Kraft A/B",
  description: "Steigere langsam <script>test</script>",
  weeks: 8,
  sessions_per_week: 3,
  workouts: [
    {
      title: "Kniebeuge",
      exercises: [squat, { ...squat, exercise_id: "barbell-curl", suggested_weight_kg: null }],
    },
    { title: "Heben", exercises: [{ ...squat, exercise_id: "barbell-deadlift", reps: 5 }] },
  ],
};

function form(title = plan.title) {
  return new URLSearchParams({ definition: JSON.stringify({ ...plan, title }) }).toString();
}

async function person(subject: string) {
  const account = await shareUser(subject);
  const cookie = await loginSessionCookie({ subject, email: subject + "@example.com" });

  return { ...account, cookie };
}

function get(cookie: string, path: string) {
  return appFetch(path, { headers: { Cookie: cookie } });
}

function post(cookie: string, path: string, body = "", source = origin) {
  return appFetch(path, {
    method: "POST",
    headers: {
      Cookie: cookie,
      Origin: source,
      "Content-Type": "application/x-www-form-urlencoded",
    },
    body,
  });
}

async function create(cookie: string) {
  const response = await post(cookie, root, form());
  expect(response.status).toBe(303);

  return z
    .string()
    .startsWith(root + "/")
    .parse(response.headers.get("location"));
}

async function link(cookie: string, path: string) {
  const response = await post(cookie, path + "/share");
  expect(response.status).toBe(200);
  expect(response.headers.get("cache-control")).toBe("no-store");

  const code = z
    .string()
    .length(43)
    .parse(/accept\?code=([A-Za-z0-9_-]+)/u.exec(await response.text())?.[1]);

  return { url: "/share/accept?code=" + code, body: "code=" + code, code };
}

async function own(token: string) {
  const response = await send(token, "GET", "/api/programs");
  const list = ProgramListSchema.parse(await response.json());

  return list.programs.filter((program: { readonly builtin: boolean }) => !program.builtin);
}

it("saves independent program copies for two recipients only on consent, preserving active runs", async () => {
  const trainer = await person("template-author");
  const first = await person("template-first");
  const second = await person("template-second");
  const active = await startRun(first.token, { weekdays: [1, 3, 5] });
  const before = await runPlans(first.token, active.id);
  const path = await create(trainer.cookie);
  const a = await link(trainer.cookie, path);
  const b = await link(trainer.cookie, path);

  expect(a.code).not.toBe(b.code);
  expect((await appFetch(a.url)).headers.get("set-cookie")).toContain("ft_share=");
  expect((await get(trainer.cookie, a.url)).status).toBe(404);
  expect((await post(trainer.cookie, "/trainer/import", a.body)).status).toBe(404);
  expect((await post(trainer.cookie, path, form("Neuer Stand"))).status).toBe(303);

  const preview = await get(first.cookie, a.url);
  expect(preview.headers.get("cache-control")).toBe("no-store");
  const html = await preview.text();
  expect(html).toContain("Kraft A/B");
  expect(html).toContain("42,5 kg");
  expect(html).toContain("Heben");
  expect(html).not.toContain("<script>test");
  expect(html).not.toContain("Neuer Stand");
  expect(await own(first.token)).toHaveLength(0);

  expect(
    (await post(first.cookie, "/trainer/import", a.body, "https://other.invalid")).status,
  ).toBe(403);
  expect((await post("", "/trainer/import", a.body)).status).toBe(302);
  expect((await post(first.cookie, "/trainer/import", a.body)).status).toBe(200);
  expect((await post(first.cookie, "/trainer/import", a.body)).status).toBe(404);
  expect((await post(second.cookie, "/trainer/import", a.body)).status).toBe(404);
  expect((await post(second.cookie, "/trainer/import", b.body)).status).toBe(200);
  expect((await readRun(first.token, active.id)).status).toBe("active");
  expect(await runPlans(first.token, active.id)).toEqual(before);
  expect(await (await send(first.token, "GET", "/api/shares")).json()).toMatchObject({
    incoming: [],
    outgoing: [],
  });

  await verifyCopies(first.token, second.token, trainer.token);
});

async function verifyCopies(firstToken: string, secondToken: string, trainerToken: string) {
  const copies = await own(firstToken);
  const others = await own(secondToken);
  expect(copies).toHaveLength(1);
  expect(others).toHaveLength(1);
  expect(copies[0]).toMatchObject(plan);
  expect(others[0]).toMatchObject(plan);
  expect(copies[0]?.id).not.toBe(others[0]?.id);
  expect(await own(trainerToken)).toHaveLength(0);
  const id = z.string().parse(others[0]?.id);
  expect((await send(trainerToken, "GET", "/api/programs/" + id)).status).toBe(404);
  const run = await startRun(secondToken, { program_id: id, weekdays: [1, 3, 5] });
  expect(run).toMatchObject({
    sessions_total: 24,
    workouts: [{ title: "Kniebeuge" }, { title: "Heben" }],
  });
  expect(
    run.exercises.find(
      (entry: { readonly exercise_id: string }) => entry.exercise_id === squat.exercise_id,
    ),
  ).toMatchObject({
    weight_kg: 42.5,
    rest_seconds: 90,
  });
}

it("limits editing, duplication, sharing and revocation to the owner", async () => {
  const owner = await person("template-owner");
  const other = await person("template-other");
  const path = await create(owner.cookie);
  expect((await appFetch(root)).status).toBe(302);
  expect((await get(other.cookie, path)).status).toBe(404);
  expect((await get(other.cookie, path + "/edit")).status).toBe(404);
  expect(await (await get(other.cookie, root)).text()).not.toContain(plan.title);
  expect((await post(other.cookie, path, form())).status).toBe(404);
  expect((await post(other.cookie, path + "/duplicate")).status).toBe(404);
  expect((await post(other.cookie, path + "/share")).status).toBe(404);
  expect((await post(owner.cookie, path + "/share", "", "https://other.invalid")).status).toBe(403);
  const duplicate = await post(owner.cookie, path + "/duplicate");
  const edit = z.string().endsWith("/edit").parse(duplicate.headers.get("location"));
  expect(edit).not.toContain(path);
  expect(await (await get(owner.cookie, edit)).text()).toContain("Kopie · Kraft A/B");
  const invitation = await link(owner.cookie, path);
  const html = await (await get(owner.cookie, path)).text();
  expect(html).not.toContain(invitation.code);
  const revoke = z.string().parse(/action="([^"]+\/revoke)"/u.exec(html)?.[1]);
  expect((await post(other.cookie, revoke)).status).toBe(404);
  expect((await get(other.cookie, invitation.url)).status).toBe(200);
  expect((await post(owner.cookie, revoke)).status).toBe(303);
  expect((await get(other.cookie, invitation.url)).status).toBe(404);
  expect((await post(other.cookie, "/trainer/import", invitation.body)).status).toBe(404);
  const expired = await link(owner.cookie, path);
  await env.DB.prepare("UPDATE trainer_template_links SET expires_at='2000'").run();
  expect((await post(other.cookie, "/trainer/import", expired.body)).status).toBe(404);
  expect(await own(other.token)).toHaveLength(0);
});

it("rejects malformed, private and inconsistent targets before saving", async () => {
  const trainer = await person("template-bad");
  const privateExercise = await createExercise(trainer.token);
  const html = await (await get(trainer.cookie, root + "/new")).text();
  expect(html).not.toContain(privateExercise.id);

  const invalid = [
    [{ ...squat, exercise_id: privateExercise.id }],
    [{ ...squat, exercise_id: "missing" }],
    [{ ...squat, reps: 0 }],
    [{ ...squat, suggested_weight_kg: -1 }],
    [squat, squat],
    [{ ...squat, notes: "private" }],
  ];

  const responses = await Promise.all(
    invalid.map((exercises: readonly Readonly<typeof squat>[]) =>
      post(
        trainer.cookie,
        root,
        new URLSearchParams({
          definition: JSON.stringify({ ...plan, workouts: [{ title: "A", exercises }] }),
        }).toString(),
      ),
    ),
  );

  for (const response of responses) expect(response.status).toBe(400);
  expect((await post(trainer.cookie, root, "definition=bad")).status).toBe(400);
  expect(await (await get(trainer.cookie, root)).text()).not.toContain(plan.title);
});

it("consumes a link once under competing imports", async () => {
  const owner = await person("race-owner");
  const a = await person("race-one");
  const b = await person("race-two");
  const invite = await link(owner.cookie, await create(owner.cookie));

  const results = await Promise.all([
    post(a.cookie, "/trainer/import", invite.body),
    post(b.cookie, "/trainer/import", invite.body),
  ]);

  expect(
    results.map((result: { readonly status: number }) => result.status).toSorted((x, y) => x - y),
  ).toEqual([200, 404]);
  expect([...(await own(a.token)), ...(await own(b.token))]).toHaveLength(1);
});

it("starts with one picker scoped to the signed-in trainer's workouts", async () => {
  const { trainer, athlete, detail } = await linked("picker");

  await create(trainer.cookie);
  expect((await post(athlete.cookie, root, form("Private Vorlage"))).status).toBe(303);
  const html = await (await get(trainer.cookie, detail)).text();

  expect(html).toContain('<form class="plan-start plan-sheet">');
  expect(html).toContain('<form class="plan-form plan-sheet" hidden');
  expect(html).not.toContain("Noch nichts geplant");
  expect(html).toContain('"template":"Kraft A/B"');

  const embedded = html
    .split('<script id="plan-data" type="application/json">')[1]
    ?.split("</script>")[0];

  expect(JSON.parse(z.string().parse(embedded))).toMatchObject({
    workouts: plan.workouts,
  });
  expect(html).not.toContain("Private Vorlage");
  expect(html).not.toContain("Wochenübersicht");
  expect(html).toContain('href="/trainer" aria-current="page"');
});
