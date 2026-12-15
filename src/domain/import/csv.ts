/** One CSV record: its fields in file order, empty fields kept. */
export type CsvRow = readonly string[];

export type CsvResult =
  | { readonly ok: true; readonly rows: readonly CsvRow[] }
  | { readonly ok: false; readonly message: string };

const BOM = "\uFEFF";

/** A line with no fields, e.g. the empty last line of a file that ends with a newline. */
function isBlank(row: readonly string[]): boolean {
  return row.length === 1 && row[0] === "";
}

/**
 * RFC 4180 CSV, hand-written so an import needs no dependency: comma separated, double-quoted
 * fields, "" for a quote inside one, CRLF, LF or CR, and a quoted field may hold commas and line
 * breaks. A leading BOM is dropped and blank lines are skipped. A stray quote mid-field is kept as
 * text, the way spreadsheets write `5'` in a note; an unterminated quote is an error.
 */
export function parseCsv(text: string): CsvResult {
  const rows: string[][] = [];
  let row: string[] = [];
  let field = "";
  let quoted = false;
  let index = text.startsWith(BOM) ? 1 : 0;

  while (index < text.length) {
    const character = text.charAt(index);

    if (quoted) {
      if (character !== '"') {
        field += character;
      } else if (text.charAt(index + 1) === '"') {
        field += '"';
        index += 1;
      } else {
        quoted = false;
      }
    } else if (character === '"' && field === "") {
      quoted = true;
    } else if (character === ",") {
      row.push(field);
      field = "";
    } else if (character === "\r" || character === "\n") {
      if (character === "\r" && text.charAt(index + 1) === "\n") index += 1;
      row.push(field);

      if (!isBlank(row)) rows.push(row);
      row = [];
      field = "";
    } else {
      field += character;
    }

    index += 1;
  }

  if (quoted)
    return { ok: false, message: "Ein Anführungszeichen in der Datei ist nicht geschlossen." };

  if (field !== "" || row.length > 0) {
    row.push(field);

    if (!isBlank(row)) rows.push(row);
  }

  return { ok: true, rows };
}
