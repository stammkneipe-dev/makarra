import { expect, it } from "vitest";
import {
  exerciseSearchKey,
  exerciseSearchMatches,
  searchEntry,
} from "../src/dashboard/exercise-search";

function entry(name: string, nameDE: string | null) {
  return searchEntry({ id: "exercise-1", name, nameDE, measure: "reps" });
}

function matches(name: string, nameDE: string | null, query: string) {
  return exerciseSearchMatches(entry(name, nameDE).haystack, exerciseSearchKey(query));
}

it("folds German spelling, accents and punctuation like the app", () => {
  expect(exerciseSearchKey("Bankdrücken")).toBe("bankdruecken");
  expect(exerciseSearchKey("Bankdruecken")).toBe("bankdruecken");
  expect(exerciseSearchKey("Kurzhantel-Seitheben")).toBe("kurzhantel seitheben");
  expect(exerciseSearchKey("Seitenheben")).toBe("seitheben");
  expect(exerciseSearchKey("Kniebeugen")).toBe("kniebeuge");
});

it("matches the German and English names, every word in any order", () => {
  expect(matches("Plank", "Unterarmstütz", "plank")).toBe(true);
  expect(matches("Plank", "Unterarmstütz", "unterarm")).toBe(true);
  expect(matches("Bench Press", "Bankdrücken", "bankdruecken")).toBe(true);
  expect(matches("Bench Press", "Bankdrücken", "bank drücken")).toBe(true);
  expect(matches("Bench Press", "Bankdrücken", "drücken bank")).toBe(true);
  expect(matches("Bench Press", "Bankdrücken", "kabel")).toBe(false);
});

it("matches compounds and gym spellings", () => {
  expect(matches("Cable Row", "Rudern am Kabelzug", "rudern kabel")).toBe(true);
  expect(matches("Lateral Raise", "Seitheben", "seitenheben")).toBe(true);
  expect(matches("Hanging Leg Raise", "Klimmzüge", "klimmzuege")).toBe(true);
});
