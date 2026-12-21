import type { EnduranceRecipe } from "../endurance-recipe-schemas";

/** The canonical content a client_request_id maps to; unequal on replay means 409. */
export function endurancePlanContent(
  content: Readonly<{
    planned_on: string;
    title: string;
    notes: string | null;
    recipe: EnduranceRecipe;
  }>,
): string {
  return JSON.stringify({
    planned_on: content.planned_on,
    title: content.title,
    notes: content.notes,
    recipe: content.recipe,
  });
}
