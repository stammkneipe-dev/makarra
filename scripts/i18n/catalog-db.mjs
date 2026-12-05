// Applies every migration in migrations/ to an in-memory SQLite database with node:sqlite (Node's
// built-in module, no dependency). Rehearses a new migration on the whole chain and reads the
// seeded catalog for the translation scripts (issue #52). D1 runs each migration file as one
// transaction with foreign keys on; this does the same and runs foreign_key_check after each file.
import { readdirSync, readFileSync } from "node:fs";
import { DatabaseSync } from "node:sqlite";

const MIGRATIONS = new URL("../../migrations/", import.meta.url);

export function migratedCatalog() {
  const db = new DatabaseSync(":memory:");

  db.exec("PRAGMA foreign_keys = ON");

  const files = readdirSync(MIGRATIONS)
    .filter((name) => name.endsWith(".sql"))
    .sort();

  for (const name of files) {
    db.exec("BEGIN");

    try {
      db.exec(readFileSync(new URL(name, MIGRATIONS), "utf8"));
      db.exec("COMMIT");
    } catch (error) {
      db.exec("ROLLBACK");
      throw new Error(`${name}: ${error.message}`, { cause: error });
    }

    const broken = db.prepare("PRAGMA foreign_key_check").all();

    if (broken.length > 0)
      throw new Error(`${name}: foreign_key_check found ${broken.length} rows`);
  }

  return { db, files };
}

/** The global catalog rows with both languages of the migrations, ordered by id. */
export function catalogRows(db) {
  return db
    .prepare(
      "SELECT id, name, name_de, instructions, instructions_de FROM exercises" +
        " WHERE user_id IS NULL ORDER BY id",
    )
    .all()
    .map((row) => ({
      id: row.id,
      name: row.name,
      name_de: row.name_de,
      instructions: JSON.parse(row.instructions),
      instructions_de: JSON.parse(row.instructions_de),
    }));
}
