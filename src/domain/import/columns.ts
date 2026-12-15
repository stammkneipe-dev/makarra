import type { CsvRow } from "./csv";
import type { ImportSource } from "./types";

/** Headers differ in case and stray spaces between exports; matching folds both. */
function normalizeHeader(value: string): string {
  return value.trim().toLowerCase().replaceAll(/\s+/gu, " ");
}

/** The index of a column by header name, or undefined when the file has no such column. */
export function headerIndex(header: readonly string[], name: string): number | undefined {
  const wanted = normalizeHeader(name);
  const index = header.findIndex((column) => normalizeHeader(column) === wanted);

  return index < 0 ? undefined : index;
}

/** The first of several accepted spellings, e.g. Weight and Weight (kg) in two Strong versions. */
export function firstColumn(
  header: readonly string[],
  ...names: readonly string[]
): number | undefined {
  for (const name of names) {
    const index = headerIndex(header, name);

    if (index !== undefined) return index;
  }

  return undefined;
}

export function cell(row: CsvRow, index: number | undefined): string {
  return index === undefined ? "" : (row[index] ?? "");
}

/**
 * A number as the export writes it: "60", "62.5", "62,5", "1 234". An empty or unreadable cell is
 * undefined, so a caller can tell "no weight" from "0 kg".
 */
export function numberOf(raw: string): number | undefined {
  const cleaned = raw.trim().replaceAll(/\s/gu, "");

  if (cleaned === "") return undefined;

  const normalized = cleaned.includes(",") ? cleaned.replace(",", ".") : cleaned;
  const value = Number(normalized);

  return Number.isFinite(value) ? value : undefined;
}

/** A positive count from a cell, or undefined; "0 reps" is no set. */
export function positiveNumberOf(raw: string): number | undefined {
  const value = numberOf(raw);

  return value === undefined || value <= 0 ? undefined : value;
}

/**
 * The day of a source timestamp as YYYY-MM-DD: "2024-01-15 18:30:00", "2024-01-15T18:30:00Z",
 * "2024-01-15". Only a real calendar day is accepted.
 */
export function dayOf(raw: string): string | undefined {
  const match = /^(\d{4})-(\d{2})-(\d{2})/u.exec(raw.trim());

  if (match === null) return undefined;

  const [, yearText = "", monthText = "", dayText = ""] = match;
  const year = Number(yearText);
  const month = Number(monthText);
  const day = Number(dayText);
  const date = new Date(Date.UTC(year, month - 1, day));

  if (
    date.getUTCFullYear() !== year ||
    date.getUTCMonth() !== month - 1 ||
    date.getUTCDate() !== day
  )
    return undefined;

  return yearText + "-" + monthText + "-" + dayText;
}

/** A distance cell in metres, rounded; a source that writes km or miles says so here. */
export function distanceMetres(raw: string, unit: "km" | "mi" | "m"): number | null {
  const value = numberOf(raw);

  if (value === undefined) return null;

  if (unit === "km") return Math.round(value * 1000);

  if (unit === "mi") return Math.round(value * 1609.344);

  return Math.round(value);
}

/** "1:05:30", "5:30", or "30" as seconds. */
export function secondsOf(raw: string): number | undefined {
  const parts = raw.trim().split(":");

  if (parts.length > 3) return undefined;

  let total = 0;

  for (const part of parts) {
    const value = numberOf(part);

    if (value === undefined || value < 0) return undefined;

    total = total * 60 + value;
  }

  return total;
}

/**
 * Which export a header belongs to. Hevy and Strong share exercise names but not their columns;
 * FitNotes has Weight (kg) like a new Strong export, its Category tells them apart.
 */
export function detectSource(header: readonly string[]): ImportSource | undefined {
  if (headerIndex(header, "exercise_title") !== undefined) return "hevy";

  if (
    headerIndex(header, "exercise name") !== undefined &&
    headerIndex(header, "set order") !== undefined
  )
    return "strong";

  if (
    headerIndex(header, "exercise") !== undefined &&
    headerIndex(header, "category") !== undefined
  )
    return "fitnotes";

  return undefined;
}
