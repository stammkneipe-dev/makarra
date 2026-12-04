/**
 * Swim pace in minutes per 100 m as "m:ss", e.g. "2:05"; null without a distance. Seconds are
 * rounded to the nearest whole second, so 30 min over 1500 m is "2:00".
 */
export function swimPace(durationMin: number, distanceM: number | null): string | null {
  if (distanceM === null || distanceM <= 0) return null;

  const seconds = Math.round((durationMin * 60 * 100) / distanceM);
  const rest = seconds % 60;

  return String(Math.floor(seconds / 60)) + ":" + String(rest).padStart(2, "0");
}
