import { z } from "zod";
import { savedTemplate, templateColumn, type TrainerTemplate } from "../trainer-template-schemas";
import { guardStatements } from "./plan-edits";
import { programStatements, type NewProgram } from "./programs";

const item = z
  .object({ id: z.string(), name: z.string(), name_de: z.string().nullable(), name_en: z.string() })
  .readonly();

export async function trainerCatalog(db: Readonly<D1Database>) {
  const rows = await db
    .prepare(
      "SELECT id,coalesce(name_de,name) AS name,name_de,name AS name_en FROM exercises WHERE user_id IS NULL" +
        " AND archived_at IS NULL AND kind='strength' AND measure='reps' ORDER BY name COLLATE NOCASE,id",
    )
    .all();

  return item.array().parse(rows.results);
}

export async function templatesOf(db: Readonly<D1Database>, owner: string) {
  const rows = await db
    .prepare(
      "SELECT id,definition,updated_at FROM trainer_templates WHERE user_id=? ORDER BY updated_at DESC,id",
    )
    .bind(owner)
    .all();

  return savedTemplate.array().parse(rows.results);
}

export async function ownTemplate(db: Readonly<D1Database>, owner: string, id: string) {
  const row = await db
    .prepare("SELECT id,definition,updated_at FROM trainer_templates WHERE user_id=? AND id=?")
    .bind(owner, id)
    .first();

  return savedTemplate.nullable().parse(row);
}

export async function saveTemplate(
  db: Readonly<D1Database>,
  owner: string,
  definition: TrainerTemplate,
  id?: string,
) {
  const key = id ?? crypto.randomUUID();

  const sql =
    id === undefined
      ? "INSERT INTO trainer_templates (definition,updated_at,user_id,id) VALUES (?,?,?,?)"
      : "UPDATE trainer_templates SET definition=?,updated_at=? WHERE user_id=? AND id=?";

  const result = await db
    .prepare(sql)
    .bind(JSON.stringify(definition), new Date().toISOString(), owner, key)
    .run();

  return result.meta.changes === 1 ? key : null;
}

const pending = z.object({ id: z.uuid(), expires_at: z.string(), title: z.string() }).readonly();

export async function templateLinks(db: Readonly<D1Database>, owner: string, template: string) {
  const rows = await db
    .prepare(
      "SELECT l.id,l.expires_at,json_extract(l.snapshot,'$.title') AS title FROM trainer_template_links l" +
        " JOIN trainer_templates t ON l.template_id=t.id WHERE t.user_id=? AND t.id=? AND l.expires_at>? ORDER BY l.expires_at DESC",
    )
    .bind(owner, template, new Date().toISOString())
    .all();

  return pending.array().parse(rows.results);
}

export async function issueTemplateLink(
  db: Readonly<D1Database>,
  owner: string,
  template: string,
  hash: string,
  expires: string,
) {
  const id = crypto.randomUUID();

  const result = await db
    .prepare(
      "INSERT INTO trainer_template_links (id,template_id,code_hash,snapshot,expires_at)" +
        " SELECT ?,id,?,definition,? FROM trainer_templates WHERE user_id=? AND id=?",
    )
    .bind(id, hash, expires, owner, template)
    .run();

  return result.meta.changes === 1 ? id : null;
}

export async function revokeTemplateLink(db: Readonly<D1Database>, owner: string, id: string) {
  const result = await db
    .prepare(
      "DELETE FROM trainer_template_links WHERE id=? AND template_id IN (SELECT id FROM trainer_templates WHERE user_id=?) RETURNING template_id",
    )
    .bind(id, owner)
    .first();

  return z.object({ template_id: z.uuid() }).nullable().parse(result);
}

const invitation = z
  .object({
    display_name: z.string(),
    snapshot: templateColumn,
    expires_at: z.string(),
  })
  .readonly();

const AVAILABLE =
  " FROM trainer_template_links l JOIN trainer_templates t ON t.id=l.template_id" +
  " JOIN profiles p ON p.user_id=t.user_id WHERE l.code_hash=? AND t.user_id<>? AND l.expires_at>strftime('%Y-%m-%dT%H:%M:%fZ','now')";

export async function templateOffer(db: Readonly<D1Database>, hash: string, recipient: string) {
  const row = await db
    .prepare("SELECT p.display_name,l.snapshot,l.expires_at" + AVAILABLE)
    .bind(hash, recipient)
    .first();

  return invitation.nullable().parse(row);
}

/** Guard and consume the immutable offer in the same transaction as the full program copy. */
export async function importTemplate(
  db: Readonly<D1Database>,
  hash: string,
  program: Readonly<NewProgram>,
) {
  const available = "EXISTS (SELECT 1" + AVAILABLE + ")";

  try {
    await db.batch([
      ...guardStatements(db, program.id, available, [hash, program.userId]),
      db.prepare("DELETE FROM trainer_template_links WHERE code_hash=?").bind(hash),
      ...programStatements(db, program),
    ]);

    return true;
  } catch (error) {
    if (error instanceof Error && error.message.includes("plan_apply_guards.ok")) return false;
    throw error;
  }
}
