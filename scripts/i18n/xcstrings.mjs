// Reads and writes String Catalogs (.xcstrings) byte for byte the way Xcode and xcstringstool do,
// so a merged catalog stays stable under ios/scripts/strings-sync.sh --check (issue #52).
import { readFileSync, writeFileSync } from "node:fs";

export const LANGUAGES = ["en", "es", "pt", "uk", "ar"];

/** The catalogs a translator fills, relative to ios/. */
export const CATALOGS = [
  "Shared/Localizable.xcstrings",
  "Makarra/Resources/AppShortcuts.xcstrings",
  "Makarra/Support/InfoPlist.xcstrings",
  "MakarraWatch/Support/InfoPlist.xcstrings",
];

export function readCatalog(path) {
  return JSON.parse(readFileSync(path, "utf8"));
}

export function writeCatalog(path, catalog) {
  writeFileSync(path, format(catalog, ""));
}

function byCodePoint(a, b) {
  const x = [...a];
  const y = [...b];

  for (let i = 0; i < Math.min(x.length, y.length); i += 1) {
    const d = (x[i]?.codePointAt(0) ?? 0) - (y[i]?.codePointAt(0) ?? 0);

    if (d !== 0) return d;
  }

  return x.length - y.length;
}

function format(value, indent) {
  const inner = indent + "  ";

  if (Array.isArray(value)) {
    if (value.length === 0) return "[\n\n" + indent + "]";

    return "[\n" + value.map((v) => inner + format(v, inner)).join(",\n") + "\n" + indent + "]";
  }

  if (value !== null && typeof value === "object") {
    const keys = Object.keys(value).sort(byCodePoint);

    if (keys.length === 0) return "{\n\n" + indent + "}";

    const rows = keys.map((k) => inner + JSON.stringify(k) + " : " + format(value[k], inner));

    return "{\n" + rows.join(",\n") + "\n" + indent + "}";
  }

  return JSON.stringify(value);
}

/** Every %@, %lld, %1$@ … and ${name} in a text, sorted, for comparing translations to the source. */
export function placeholders(text) {
  const plain = text.replaceAll("%%", "");
  const found = [
    ...plain.matchAll(/%(?:\d+\$)?(?:#@\w+@|ll?d|l?f|@|d|u)/gu),
    ...plain.matchAll(/\$\{\w+\}/gu),
  ];

  return found.map((m) => m[0].replace(/^%\d+\$/u, "%")).sort();
}
