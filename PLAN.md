# Fitness tracker plan

Personal training log for Henry. A Cloudflare Worker stores sessions, sets, and bodyweight in D1. A coach bot reads and writes JSON. Henry opens a small German dashboard in the browser.

This file is the contract for the work. Update the progress checklist in the same commit that finishes a phase.

## Goal

Henry (185 cm, about 75 kg, Germany) starts the gym again in December 2026. He trains upper body two or three times a week and rides an indoor bike on Zwift. The bot logs what he reports, reads history, and suggests the next step (more reps, then more weight). Henry checks the same data on his phone.

Done means all of the following are true:

- `npm test` passes against the Worker and a real local D1, not a hand-rolled fake database.
- Every route in the endpoint list has a test and a `curl` example in `README.md`.
- `GET /openapi.json` returns the same document as the committed `openapi.json`.
- The dashboard is German, usable on a phone, and returns no training data without the dashboard password.
- The API returns no training data without `Authorization: Bearer <API_TOKEN>`.
- `README.md` contains the exact commands to create the D1 database, apply migrations, set secrets, and deploy. This repo does not deploy.

## Progress

- [x] Phase 0. Plan committed
- [ ] Phase 1. Worker scaffold, Wrangler, types
- [ ] Phase 2. Domain functions and their tests
- [ ] Phase 3. D1 migration, CRUD, coach reads, OpenAPI
- [ ] Phase 4. German dashboard
- [ ] Phase 5. README, local smoke test, pull request

## Rigor

The schema and the auth boundary are the parts that are expensive to get wrong after Henry has data. Tests hit the HTTP interface and D1. Pure date, personal-best, progression, and trend math is tested on its own so a SQL change cannot hide a wrong week or a wrong personal best.

An arena of competing designs was not run. Henry already fixed the runtime (Worker, D1, bearer secret, German page, OpenAPI, no deploy). The architect step below compares the two shapes that were still open.

## Architecture

One Worker. [Hono](https://hono.dev/) routes HTTP. [Zod](https://zod.dev/) 4.5 or newer parses JSON and query strings at the route boundary. D1 is the only storage. The dashboard is HTML rendered by the Worker. Charts are inline SVG. There is no frontend build and no client chart library.

```
browser  -- cookie -->  GET /                 --+
bot      -- bearer -->  /api/* and /openapi.json --+--> Hono --> domain (pure) --> D1
```

Domain functions do not import Hono or D1. Route handlers parse input, call the database, then call domain functions. The dashboard uses the same database and domain functions. It does not call the Worker over HTTP.

Non-secret settings live in Wrangler `vars`:

| Var | Value | Meaning |
| --- | --- | --- |
| `ATHLETE_NAME` | `Henry` | Profile name |
| `HEIGHT_CM` | `185` | Profile height |
| `WEEKLY_STRENGTH_TARGET` | `3` | Strength sessions that count as a full week |

Secrets, never committed:

| Secret | Use |
| --- | --- |
| `API_TOKEN` | Bearer token for `/api/*` and `/openapi.json` |
| `DASHBOARD_PASSWORD` | Password for the browser login form |

Local values go in `.dev.vars`, which is gitignored. `.dev.vars.example` lists the names only.

`compatibility_date` is `2026-11-26`. `compatibility_flags` includes `nodejs_compat`. Observability logs and traces are enabled. Binding types come from `wrangler types` into `worker-configuration.d.ts`. Do not hand-write the `Env` bindings. If the installed Wrangler schema has no `secrets.required` field, add only `API_TOKEN` and `DASHBOARD_PASSWORD` in a small ambient declaration. Do not redeclare `DB` or the vars.

### Shape that was rejected

One `sessions` table with a JSON document of exercises and sets. Personal bests and per-exercise history would load every session into the Worker. Editing one set would be a read-modify-write of the whole document. Weekly counts would still need a table scan of the JSON.

A second rejected shape was a `/api/coach/*` tree that repeated `GET /api/sessions` and the exercise reads. The coach uses the same routes as any other client.

A separate single-page app was rejected. It needs a build, and it would put a credential in browser JavaScript.

### Shape that was chosen

Relational tables. A strength session owns exercise entries, and each entry owns sets. A bike session is one row with duration and optional distance and kcal. It has no sets. The API is resource CRUD plus three read models (`history`, `personal-best`, `progression`) and two aggregates (`stats/weeks`, `bodyweight/trend`).

## D1 schema

Migration file: `migrations/0001_init.sql`. End the file with a SQL statement, not a comment. `applyD1Migrations` has failed on a trailing comment.

Foreign keys are declared. Deleting a session deletes its exercise entries and sets. Deleting an exercise that is still referenced fails in the handler with `409` before the database error.

```sql
CREATE TABLE exercises (
  id TEXT PRIMARY KEY,
  name TEXT NOT NULL,
  muscle_group TEXT NOT NULL,
  kind TEXT NOT NULL CHECK (kind IN ('strength', 'bike')),
  created_at TEXT NOT NULL
);

CREATE TABLE sessions (
  id TEXT PRIMARY KEY,
  client_request_id TEXT UNIQUE,
  performed_on TEXT NOT NULL, -- YYYY-MM-DD
  type TEXT NOT NULL CHECK (type IN ('strength', 'bike')),
  notes TEXT,
  duration_min INTEGER,
  distance_km REAL,
  kcal INTEGER,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  CHECK (
    (type = 'strength' AND duration_min IS NULL AND distance_km IS NULL AND kcal IS NULL)
    OR
    (type = 'bike' AND duration_min IS NOT NULL)
  )
);

CREATE TABLE session_exercises (
  id TEXT PRIMARY KEY,
  session_id TEXT NOT NULL REFERENCES sessions(id) ON DELETE CASCADE,
  exercise_id TEXT NOT NULL REFERENCES exercises(id),
  position INTEGER NOT NULL,
  notes TEXT,
  UNIQUE (session_id, position)
);

CREATE TABLE sets (
  id TEXT PRIMARY KEY,
  session_exercise_id TEXT NOT NULL REFERENCES session_exercises(id) ON DELETE CASCADE,
  set_number INTEGER NOT NULL,
  reps INTEGER NOT NULL,
  weight_kg REAL NOT NULL,
  UNIQUE (session_exercise_id, set_number)
);

CREATE TABLE bodyweight (
  id TEXT PRIMARY KEY,
  measured_on TEXT NOT NULL UNIQUE,
  weight_kg REAL NOT NULL,
  notes TEXT,
  created_at TEXT NOT NULL
);

CREATE INDEX idx_sessions_performed_on ON sessions (performed_on);
CREATE INDEX idx_session_exercises_exercise ON session_exercises (exercise_id);
CREATE INDEX idx_sets_entry ON sets (session_exercise_id);
```

`client_request_id` is the idempotency key for session create. The bot may retry a log without duplicating the workout.

The migration seeds the catalog. Ids are stable slugs. Names are German.

| id | name | muscle_group | kind |
| --- | --- | --- | --- |
| bankdruecken | Bankdrücken | chest | strength |
| schraegbankdruecken | Schrägbankdrücken | chest | strength |
| butterfly | Butterfly | chest | strength |
| liegestuetz | Liegestütz | chest | strength |
| klimmzuege | Klimmzüge | back | strength |
| latzug | Latzug | back | strength |
| rudern-kurzhantel | Kurzhantelrudern | back | strength |
| rudern-kabel | Kabelrudern | back | strength |
| schulterdruecken | Schulterdrücken | shoulders | strength |
| seitheben | Seitheben | shoulders | strength |
| frontheben | Frontheben | shoulders | strength |
| bizepscurls | Bizepscurls | arms | strength |
| hammercurls | Hammercurls | arms | strength |
| trizepsdruecken | Trizepsdrücken | arms | strength |
| trizeps-ueberkopf | Trizeps über Kopf | arms | strength |
| unterarmstuetz | Unterarmstütz | core | strength |
| crunches | Crunches | core | strength |
| beinheben | Beinheben | core | strength |
| ergometer | Indoor-Bike (Zwift) | cardio | bike |

Chest, back, shoulders, arms, and core match Henry's split. `ergometer` is a label for the dashboard. Bike sessions do not reference it.

## Domain rules

Dates are calendar dates `YYYY-MM-DD`. They are not instants. Week math uses UTC date parts of that calendar date so a session does not jump weeks because of a timezone. "Today" for the weekly window is the calendar date in `Europe/Berlin`.

An ISO week starts on Monday. `GET /api/stats/weeks` returns the Berlin week that contains today, plus the previous `weeks - 1` weeks. Empty weeks stay in the list. `strength_sessions` counts rows with `type = 'strength'`. `bike_sessions` counts `type = 'bike'`. `met_target` is `strength_sessions >= target`. The default target is `WEEKLY_STRENGTH_TARGET`. A `target` query parameter overrides it for that response only. Bike rides do not count toward the strength target. The dashboard shows them beside it.

Personal best, for one strength exercise, over every logged set:

- `best_weight`. Highest `weight_kg`. Tie breaks on higher `reps`, then later `performed_on`.
- `best_reps`. Highest `reps`. Tie breaks on higher `weight_kg`, then later `performed_on`.
- `best_epley`. Highest Epley estimate `weight_kg * (1 + reps / 30)`, rounded to 2 decimals. Sets with `reps` outside 1..12 are ignored. Tie breaks on later `performed_on`.

Progression reads the latest strength session that contains the exercise. Weights match when they differ by less than `0.001`.

| Latest sets | Suggestion `kind` | Next work |
| --- | --- | --- |
| No history | `no_history` | 3 sets of 8. The bot picks the load. |
| Same weight, every set has at least 12 reps | `add_weight` | Same set count, `weight_kg + 2.5`, 8 reps |
| Same weight, any set has fewer than 12 reps | `add_reps` | Same weight. Each set's next reps is `min(12, reps + 1)` when `reps < 12`, otherwise `reps` |
| Mixed weights | `repeat` | Copy the latest sets. Do not add load or reps |

Bodyweight trend, over points in the window, oldest first:

- `delta_kg` is latest minus the previous point, or null when fewer than two points exist.
- `window_delta_kg` is latest minus the oldest point in the window.
- `slope_kg_per_week` is the least-squares slope of weight against days, times 7, rounded to 3 decimals. Null when fewer than two distinct dates exist.

Validation limits, rejected with `400` and `error.code = "validation"`:

| Field | Rule |
| --- | --- |
| `reps` | integer 1..100 |
| `weight_kg` | number 0..500 |
| `duration_min` | integer 1..600, required for bike |
| `distance_km` | number 0..500 or null |
| `kcal` | integer 0..10000 or null |
| `weight_kg` on a bodyweight row | number 30..300 |
| `notes` | string up to 2000 characters, or null |
| `performed_on`, `measured_on` | `YYYY-MM-DD` |
| `name` | 1..80 characters |
| `muscle_group` | 1..40 characters |
| list `limit` | integer 1..100, default 20 |
| `weeks` on stats | integer 1..52, default 8 |
| `weeks` on trend | integer 1..104, default 26 |

A strength session body must not include `duration_min`, `distance_km`, or `kcal`. A bike session body must not include `exercises`. Changing `type` on an existing session is rejected. A strength exercise cannot be attached to a bike session, and a `kind = 'bike'` exercise cannot be attached to a strength session.

## API surface

Success JSON is the resource, or an object with a named list. Errors are always:

```ts
type ErrorBody = {
  error: {
    code: "unauthorized" | "validation" | "not_found" | "conflict";
    message: string;
    details?: unknown;
  };
};
```

`401` for a missing or wrong bearer token, with the same body either way. `404` for an unknown id. `409` when a bodyweight date already exists, or when deleting an exercise that is still used. `201` on create. A repeated `client_request_id` returns `200` and the existing session, with header `X-Idempotent-Replay: true`.

Ids are `crypto.randomUUID()` except exercise ids, which are slugs. Timestamps are UTC ISO-8601.

### Types

```ts
type DateString = string; // YYYY-MM-DD
type MuscleGroup = "chest" | "back" | "shoulders" | "arms" | "core" | "cardio" | string;

type Exercise = {
  id: string;
  name: string;
  muscle_group: MuscleGroup;
  kind: "strength" | "bike";
  created_at: string;
};

type SetEntry = {
  id: string;
  set_number: number;
  reps: number;
  weight_kg: number;
};

type SessionExercise = {
  id: string;
  exercise_id: string;
  exercise_name: string;
  position: number;
  notes: string | null;
  sets: SetEntry[];
};

type StrengthSession = {
  id: string;
  client_request_id: string | null;
  performed_on: DateString;
  type: "strength";
  notes: string | null;
  exercises: SessionExercise[];
  created_at: string;
  updated_at: string;
};

type BikeSession = {
  id: string;
  client_request_id: string | null;
  performed_on: DateString;
  type: "bike";
  notes: string | null;
  duration_min: number;
  distance_km: number | null;
  kcal: number | null;
  created_at: string;
  updated_at: string;
};

type Session = StrengthSession | BikeSession;

type Bodyweight = {
  id: string;
  measured_on: DateString;
  weight_kg: number;
  notes: string | null;
  created_at: string;
};

type Profile = {
  name: string;
  height_cm: number;
  weekly_strength_target: number;
  latest_bodyweight: { measured_on: DateString; weight_kg: number } | null;
};

type SetSnapshot = {
  weight_kg: number;
  reps: number;
  performed_on: DateString;
  session_id: string;
  set_number: number;
};

type PersonalBest = {
  exercise_id: string;
  best_weight: SetSnapshot | null;
  best_reps: SetSnapshot | null;
  best_epley: (SetSnapshot & { epley_1rm: number }) | null;
};

type Progression =
  | { kind: "no_history"; sets: 3; reps: 8 }
  | { kind: "add_weight"; weight_kg: number; reps: 8; sets: number }
  | { kind: "add_reps"; weight_kg: number; targets: { set_number: number; reps: number }[] }
  | { kind: "repeat"; sets: { set_number: number; reps: number; weight_kg: number }[] };

type WeekStat = {
  week_start: DateString;
  week_end: DateString;
  strength_sessions: number;
  bike_sessions: number;
  met_target: boolean;
};

type WeeksResponse = { target: number; weeks: WeekStat[] };

type TrendPoint = {
  id: string;
  measured_on: DateString;
  weight_kg: number;
  notes: string | null;
};

type TrendResponse = {
  from: DateString;
  to: DateString;
  points: TrendPoint[];
  latest: TrendPoint | null;
  delta_kg: number | null;
  window_delta_kg: number | null;
  slope_kg_per_week: number | null;
};
```

Create bodies omit ids and timestamps. `POST /api/sessions` for strength accepts `exercises: { exercise_id, notes?, sets: { reps, weight_kg }[] }[]`. Set numbers and exercise positions are assigned from 1 in array order.

`PATCH` bodies contain only the fields to change. Omitted fields stay. Explicit `null` clears `notes`, `distance_km`, and `kcal`. `duration_min` cannot be cleared on a bike session.

### Endpoints

Browser, no bearer token:

| Method and path | Behavior |
| --- | --- |
| `GET /login` | Login form. No training data. |
| `POST /login` | Form field `password`. On match, set cookie `ft_session` and redirect to `/`. On failure, `401` and the form again. |
| `POST /logout` | Clear the cookie and redirect to `/login`. |

Cookie value is hex HMAC-SHA256 of the string `dashboard-v1`, keyed by `API_TOKEN`. `HttpOnly`, `SameSite=Lax`, `Path=/`, `Max-Age=2592000`. `Secure` is set only when the request URL is `https:`.

Bearer token required. Compare secrets with SHA-256 digests and `crypto.subtle.timingSafeEqual`. Do not use `===` on the token or the password.

| Method and path | Success |
| --- | --- |
| `GET /openapi.json` | The OpenAPI document |
| `GET /api/health` | `{ "ok": true }` |
| `GET /api/profile` | `Profile` |
| `GET /api/exercises` | `{ "exercises": Exercise[] }` |
| `POST /api/exercises` | `201` `Exercise`. Body `{ id, name, muscle_group, kind }` |
| `GET /api/exercises/:id` | `Exercise` |
| `PATCH /api/exercises/:id` | `Exercise`. `kind` cannot change |
| `DELETE /api/exercises/:id` | `{ "deleted": true, "id": string }` |
| `GET /api/exercises/:id/history?limit=` | `{ "exercise": Exercise, "entries": { session_id, performed_on, sets: SetEntry[] }[] }` newest first. `400` when `kind` is `bike` |
| `GET /api/exercises/:id/personal-best` | `PersonalBest`. `400` when `kind` is `bike` |
| `GET /api/exercises/:id/progression` | `{ "exercise_id": string, "suggestion": Progression }`. `400` when `kind` is `bike` |
| `GET /api/sessions?limit=&type=&before=` | `{ "sessions": Session[] }` newest `performed_on` first. `type` is `strength` or `bike`. `before` is an exclusive `YYYY-MM-DD` |
| `POST /api/sessions` | `201` `Session`, or `200` when `client_request_id` already exists |
| `GET /api/sessions/:id` | `Session` |
| `PATCH /api/sessions/:id` | `Session`. Metadata only. Not exercises |
| `DELETE /api/sessions/:id` | `{ "deleted": true, "id": string }` |
| `POST /api/sessions/:id/exercises` | `201` `SessionExercise`. Body `{ exercise_id, notes?, sets?: { reps, weight_kg }[] }`. `409` when the session is a bike session |
| `PATCH /api/session-exercises/:id` | `SessionExercise`. Body `{ notes?, position?, exercise_id? }` |
| `DELETE /api/session-exercises/:id` | `{ "deleted": true, "id": string }` |
| `POST /api/session-exercises/:id/sets` | `201` `SetEntry`. Body `{ reps, weight_kg }` appends the next `set_number` |
| `PATCH /api/sets/:id` | `SetEntry`. Body `{ reps?, weight_kg? }` |
| `DELETE /api/sets/:id` | `{ "deleted": true, "id": string }` |
| `GET /api/bodyweight?limit=` | `{ "entries": Bodyweight[] }` newest `measured_on` first |
| `POST /api/bodyweight` | `201` `Bodyweight`. `409` when `measured_on` exists. The body includes the existing `id` |
| `GET /api/bodyweight/:id` | `Bodyweight` |
| `PATCH /api/bodyweight/:id` | `Bodyweight` |
| `DELETE /api/bodyweight/:id` | `{ "deleted": true, "id": string }` |
| `GET /api/bodyweight/trend?weeks=` | `TrendResponse` |
| `GET /api/stats/weeks?weeks=&target=` | `WeeksResponse` |

Register `/api/bodyweight/trend` before `/api/bodyweight/:id`.

`openapi.json` in the repo is generated from `src/openapi.ts`. `npm run openapi` rewrites the file. A test fails when the file differs from the generator. The document is OpenAPI 3.1, with `bearerAuth` on every `/api/*` path and on `/openapi.json`. Descriptions are English, because the bot reads them. Dashboard routes are listed as cookie-authenticated HTML.

## Module structure

```
src/index.ts            Worker fetch handler, satisfies ExportedHandler<Env>
src/app.ts              createApp(), route wiring
src/auth.ts             bearer check, password check, cookie sign and verify
src/http.ts             JSON errors, HTML escape
src/schemas.ts          Zod schemas, inferred input types
src/openapi.ts          OpenAPI document builder
src/db/exercises.ts
src/db/sessions.ts
src/db/bodyweight.ts
src/db/stats.ts         load the rows the aggregates need
src/domain/dates.ts     Berlin today, ISO week start and end, week window
src/domain/personal-best.ts
src/domain/progression.ts
src/domain/trend.ts
src/routes/api.ts
src/routes/pages.ts
src/dashboard/html.ts   German page and SVG
migrations/0001_init.sql
openapi.json
test/apply-migrations.ts
test/domain.spec.ts
test/api.spec.ts
test/tsconfig.json
vitest.config.ts
wrangler.jsonc
worker-configuration.d.ts
tsconfig.json
package.json
.dev.vars.example
.gitignore
README.md
decisions.tsv
```

`createApp()` builds a new Hono app per request so bindings stay on the request environment. Do not cache the app or the token at module scope.

Database functions take `D1Database` and return the domain objects above. They do not return raw row bags past the module. A strength session read always includes exercises and sets. A bike session read never includes an `exercises` field.

## Dashboard

`GET /` requires a valid `ft_session` cookie. Otherwise redirect to `/login`.

One page, German, mobile width, no horizontal scroll at 360 px. Sections, top to bottom:

1. This ISO week. Strength count against the target, and the bike count.
2. Last eight weeks. SVG bars for strength sessions. A second small number for bike sessions.
3. Strength progress. A form or links pick an exercise. SVG of the heaviest set's `weight_kg` per session, last 12 sessions, oldest left. Reps of that set are the point label.
4. Bodyweight. SVG of the trend window, plus latest kg and `delta_kg`.
5. Recent sessions. Date, type (Kraft or Rad), and a short line (exercise names, or minutes and optional km and kcal).

Empty sections say that nothing is logged yet. User-supplied notes and names are escaped. The page links to Abmelden, which posts to `/logout`.

## Phases

### Phase 0. Plan

Done when this file is on `cursor/fitness-tracker-0099` and the checklist marks phase 0.

### Phase 1. Scaffold

Add `package.json`, TypeScript, Wrangler, Hono, and Zod. `wrangler.jsonc` names the Worker `fitness-tracker`, binds D1 as `DB`, database name `fitness-tracker`, and a placeholder `database_id` of `00000000-0000-0000-0000-000000000001`. `GET /api/health` returns `401` without the bearer token and `{ "ok": true }` with it.

Verification:

- `npm test` runs one health test through `@cloudflare/vitest-plugin` (Vitest 4.1 or newer).
- `npx wrangler types` has been run and the generated file is committed.
- `npx wrangler deploy --dry-run` bundles the Worker. It may fail on missing Cloudflare credentials. Record the result in `decisions.tsv`. Do not log in and do not deploy.

### Phase 2. Domain

Implement `src/domain/*` and `test/domain.spec.ts` before the routes that use them.

Verification: `npm test` covers a week that crosses a year boundary, each personal-best tie, each progression kind, and a trend slope with a known hand-computed value.

### Phase 3. API

Add the migration, database modules, routes, and OpenAPI generator. Tests use `readD1Migrations` and `applyD1Migrations` as in the [Workers Vitest D1 recipe](https://developers.cloudflare.com/workers/testing/vitest-integration/configuration/). Each test file gets its own D1. Clear session and bodyweight rows in `beforeEach`. Keep the seeded catalog.

Verification:

- `npm test` calls every API route in the endpoint table. Each call checks the status and a field a caller would use.
- A wrong token gets `401`. A strength session with `duration_min` gets `400`. A second bodyweight on the same date gets `409`. A repeated `client_request_id` does not insert a second session.
- `openapi.json` matches `src/openapi.ts`.
- `npx wrangler d1 migrations apply fitness-tracker --local` applies `0001_init.sql`.

### Phase 4. Dashboard

Verification: a test loads `/login` without a cookie and sees the form. `GET /` without a cookie redirects. After `POST /login`, `GET /` contains the German headings, the seeded exercise name, and an `<svg` element. A note containing `<script` is stored and the dashboard response contains the escaped text, not a raw script tag. A wrong password stays on the form and does not set the cookie.

### Phase 5. README and smoke test

`README.md` is German. It is a how-to, not a second design doc. It points here for design. It includes, in order:

1. What the Worker does, in one short section.
2. `npm install`.
3. `npx wrangler d1 create fitness-tracker`, then put the printed id into `database_id`.
4. `npx wrangler d1 migrations apply fitness-tracker --local` and the same command with `--remote`.
5. `npx wrangler secret put API_TOKEN` and `npx wrangler secret put DASHBOARD_PASSWORD`, plus `.dev.vars` for local.
6. `npm test`, `npm run dev`, `npx wrangler deploy`.
7. One `curl` per endpoint, with `$TOKEN` and `$BASE`. State that the local base is `http://127.0.0.1:8787`.

Smoke test against `wrangler dev` after the local migration. Log in, create one strength session, one bike session, and one bodyweight row, then fetch weeks, a personal best, progression, and the dashboard HTML. Stop the dev server when finished.

Verification: the smoke commands return the expected status codes. The checklist in this file is all marked done. `decisions.tsv` has a row for each phase result.

## Open questions

These are settled so the next agent does not stop to ask. Change them only with a new row in `decisions.tsv`.

| Question | Decision |
| --- | --- |
| Should bike rides count toward the weekly target? | No. They are counted and shown separately. |
| German or English exercise names? | German catalog. The bot may add its own slug and name. |
| Who chooses the first weight? | The bot. The API returns `no_history` with 3×8 and does not invent a load. |
| Is `/openapi.json` public? | No. It needs the bearer token. The committed file is how a bot reads the contract without a live call. |
| One secret or two? | Two. The browser password is not the bot token. |
| Deploy now? | No. No Cloudflare credentials in this environment. |
| Custom domain, accounts, or photos? | Out of scope. |

## Local commands the phases share

```sh
npm install
npx wrangler types
npx wrangler d1 migrations apply fitness-tracker --local
npm test
npm run dev
```

Deploy, when Henry has an account:

```sh
npx wrangler d1 create fitness-tracker
npx wrangler d1 migrations apply fitness-tracker --remote
npx wrangler secret put API_TOKEN
npx wrangler secret put DASHBOARD_PASSWORD
npx wrangler deploy
```

`wrangler secret put` reads the secret from the prompt. Do not pass the secret as a command argument.
