import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { z } from "zod";
import { appFetch, loginSessionCookie } from "./auth-flow";
import { HEVY_CSV, UNTERMINATED_CSV } from "./import-fixtures";

const ORIGIN = "http://localhost:8787";

async function count(sql: string, email: string): Promise<number> {
  const row = await env.DB.prepare(sql).bind(email).first();

  return z.object({ n: z.number() }).parse(row).n;
}

function sessionCount(email: string): Promise<number> {
  return count(
    "SELECT count(*) AS n FROM sessions_data sd JOIN users u ON u.id = sd.user_id WHERE u.email = ?1",
    email,
  );
}

function setCount(email: string): Promise<number> {
  return count(
    "SELECT count(*) AS n FROM sets s JOIN session_exercises se ON se.id = s.session_exercise_id" +
      " JOIN sessions_data sd ON sd.id = se.session_id JOIN users u ON u.id = sd.user_id" +
      " WHERE u.email = ?1",
    email,
  );
}

function importedCount(email: string): Promise<number> {
  return count(
    "SELECT count(*) AS n FROM imported_workouts iw JOIN users u ON u.id = iw.user_id" +
      " WHERE u.email = ?1",
    email,
  );
}

function post(
  path: string,
  session: string,
  fields: readonly (readonly [string, string])[],
): Promise<Response> {
  const body = new URLSearchParams();

  for (const [key, value] of fields) body.set(key, value);

  return appFetch(path, {
    method: "POST",
    headers: {
      Cookie: session,
      Origin: ORIGIN,
      "content-type": "application/x-www-form-urlencoded",
    },
    body: body.toString(),
  });
}

function batchOf(html: string): string {
  return /name="batch" value="([^"]+)"/u.exec(html)?.[1] ?? "";
}

const MAPPED_UNICORN = "map:" + encodeURIComponent("Unicorn Press");

async function signedIn(subject: string): Promise<{ email: string; session: string }> {
  const email = subject + "@example.com";

  return {
    email,
    session: await loginSessionCookie({ subject, email }),
  };
}

async function reviewOf(session: string): Promise<string> {
  const preview = await post("/import/preview", session, [["csv", HEVY_CSV]]);

  expect(preview.status).toBe(200);

  return preview.text();
}

async function importOnce(email: string, session: string): Promise<void> {
  const review = await reviewOf(session);

  const commit = await post("/import/commit", session, [
    ["batch", batchOf(review)],
    ["action", "import"],
    [MAPPED_UNICORN, "Barbell Squat"],
  ]);

  expect(commit.status).toBe(200);
  expect(await commit.text()).toContain("Import fertig");
  expect(await sessionCount(email)).toBe(2);
}

describe("workout import", () => {
  it("imports a Hevy file into two sessions with their sets", async () => {
    const { email, session } = await signedIn("import-once");

    await importOnce(email, session);

    // "Running" is no catalog name, so its one set is skipped: 2 squat + 1 plank + 1 mapped + 2 row.
    expect(await setCount(email)).toBe(6);
    expect(await importedCount(email)).toBe(2);
  });

  it("skips a file it imported before", async () => {
    const { email, session } = await signedIn("import-twice");

    await importOnce(email, session);

    const reviewAgain = await reviewOf(session);

    expect(reviewAgain).toContain("<dt>Bereits importiert</dt><dd>2</dd>");

    const commitAgain = await post("/import/commit", session, [
      ["batch", batchOf(reviewAgain)],
      ["action", "import"],
    ]);

    expect(await commitAgain.text()).toContain("2 Einheiten waren schon importiert");
    expect(await sessionCount(email)).toBe(2);
    expect(await importedCount(email)).toBe(2);
  });
});

describe("workout import review", () => {
  it("asks again for a chosen name the catalog does not know", async () => {
    const { email, session } = await signedIn("import-unknown");
    const batch = batchOf(await reviewOf(session));

    const refused = await post("/import/commit", session, [
      ["batch", batch],
      ["action", "import"],
      [MAPPED_UNICORN, "No Such Exercise"],
    ]);

    expect(refused.status).toBe(400);
    expect(await refused.text()).toContain("Diese Übungen kennt der Katalog nicht");
    expect(await sessionCount(email)).toBe(0);

    const accepted = await post("/import/commit", session, [
      ["batch", batch],
      ["action", "import"],
      [MAPPED_UNICORN, "Plank"],
    ]);

    expect(accepted.status).toBe(200);
    expect(await sessionCount(email)).toBe(2);
  });

  it("cancels a batch without importing it", async () => {
    const { email, session } = await signedIn("import-cancel");
    const batch = batchOf(await reviewOf(session));

    const cancelled = await post("/import/commit", session, [
      ["batch", batch],
      ["action", "cancel"],
    ]);

    expect(cancelled.status).toBe(302);
    expect(await sessionCount(email)).toBe(0);
  });
});

describe("workout import batch cap", () => {
  it("keeps one open batch per user and commits the latest", async () => {
    const { email, session } = await signedIn("import-batch-cap");
    const first = batchOf(await reviewOf(session));
    await reviewOf(session);
    const latest = batchOf(await reviewOf(session));

    expect(
      await count(
        "SELECT count(*) AS n FROM import_batches ib JOIN users u ON u.id = ib.user_id" +
          " WHERE u.email = ?1",
        email,
      ),
    ).toBe(1);

    const stale = await post("/import/commit", session, [
      ["batch", first],
      ["action", "import"],
      [MAPPED_UNICORN, "Barbell Squat"],
    ]);

    expect(stale.status).toBe(400);
    expect(await sessionCount(email)).toBe(0);

    const commit = await post("/import/commit", session, [
      ["batch", latest],
      ["action", "import"],
      [MAPPED_UNICORN, "Barbell Squat"],
    ]);

    expect(commit.status).toBe(200);
    expect(await sessionCount(email)).toBe(2);
  });
});

describe("workout import access", () => {
  it("refuses a write without the same origin", async () => {
    const { session } = await signedIn("import-csrf");
    const body = "csv=" + encodeURIComponent(HEVY_CSV);
    const headers = { Cookie: session, "content-type": "application/x-www-form-urlencoded" };

    const missing = await appFetch("/import/preview", { method: "POST", headers, body });

    const foreign = await appFetch("/import/preview", {
      method: "POST",
      headers: { ...headers, Origin: "https://evil.example" },
      body,
    });

    expect(missing.status).toBe(403);
    expect(foreign.status).toBe(403);
  });

  it("sends a signed-out visitor to the login", async () => {
    const page = await appFetch("/import");

    expect(page.status).toBe(302);
    expect(page.headers.get("location")).toBe("/login");
  });
});

describe("workout import file handling", () => {
  it("refuses a file above the import limit", async () => {
    const { session } = await signedIn("import-big");

    const response = await post("/import/preview", session, [["csv", "a".repeat(1024 * 1024 + 1)]]);

    expect(response.status).toBe(413);
  });

  it("refuses malformed CSV with a readable message", async () => {
    const { session } = await signedIn("import-broken");

    const response = await post("/import/preview", session, [["csv", UNTERMINATED_CSV]]);

    expect(response.status).toBe(400);
    expect(await response.text()).toContain("Anführungszeichen");
  });

  it("reads a multipart file upload", async () => {
    const { session } = await signedIn("import-file");
    const form = new FormData();

    form.set("file", new File([HEVY_CSV], "workouts.csv", { type: "text/csv" }));

    const response = await appFetch("/import/preview", {
      method: "POST",
      headers: { Cookie: session, Origin: ORIGIN },
      body: form,
    });

    expect(response.status).toBe(200);
    expect(await response.text()).toContain("Import prüfen");
  });
});
