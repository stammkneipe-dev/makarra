import { WorkerEntrypoint } from "cloudflare:workers";

/**
 * Ory Keto for the tests, behind the gate double in test/identity-gate.ts, for exactly the OPL in
 * identity/config/keto/namespaces.ts: `view` on MakarraTrainingLog and MakarraBodyweight is a
 * direct `viewers` tuple, no subject sets. Read API: check and list; write API: put and delete
 * by query, as Keto's REST API takes them.
 *
 * Auxiliary Workers load plain JavaScript without module resolution, so this file imports nothing
 * beyond the runtime.
 */

interface Tuple {
  readonly namespace: string;
  readonly object: string;
  readonly relation: string;
  readonly subject_id: string;
}

type TupleField = keyof Tuple;

const FIELDS: readonly TupleField[] = ["namespace", "object", "relation", "subject_id"];

const NAMESPACES: ReadonlySet<string> = new Set([
  "MakarraTrainingLog",
  "MakarraBodyweight",
  "MakarraPlans",
]);

const tuples: Tuple[] = [];

function matches(tuple: Readonly<Tuple>, params: Readonly<URLSearchParams>): boolean {
  for (const name of FIELDS) {
    const wanted = params.get(name);

    if (wanted !== null && wanted !== tuple[name]) return false;
  }

  return true;
}

function badRequest(message: string): Response {
  return Response.json({ error: { code: 400, message } }, { status: 400 });
}

function check(params: Readonly<URLSearchParams>): Response {
  const plans = params.get("namespace") === "MakarraPlans";

  if (params.get("relation") !== (plans ? "edit" : "view"))
    return Response.json({ allowed: false });

  const viewer = new URLSearchParams(params);
  viewer.set("relation", plans ? "editors" : "viewers");

  for (const tuple of tuples) if (matches(tuple, viewer)) return Response.json({ allowed: true });

  return Response.json({ allowed: false });
}

function listed(params: Readonly<URLSearchParams>): Response {
  if (params.get("namespace") === null) return badRequest("namespace is required");

  const found: Tuple[] = [];

  for (const tuple of tuples) if (matches(tuple, params)) found.push(tuple);

  return Response.json({ relation_tuples: found, next_page_token: "" });
}

async function put(text: string): Promise<Response> {
  let tuple: Tuple;

  try {
    tuple = await new Response(text).json<Tuple>();
  } catch {
    return badRequest("invalid JSON");
  }

  if (
    !NAMESPACES.has(tuple.namespace) ||
    tuple.relation !== (tuple.namespace === "MakarraPlans" ? "editors" : "viewers")
  )
    return badRequest("unknown namespace or relation");

  const exact = new URLSearchParams();

  for (const name of FIELDS) exact.set(name, tuple[name]);

  if (!tuples.some((existing) => matches(existing, exact)))
    tuples.push({
      namespace: tuple.namespace,
      object: tuple.object,
      relation: tuple.relation,
      subject_id: tuple.subject_id,
    });

  return Response.json(tuple, { status: 201 });
}

function remove(params: Readonly<URLSearchParams>): Response {
  if (params.get("namespace") === null) return badRequest("namespace is required");

  for (let index = tuples.length - 1; index >= 0; index -= 1) {
    const tuple = tuples[index];

    if (tuple !== undefined && matches(tuple, params)) tuples.splice(index, 1);
  }

  return new Response(null, { status: 204 });
}

export class KetoDouble extends WorkerEntrypoint {
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the Workers runtime hands the entrypoint its mutable native Request.
  public override async fetch(request: Request): Promise<Response> {
    const url = new URL(request.url);

    if (request.method === "PUT") return put(await request.text());

    if (request.method === "DELETE") return remove(url.searchParams);

    if (url.pathname.startsWith("/relation-tuples/check")) return check(url.searchParams);

    return listed(url.searchParams);
  }
}
