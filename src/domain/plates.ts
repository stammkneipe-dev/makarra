/** Plate denominations in kg, largest first (ADR-029). */
export const ALL_PLATES_KG: readonly number[] = [25, 20, 15, 10, 5, 2.5, 1.25];

export type PlatesPerSide =
  | { readonly kind: "exact"; readonly perSide: readonly number[] }
  | {
      readonly kind: "nearest";
      readonly perSide: readonly number[];
      readonly loadKg: number;
      /** Signed difference: reachable load minus target. */
      readonly deltaKg: number;
    }
  | { readonly kind: "belowBar" }
  | { readonly kind: "noPlates" };

function grams(kg: number): number {
  return Math.round(kg * 1000);
}

/**
 * Plates for one side, greedy largest first (ADR-029). Works in whole grams, so
 * 0.1 kg steps cannot drift. Unknown or duplicate enabled plates are ignored.
 * Unreachable targets report the greedy load or, when the smallest plate lands
 * closer, that load plus one smallest plate; ties stay below the target.
 */
export function platesPerSide(
  targetKg: number,
  barKg: number,
  enabledPlates: readonly number[],
): PlatesPerSide {
  const targetG = grams(targetKg);
  const barG = grams(barKg);

  if (!Number.isFinite(targetG) || !Number.isFinite(barG) || targetG < barG) {
    return { kind: "belowBar" };
  }

  const enabled = new Set(enabledPlates.map(grams));
  const platesG = ALL_PLATES_KG.map(grams).filter((plate) => enabled.has(plate));
  const perSideG = (targetG - barG) / 2;

  if (perSideG === 0) return { kind: "exact", perSide: [] };
  if (platesG.length === 0) return { kind: "noPlates" };

  const perSide: number[] = [];
  let remainingG = perSideG;

  for (const plateG of platesG) {
    const count = Math.floor(remainingG / plateG);

    for (let i = 0; i < count; i += 1) perSide.push(plateG / 1000);
    remainingG -= count * plateG;
  }

  if (remainingG === 0) return { kind: "exact", perSide };

  const smallestG = platesG[platesG.length - 1];

  if (smallestG === undefined) return { kind: "noPlates" };

  const above = remainingG * 2 > smallestG;
  const chosenG = perSideG - remainingG + (above ? smallestG : 0);
  const chosen =
    above ? [...perSide, smallestG / 1000].sort((a, b) => b - a) : perSide;
  const loadG = barG + chosenG * 2;

  return {
    kind: "nearest",
    perSide: chosen,
    loadKg: loadG / 1000,
    deltaKg: (loadG - targetG) / 1000,
  };
}
