import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";

/**
 * D1 records applied files by filename, so two files may share a numeric prefix and still
 * apply. Parallel agents reused 0031 three times and 0050 twice. Those files are already
 * applied remotely and must keep their names. Any new duplicate fails this check.
 */
const APPLIED_DUPLICATES = {
  "0031": ["0031_measurements.sql", "0031_set_types.sql", "0031_workout_import.sql"],
  "0050": ["0050_endurance_plan_authorship.sql", "0050_strava.sql"],
} as const;

const NO_FROZEN_DUPLICATES = {} as const;

const PREFIX = /^(\d{4})_/u;

type AllowedDuplicates = typeof APPLIED_DUPLICATES | typeof NO_FROZEN_DUPLICATES;

function prefixOf(name: string): string | undefined {
  return PREFIX.exec(name)?.[1];
}

function allowedNames(allowed: AllowedDuplicates, prefix: string): readonly string[] | undefined {
  if (prefix === "0031" && "0031" in allowed) return allowed["0031"];

  if (prefix === "0050" && "0050" in allowed) return allowed["0050"];

  return undefined;
}

function unexpectedDuplicates(names: readonly string[], allowed: AllowedDuplicates): string[] {
  const byPrefix = new Map<string, string[]>();

  for (const name of names) {
    const prefix = prefixOf(name);

    if (prefix === undefined) continue;

    const group = byPrefix.get(prefix) ?? [];

    group.push(name);
    byPrefix.set(prefix, group);
  }

  const findings: string[] = [];

  for (const [prefix, group] of byPrefix) {
    if (group.length < 2) continue;

    const frozen = allowedNames(allowed, prefix);
    const sorted = group.toSorted();

    if (frozen !== undefined && sorted.join("\0") === frozen.toSorted().join("\0")) continue;

    findings.push(prefix + ": " + sorted.join(", "));
  }

  return findings.toSorted();
}

describe("D1 migration numbers stay unique", () => {
  it("does not add a second file with an existing numeric prefix", () => {
    expect(
      unexpectedDuplicates(
        env.TEST_MIGRATIONS.map((migration: Readonly<{ name: string }>) => migration.name),
        APPLIED_DUPLICATES,
      ),
      "Give each new migration its own number. List migrations/ and pick the next free prefix. 0031 and 0050 already collided and stay frozen because those files are applied; do not add another 0031_* or 0050_*, and do not reuse any other prefix. AGENTS.md: never double a migration number.",
    ).toEqual([]);
  });

  it("shrunk: flags the second 0050 file added in 5953535c", () => {
    expect(
      unexpectedDuplicates(
        ["0050_endurance_plan_authorship.sql", "0050_strava.sql"],
        NO_FROZEN_DUPLICATES,
      ),
    ).toEqual(["0050: 0050_endurance_plan_authorship.sql, 0050_strava.sql"]);
  });

  it("shrunk: flags the third 0031 file added in e27262ad", () => {
    expect(
      unexpectedDuplicates(
        ["0031_measurements.sql", "0031_set_types.sql", "0031_workout_import.sql"],
        NO_FROZEN_DUPLICATES,
      ),
    ).toEqual(["0031: 0031_measurements.sql, 0031_set_types.sql, 0031_workout_import.sql"]);
  });
});
