import type { DateString, Weekday } from "../types";

export type WeekSpan = {
  readonly week_start: DateString;
  readonly week_end: DateString;
};

const DAY_MS = 86_400_000;

// getUTCDay counts from Sunday = 0.
const BY_UTC_DAY: readonly Weekday[] = [7, 1, 2, 3, 4, 5, 6];

const ISO_DATE = /^(\d{4})-(\d{2})-(\d{2})$/u;

// en-CA is the locale whose bare date output is already YYYY-MM-DD.
const berlinFormatter = new Intl.DateTimeFormat("en-CA", { timeZone: "Europe/Berlin" });

function parseIsoDate(date: DateString): number {
  const parts = ISO_DATE.exec(date);

  if (parts === null) {
    throw new RangeError(`not a YYYY-MM-DD date: ${date}`);
  }

  const year = Number(parts[1]);
  const month = Number(parts[2]);
  const day = Number(parts[3]);
  const utc = Date.UTC(year, month - 1, day);
  const roundTrip = new Date(utc);

  // Date.UTC normalizes impossible parts (2026-13-01 becomes 2027-01-01), so only a date
  // that survives the round trip is real.
  if (
    roundTrip.getUTCFullYear() !== year ||
    roundTrip.getUTCMonth() !== month - 1 ||
    roundTrip.getUTCDate() !== day
  ) {
    throw new RangeError(`not a calendar date: ${date}`);
  }

  return utc;
}

function formatIsoDate(utc: number): DateString {
  const date = new Date(utc);
  const month = String(date.getUTCMonth() + 1).padStart(2, "0");
  const day = String(date.getUTCDate()).padStart(2, "0");

  return `${date.getUTCFullYear()}-${month}-${day}`;
}

export function berlinToday(now: number): DateString {
  return berlinFormatter.format(new Date(now));
}

export function isoWeekStart(date: DateString): DateString {
  const utc = parseIsoDate(date);

  // getUTCDay counts 0 as Sunday; the ISO week starts on Monday.
  const daysSinceMonday = (new Date(utc).getUTCDay() + 6) % 7;

  return formatIsoDate(utc - daysSinceMonday * DAY_MS);
}

export function isoWeekEnd(date: DateString): DateString {
  return formatIsoDate(parseIsoDate(isoWeekStart(date)) + 6 * DAY_MS);
}

/** ISO weekday of a calendar date: 1 is Monday, 7 is Sunday. */
export function isoWeekday(date: DateString): Weekday {
  return BY_UTC_DAY[new Date(parseIsoDate(date)).getUTCDay()] ?? 7;
}

export function addDays(date: DateString, days: number): DateString {
  return formatIsoDate(parseIsoDate(date) + days * DAY_MS);
}

export function daysBetween(from: DateString, to: DateString): number {
  return (parseIsoDate(to) - parseIsoDate(from)) / DAY_MS;
}

export function weekWindow(today: DateString, weeks: number): WeekSpan[] {
  if (weeks < 1) {
    throw new RangeError(`weeks must be at least 1: ${weeks}`);
  }

  const currentStart = parseIsoDate(isoWeekStart(today));
  const spans: WeekSpan[] = [];

  for (let back = weeks - 1; back >= 0; back -= 1) {
    const start = currentStart - back * 7 * DAY_MS;

    spans.push({
      week_start: formatIsoDate(start),
      week_end: formatIsoDate(start + 6 * DAY_MS),
    });
  }

  return spans;
}
