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

export const ANDROID_TITLE = "Android";

export const ANDROID_TEXT =
  "Makarra gibt es auch für Android. Im Google Play Store läuft gerade der geschlossene Test. " +
  "Daneben kannst du die App über Obtainium installieren oder die APK von GitHub laden.";

export const PLAY_TEST_INTRO = "Im Play Store testen, mit demselben Google-Konto:";

export const PLAY_GROUP_URL = "https://groups.google.com/g/makarra-testers";

export const PLAY_OPT_IN_URL = "https://play.google.com/apps/testing/dev.stammkneipe.makarra";

export const PLAY_STORE_URL =
  "https://play.google.com/store/apps/details?id=dev.stammkneipe.makarra";

export const OBTAINIUM_WATCH_URL =
  "https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22dev.stammkneipe.makarra%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fstammkneipe-dev%2Fmakarra%22%2C%22author%22%3A%22stammkneipe-dev%22%2C%22name%22%3A%22Makarra%22%2C%22additionalSettings%22%3A%22%7B%5C%22apkFilterRegEx%5C%22%3A%5C%22makarra-%5B0-9%5D%2B%5C%5C%5C%5C.%5B0-9%5D%2B%5C%5C%5C%5C.%5B0-9%5D%2B%28-%5B0-9A-Za-z.-%5D%2B%29%3F-play%5C%5C%5C%5C.apk%24%5C%22%2C%5C%22about%5C%22%3A%5C%22Trainingslog%20f%5C%5Cu00fcrs%20Studio%20%5C%5Cu2014%20Konto-Sync%20%5C%5Cu00fcber%20makarra.stammkneipe.dev%2C%20ohne%20Werbung%20und%20ohne%20Tracking%2C%20mit%20Watch-Link.%5C%22%7D%22%7D";

export const OBTAINIUM_FOSS_URL =
  "https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22dev.stammkneipe.makarra%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fstammkneipe-dev%2Fmakarra%22%2C%22author%22%3A%22stammkneipe-dev%22%2C%22name%22%3A%22Makarra%20%28ohne%20Google%29%22%2C%22additionalSettings%22%3A%22%7B%5C%22apkFilterRegEx%5C%22%3A%5C%22makarra-%5B0-9%5D%2B%5C%5C%5C%5C.%5B0-9%5D%2B%5C%5C%5C%5C.%5B0-9%5D%2B%28-%5B0-9A-Za-z.-%5D%2B%29%3F-foss%5C%5C%5C%5C.apk%24%5C%22%2C%5C%22about%5C%22%3A%5C%22Trainingslog%20f%5C%5Cu00fcrs%20Studio%20ohne%20Google-Dienste%20und%20ohne%20Watch-Link%20%5C%5Cu2014%20Konto-Sync%20%5C%5Cu00fcber%20makarra.stammkneipe.dev%2C%20ohne%20Werbung%20und%20ohne%20Tracking.%5C%22%7D%22%7D";

export const GITHUB_RELEASES_URL = "https://github.com/stammkneipe-dev/makarra/releases/latest";
