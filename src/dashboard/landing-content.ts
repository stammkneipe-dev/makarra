// German copy of the landing page. Every claim matches a feature the iOS app ships today.

export interface Feature {
  readonly title: string;
  readonly text: string;
}

export const LANDING_TITLE = "Makarra: kostenlose Trainings-App fürs Fitnessstudio";

export const LANDING_DESCRIPTION =
  "Kostenloser Gym Tracker fürs iPhone. Sätze abhaken, Pausentimer mit Gong, " +
  "Pläne mit mitwachsenden Gewichten, Fortschritt pro Übung. Ohne Abo, ohne Werbung.";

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
  "Optional legst du unter Einstellungen einen API-Token an. Damit kann dein Coach oder ein " +
  "eigener Agent dein Training lesen und Pläne anlegen. Ohne Token funktioniert die App genauso.";

export const PRIVACY_TEXT =
  "Kein Tracking, keine Werbe-IDs. Export und Kontolöschung findest du in der App.";

export const ACCOUNT_TITLE = "Ein Konto für alle stammkneipe.dev-Apps";

export const ACCOUNT_TEXT =
  "Makarra gehört zu stammkneipe.dev, einer kleinen Sammlung kostenloser Apps von Henry Sachs: " +
  "Makarra, Alderra und Fennra. Du meldest dich einmal mit Apple oder Google an und nutzt " +
  "dasselbe Konto in jeder App. Die Anmeldung läuft über Ory, selbst betrieben unter " +
  "auth.stammkneipe.dev. Von Google kommen nur Name und E-Mail-Adresse, und nur für dein Konto.";

export const ACCOUNT_SUMMARY_EN =
  "Makarra is a free strength-training log for iPhone, part of stammkneipe.dev with Alderra and " +
  "Fennra. Sign in with Apple or Google creates one shared account through Ory, self-hosted at " +
  "auth.stammkneipe.dev. We receive only your name and email address and use them only for your " +
  "account. Makarra does not access other Google services, does not generate images with AI, and " +
  "does not share or sell your data.";

export const DESIGN_TEXT = "Ruhiges Papier-Design mit Dunkelmodus, großer Schrift und VoiceOver.";
