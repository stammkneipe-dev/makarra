/**
 * The languages the API accepts for display names (ADR-019). English lives in exercises.name,
 * German in name_de, every other one in exercise_translations; a language without rows falls
 * back to the English name.
 */
export const LOCALES = ["en", "de", "es", "pt", "uk", "ar"] as const;

export type Locale = (typeof LOCALES)[number];

/**
 * The languages that may have rows in exercise_translations. Migration 0021's CHECK still allows
 * only 'es'; Portuguese (pt), Ukrainian (uk) and Arabic (ar) have no catalog rows yet, so a pt, uk
 * or ar request reads none and falls back to the English name (ADR-019, follow-up:
 * data/exercises.pt.json / data/exercises.uk.json / data/exercises.ar.json + a migration widening
 * the CHECK).
 */
export type TranslatedLocale = Exclude<Locale, "en" | "de">;

function supported(tag: string): Locale | undefined {
  const language = tag.trim().toLowerCase().split(/[-_]/u)[0] ?? "";

  return LOCALES.find((locale) => locale === language);
}

type Weighted = { readonly locale: Locale; readonly quality: number; readonly order: number };

function weighted(part: string, order: number): Weighted | undefined {
  const [tag = "", ...params] = part.split(";");
  const locale = supported(tag);

  if (locale === undefined) return undefined;

  const q = params.map((param) => param.trim()).find((param) => param.startsWith("q="));
  const quality = q === undefined ? 1 : Number(q.slice(2));

  return Number.isFinite(quality) && quality > 0 ? { locale, quality, order } : undefined;
}

/** The best supported language of an Accept-Language header (RFC 9110), or undefined. */
export function acceptedLocale(header: string | undefined): Locale | undefined {
  if (header === undefined) return undefined;

  const candidates = header
    .split(",")
    .map((part, order) => weighted(part, order))
    .filter((candidate) => candidate !== undefined);

  candidates.sort((a, b) => b.quality - a.quality || a.order - b.order);

  return candidates[0]?.locale;
}

/** ?locale= wins over Accept-Language; English when neither names a supported language. */
export function requestLocale(query?: string, header?: string): Locale {
  return (query === undefined ? undefined : supported(query)) ?? acceptedLocale(header) ?? "en";
}
