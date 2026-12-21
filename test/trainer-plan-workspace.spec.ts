import { expect, it } from "vitest";
import { z } from "zod";
import { appFetch, loginSessionCookie } from "./auth-flow";
import { shareUser } from "./share-flow";
import { send, createStrength } from "./training-flow";
import { planBody } from "./plan-flow";
import { plansPanel, type PanelPlan } from "../src/dashboard/coach-plans";

const origin = "http://localhost:8787";
const ROOT = "/api/shares/requests";

function browser(cookie: string, path: string, method = "GET", body = "") {
  const headers = {
    Cookie: cookie,
    Origin: origin,
    "Content-Type": body.startsWith("{") ? "application/json" : "application/x-www-form-urlencoded",
  };

  return appFetch(path, body === "" ? { headers, method } : { headers, method, body });
}

async function person(subject: string) {
  const user = await shareUser(subject);
  const cookie = await loginSessionCookie({ subject, email: subject + "@example.com" });

  return { ...user, cookie };
}

async function granted(prefix: string, resources: "plans" | "training") {
  const trainer = await person(prefix + "-trainer");
  const athlete = await person(prefix + "-athlete");
  const response = await browser(trainer.cookie, ROOT, "POST", `{"resources":["${resources}"]}`);

  expect(response.status).toBe(201);
  const link = z.object({ id: z.string(), url: z.string() }).parse(await response.json());
  const code = new URL(link.url).searchParams.get("code") ?? "";
  const accept = `code=${code}&decision=accept&resources=${resources}`;

  expect((await browser(athlete.cookie, "/share/request", "POST", accept)).status).toBe(200);

  return {
    trainer,
    athlete,
    detail: "/trainer/" + athlete.userId,
    root: "/api/users/" + athlete.userId + "/plans",
    webRoot: "/trainer/" + athlete.userId + "/plans",
  };
}

const session = {
  id: "11111111-1111-4111-8111-111111111111",
  planned_on: "2030-02-01",
  title: "Oberkörper A",
  notes: "Leicht halten",
  status: "planned",
  updated_at: "2026-12-20T10:00:00.000Z",
  started_at: null,
  exercises: [
    {
      exercise_id: "barbell-squat",
      exercise_display_name: "Kniebeuge",
      exercise_measure: "reps",
      notes: null,
      superset: null,
      warmup_sets: [],
      sets: [
        {
          reps: 8,
          weight_kg: 40,
          rest_seconds: 90,
          duration_s: null,
          distance_m: null,
          level: null,
        },
      ],
    },
  ],
} satisfies PanelPlan;

function render(plan: PanelPlan) {
  return plansPanel({
    owner: "user-1",
    ownerName: "Lea",
    plans: [plan],
    choices: [{ id: "barbell-squat", name: "Barbell Squat", nameDE: "Kniebeuge", measure: "reps" }],
    today: "2030-01-30",
  });
}

it("renders the multi-exercise editor with the shared search instead of a select", () => {
  const html = render(session);

  expect(html).toContain("Von dir geplant");
  expect(html).toContain("Oberkörper A");
  expect(html).toContain("Kniebeuge");
  expect(html).toContain("Sätze einzeln");
  expect(html).toContain("Übung hinzufügen");
  expect(html).toContain('id="exercise-search"');
  expect(html).toContain('role="combobox"');
  const editor = html.split('<form class="plan-form')[1]?.split("</form>")[0];
  expect(editor).toContain('class="exercise-rows"');
  expect(editor).not.toContain("<select");
  expect(html).not.toContain("<datalist");
});

it("reserves the sticky action bar's height so rows scroll above it", () => {
  const html = render(session);

  expect(html).toContain('<div class="plan-actions-spacer" aria-hidden="true"></div>');
  expect(html).toContain("--plan-bar:72px");
  expect(html).toContain("height:calc(var(--plan-bar) + env(safe-area-inset-bottom) + 8px)");
  expect(html).toContain("scroll-margin-bottom:calc(var(--plan-bar) + 16px)");
  expect(html).toContain("scroll-padding-bottom:calc(var(--plan-bar) + 16px)");
});

it("embeds the plan revision and a German plus English catalog", () => {
  const html = render(session);
  const payload = html.split('<script id="plan-data" type="application/json">').at(1);
  const embedded = z.string().parse(payload);

  const data = z
    .object({
      plans: z.array(
        z.object({
          id: z.string(),
          updated_at: z.string(),
          exercises: z.array(z.object({ sets: z.array(z.object({ reps: z.number() })) })),
        }),
      ),
      catalog: z.array(z.object({ id: z.string(), names: z.array(z.string()) })),
    })
    .parse(JSON.parse(embedded.slice(0, embedded.indexOf("</script>"))));

  expect(data.plans[0]?.updated_at).toBe(session.updated_at);
  expect(data.plans[0]?.exercises[0]?.sets[0]?.reps).toBe(8);
  expect(data.catalog[0]?.names).toContain("kniebeuge");
  expect(data.catalog[0]?.names).toContain("barbell squat");
  expect(html).toContain("expected_updated_at");
});

it("locks a started plan instead of offering a save", () => {
  const html = render({ ...session, started_at: "2026-12-20T10:00:00.000Z" });

  expect(html).toContain("Diese Einheit wurde gestartet");
  expect(html).toContain('class="primary plan-save" disabled');
});

it("ships neither catalog nor plan area without the plans grant", async () => {
  const { trainer, athlete, detail } = await granted("plan-empty", "training");

  await createStrength(athlete.token, "2026-12-10");
  const html = await (await browser(trainer.cookie, detail)).text();

  expect(html).toContain("Wochenübersicht");
  expect(html).not.toContain("Von dir geplant");
  expect(html).not.toContain("Keine Messung");
  expect(html).not.toContain("Kein Trend");
  expect(html).not.toContain('class="plan-start');
  expect(html).not.toContain('id="plan-data"');
  expect(html).not.toContain('id="exercise-search"');
});

it("lists a trainer-authored plan in the editor", async () => {
  const { trainer, detail, root } = await granted("plan-editor", "plans");

  expect((await send(trainer.token, "POST", root, planBody("2030-02-01"))).status).toBe(201);

  const html = await (await browser(trainer.cookie, detail)).text();

  expect(html).toContain("Von dir geplant");
  expect(html).toContain("Oberkörper A");
  expect(html).toContain('id="plan-data"');
  expect(html).toContain('id="exercise-search"');
});

it("reuses the shared search dialog in the template editor", async () => {
  const trainer = await person("template-search");
  const html = await (await browser(trainer.cookie, "/trainer/templates/new")).text();

  expect(html).toContain('id="exercise-search"');
  expect(html).toContain('id="catalog" type="application/json"');
  expect(html).toContain("openExerciseSearch");
  expect(html).not.toContain("<datalist");
});

const PlanWrite = z.object({
  ok: z.literal(true),
  plan: z.object({
    id: z.string(),
    title: z.string(),
    planned_on: z.string(),
    updated_at: z.string(),
    exercises: z.array(
      z.object({
        exercise_id: z.string(),
        sets: z.array(z.object({ reps: z.number(), weight_kg: z.number().nullable() })),
      }),
    ),
  }),
});

const PlanFailure = z.object({
  ok: z.literal(false),
  error: z.object({
    code: z.string(),
    message: z.string(),
    details: z.object({ reason: z.string() }).partial().optional(),
  }),
  submitted: z.object({ definition: z.string() }).partial(),
});

type PlanDefinition = {
  readonly client_request_id?: string;
  readonly planned_on: string;
  readonly title: string;
  readonly notes?: string | null;
  readonly expected_updated_at?: string;
  readonly exercises: readonly {
    readonly exercise_id: string;
    readonly sets: readonly {
      readonly reps?: number;
      readonly weight_kg?: number | null;
      readonly rest_seconds?: number;
    }[];
  }[];
};

function jsonForm(cookie: string, path: string, definition: Readonly<PlanDefinition>) {
  return appFetch(path, {
    method: "POST",
    headers: {
      Cookie: cookie,
      Origin: origin,
      Accept: "application/json",
      "Content-Type": "application/x-www-form-urlencoded",
    },
    body: new URLSearchParams({ definition: JSON.stringify(definition) }).toString(),
  });
}

it("creates and edits one unit through the JSON form", async () => {
  const { trainer, webRoot } = await granted("plan-json", "plans");

  const created = await jsonForm(trainer.cookie, webRoot, {
    client_request_id: "editor-test-1",
    planned_on: "2030-02-01",
    title: "Oberkörper A",
    exercises: [
      { exercise_id: "barbell-squat", sets: [{ reps: 8, weight_kg: 40, rest_seconds: 90 }] },
    ],
  });

  expect(created.status).toBe(201);
  const plan = PlanWrite.parse(await created.json()).plan;

  expect(plan.exercises[0]?.exercise_id).toBe("barbell-squat");

  const edited = await jsonForm(trainer.cookie, webRoot + "/" + plan.id, {
    title: "Oberkörper B",
    planned_on: "2030-02-02",
    notes: "Neu",
    exercises: [
      { exercise_id: "barbell-curl", sets: [{ reps: 10, weight_kg: 12.5, rest_seconds: 60 }] },
    ],
    expected_updated_at: plan.updated_at,
  });

  expect(edited.status).toBe(200);
  const changed = PlanWrite.parse(await edited.json()).plan;

  expect(changed.title).toBe("Oberkörper B");
  expect(changed.exercises[0]?.exercise_id).toBe("barbell-curl");

  const stale = await jsonForm(trainer.cookie, webRoot + "/" + plan.id, {
    title: "Veraltet",
    planned_on: "2030-02-02",
    exercises: [{ exercise_id: "barbell-curl", sets: [{ reps: 1 }] }],
    expected_updated_at: plan.updated_at,
  });

  expect(stale.status).toBe(409);
  const failure = PlanFailure.parse(await stale.json());

  expect(failure.error.details?.reason).toBe("stale");
  expect(failure.submitted.definition).toBeDefined();
});
