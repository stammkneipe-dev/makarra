import { detectSource } from "./columns";
import { parseCsv } from "./csv";
import { parseFitNotes } from "./fitnotes";
import { parseHevy } from "./hevy";
import { parseStrong } from "./strong";
import type { ImportParseResult, ImportSource } from "./types";

/** Reads an export of any supported app: the chosen source, or the one the header names. */
export function parseWorkoutExport(text: string, source?: ImportSource): ImportParseResult {
  const csv = parseCsv(text);

  if (!csv.ok) return { ok: false, message: csv.message };

  const [header] = csv.rows;

  if (header === undefined) return { ok: false, message: "Die Datei ist leer." };

  const chosen = source ?? detectSource(header);

  if (chosen === undefined)
    return {
      ok: false,
      message: "Unbekanntes Format. Makarra liest die CSV-Exporte von Hevy, Strong und FitNotes.",
    };

  if (chosen === "hevy") return parseHevy(csv.rows);

  if (chosen === "strong") return parseStrong(csv.rows);

  return parseFitNotes(csv.rows);
}
