// The translation work files of issue #52: what a translator reads and fills, and how a filled
// entry turns back into catalog localizations. Shared by scripts/i18n-export.mjs and
// scripts/i18n-import.mjs.
import { LANGUAGES, placeholders } from "./xcstrings.mjs";

export const CHUNK = 150;

/** ios/i18n-pending.json: per catalog, the keys still missing en or es. The coverage test reads it. */
export const PENDING = "i18n-pending.json";

/** A key is done once every language has a translated value; shouldTranslate false needs none. */
export function needsTranslation(entry) {
  return entry.shouldTranslate !== false;
}

function translatedUnit(unit) {
  return unit?.state === "translated" && typeof unit.value === "string" && unit.value !== "";
}

export function isTranslated(entry, language) {
  const localization = entry.localizations?.[language];

  if (localization === undefined) return false;

  if (localization.stringSet !== undefined)
    return (
      localization.stringSet.state === "translated" && localization.stringSet.values.length > 0
    );

  const plural = localization.variations?.plural;

  if (plural !== undefined) return Object.values(plural).every((v) => translatedUnit(v.stringUnit));

  return translatedUnit(localization.stringUnit);
}

/** The German text in the shape the work file uses: a string, { one, other }, or a list of phrases. */
export function sourceText(key, entry) {
  const de = entry.localizations?.de;

  if (de?.stringSet !== undefined) return de.stringSet.values;

  const plural = de?.variations?.plural;

  if (plural !== undefined)
    return Object.fromEntries(Object.entries(plural).map(([k, v]) => [k, v.stringUnit.value]));

  return de?.stringUnit?.value ?? key;
}

export function emptyLike(text) {
  if (Array.isArray(text)) return [];

  if (typeof text === "object") return Object.fromEntries(Object.keys(text).map((k) => [k, ""]));

  return "";
}

function filled(value) {
  if (Array.isArray(value)) return value.length > 0 && value.every((v) => v.trim() !== "");

  if (typeof value === "object" && value !== null)
    return Object.values(value).length > 0 && Object.values(value).every((v) => v.trim() !== "");

  return typeof value === "string" && value.trim() !== "";
}

function texts(value) {
  if (Array.isArray(value)) return value;

  if (typeof value === "object") return Object.values(value);

  return [value];
}

/**
 * Checks one filled translation against the German source: same shape, every placeholder kept.
 * Returns a problem or undefined. An empty value is no problem, just not done yet.
 */
export function problem(item, language) {
  const value = item[language];

  if (!filled(value)) return undefined;

  if (Array.isArray(item.de) !== Array.isArray(value)) return "expected a list of phrases";

  if (!Array.isArray(item.de) && typeof item.de === "object") {
    if (typeof value !== "object") return "expected { one, other }";

    if (value.other === undefined) return "plural needs at least other";
  }

  // App Shortcut phrases must name the app; plural forms may drop the number ("ein Krafttraining").
  const flexible = typeof item.de === "object";
  const wanted = placeholders(texts(item.de)[texts(item.de).length - 1] ?? "").join(" ");

  for (const text of texts(value)) {
    const got = placeholders(text).join(" ");

    if (Array.isArray(item.de) ? !text.includes("${applicationName}") : !flexible && got !== wanted)
      return `placeholders differ: "${text}" has [${got}], German has [${wanted}]`;
  }

  return undefined;
}

/** The catalog localization for a filled value. */
export function localization(value) {
  const unit = (v) => ({ stringUnit: { state: "translated", value: v } });

  if (Array.isArray(value)) return { stringSet: { state: "translated", values: value } };

  if (typeof value === "object")
    return {
      variations: {
        plural: Object.fromEntries(Object.entries(value).map(([k, v]) => [k, unit(v)])),
      },
    };

  return unit(value);
}

export function pendingKeys(catalog) {
  return Object.entries(catalog.strings)
    .filter(([, entry]) => needsTranslation(entry))
    .filter(([, entry]) => LANGUAGES.some((language) => !isTranslated(entry, language)))
    .map(([key]) => key);
}
