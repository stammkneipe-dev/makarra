// German copy of the landing page. Every claim matches a feature the iOS app ships today.

export interface Feature {
  readonly title: string;
  readonly text: string;
}

export const LANDING_TITLE = "Makarra – kostenlose Trainings-App fürs Fitnessstudio";

export const LANDING_DESCRIPTION =
  "Gym Tracker kostenlos fürs iPhone: Sätze abhaken, Pausentimer mit Gong, " +
  "Trainingspläne mit mitwachsenden Gewichten und Fortschritt pro Übung. Ohne Abo, ohne Werbung.";

export const HERO_TEXT =
  "Die iPhone-App für dein Training im Gym. Du hakst Sätze ab, die Pause läuft von selbst, " +
  "und du siehst bei jeder Übung, was als Nächstes dran ist.";

export const FEATURES: readonly Feature[] = [
  {
    title: "Sätze abhaken, Pause läuft",
    text:
      "Nach jedem Satz startet der Pausentimer. Am Ende kommen Gong und Vibration, im Training " +
      "auch bei gesperrtem iPhone. Musik wird kurz leiser. Die Pause steht in der Dynamic Island.",
  },
  {
    title: "Pläne, die mitwachsen",
    text:
      "Starte mit Vorlagen wie Ganzkörper A oder Beine, wiederhole dein letztes Training oder " +
      "lege feste Wochentage an. Die Gewichte folgen deiner letzten Einheit, wenn du willst.",
  },
  {
    title: "Fortschritt pro Übung",
    text:
      "Für jede Übung siehst du den Trend, deine Bestleistung und den nächsten Schritt, " +
      "etwa „62,5 kg halten, +1 WH bis 12“. Dazu die letzten 8 Wochen gegen dein Wochenziel.",
  },
  {
    title: "Ehrlicher Verlauf",
    text:
      "Jedes Training lässt sich nachträglich korrigieren. Geänderte Einträge tragen " +
      "„bearbeitet am …“, damit der Verlauf stimmt.",
  },
  {
    title: "Fotos zum Teilen",
    text:
      "Leg deine Übungen, eine Bestleistung oder die Woche als Overlay über ein eigenes Foto, " +
      "als Story oder Feed-Bild. Das Foto bleibt auf deinem iPhone.",
  },
  {
    title: "Apple Health, Widgets, Siri",
    text:
      "Trainings und Körpergewicht laufen nach Apple Health. Widgets, ein Button im " +
      "Kontrollzentrum und Siri starten dein Training.",
  },
];

export const EXERCISE_TEXT =
  "Über 700 Übungen auf Deutsch, mit Anleitung und Bildern. Dazu Aufwärmen auf Rudergerät, " +
  "Rad, Laufband, Crosstrainer, Stepper oder mit dem Springseil.";

export const FREE_TITLE = "Kostenlos, ohne Abo, ohne Werbung";

export const FREE_TEXT =
  "Andere Apps verlangen für Trainingspläne, Statistiken oder den Pausentimer ein Abo. " +
  "In Makarra ist alles enthalten. Es gibt keine Bezahlschranke und keine Werbung. " +
  "Eine Trainingsplan-App ohne Abo, die du einfach benutzt.";

export const COACH_TITLE = "Eigener Coach, wenn du willst";

export const COACH_TEXT =
  "Optional bekommt dein Coach oder ein KI-Agent einen persönlichen Zugang. Er liest dein " +
  "Training und kann Pläne anlegen. Agenten wie Claude oder Grok verbinden sich per MCP unter " +
  "makarra.stammkneipe.dev/mcp. Ohne Coach funktioniert die App genauso.";

export const PRIVACY_TEXT =
  "Kein Tracking, keine Werbe-IDs. Anmeldung per Code an deine E-Mail. Export und " +
  "Kontolöschung findest du in der App.";

export const DESIGN_TEXT = "Ruhiges Papier-Design mit Dunkelmodus, großer Schrift und VoiceOver.";
