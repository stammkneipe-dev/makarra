import { applyD1Migrations } from "cloudflare:test";
import { env } from "cloudflare:workers";
import { z } from "zod";

const Tables = z.array(z.object({ name: z.string() }));
const ForeignKeys = z.array(z.object({ child: z.string(), parent: z.string() }));

type ForeignKey = Readonly<z.infer<typeof ForeignKeys>[number]>;

/** Children first: dropping a table checks its foreign keys against the parent tables. */
function dropOrder(tables: readonly string[], keys: readonly ForeignKey[]): readonly string[] {
  if (tables.length === 0) return [];

  const leaves = tables.filter(
    (table) =>
      !keys.some(
        (key) => key.parent === table && key.child !== table && tables.includes(key.child),
      ),
  );

  if (leaves.length === 0) throw new Error(`foreign key cycle among ${tables.join(", ")}`);

  return [
    ...leaves,
    ...dropOrder(
      tables.filter((table) => !leaves.includes(table)),
      keys,
    ),
  ];
}

// Test files share a runtime per worker (`isolate: false` in vitest.config.ts), so each file
// drops what the previous file left in D1 and starts again from the migrated database.
const tables = Tables.parse(
  (
    await env.DB.prepare(
      "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' AND name NOT LIKE '_cf_%'",
    ).all()
  ).results,
);

const keys = ForeignKeys.parse(
  (
    await env.DB.prepare(
      'SELECT m.name AS child, k."table" AS parent FROM sqlite_master AS m, pragma_foreign_key_list(m.name) AS k',
    ).all()
  ).results,
);

const drops = dropOrder(
  tables.map(({ name }) => name),
  keys,
);

if (drops.length > 0)
  await env.DB.batch(drops.map((table) => env.DB.prepare(`DROP TABLE "${table}"`)));

await applyD1Migrations(env.DB, env.TEST_MIGRATIONS);
