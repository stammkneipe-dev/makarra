import { escapeHtml } from "../http";
import { downloadCallToAction } from "./app-store";
import type { DownloadTarget } from "./app-store";
import { siteFooter, siteHeader } from "./chrome";
import type { Visitor } from "./chrome";
import { jsonLdScript, publicPage, verificationTags } from "./head";
import * as copy from "./landing-content";
import { DOWNLOAD_URL, SITE_ORIGIN, SITE_VERIFICATIONS } from "./site";

const DOWNLOAD: DownloadTarget = { kind: "app_store", channel: "website" };

function screenshot(file: string, alt: string, height: number, loading: "eager" | "lazy"): string {
  return (
    `<img class="shot" src="/img/${file}" width="560" height="${height}" alt="${escapeHtml(alt)}"` +
    ` loading="${loading}"${loading === "eager" ? ' fetchpriority="high"' : ""}>`
  );
}

function heroSection(): string {
  return (
    '<div class="hero"><div><h1>Trainingslog fürs Studio. Kostenlos.</h1>' +
    `<p class="lead">${escapeHtml(copy.HERO_TEXT)}</p>` +
    downloadCallToAction(DOWNLOAD) +
    "</div>" +
    screenshot(
      "training.webp",
      "Laufendes Training mit abgehakten Sätzen und Pause",
      1217,
      "eager",
    ) +
    "</div>"
  );
}

function featureSection(): string {
  const cards = copy.FEATURES.map(
    (feature) =>
      `<div class="card"><h3>${escapeHtml(feature.title)}</h3>` +
      `<p>${escapeHtml(feature.text)}</p></div>`,
  ).join("");

  return (
    '<section aria-labelledby="funktionen"><h2 id="funktionen">Was Makarra kann</h2>' +
    `<p>${escapeHtml(copy.EXERCISE_TEXT)}</p>` +
    `<div class="grid">${cards}</div>` +
    '<div class="shots">' +
    screenshot("planen.webp", "Training planen mit Übungen und Wochentagen", 1217, "lazy") +
    screenshot("progression.webp", "Fortschritt einer Übung mit nächstem Schritt", 594, "lazy") +
    "</div></section>"
  );
}

function textSection(id: string, title: string, text: string): string {
  return (
    `<section aria-labelledby="${id}"><h2 id="${id}">${escapeHtml(title)}</h2>` +
    `<p>${escapeHtml(text)}</p></section>`
  );
}

// Google's brand review reads this: purpose, the shared account and what Google data is used for.
function accountSection(): string {
  return (
    '<section aria-labelledby="konto"><h2 id="konto">' +
    escapeHtml(copy.ACCOUNT_TITLE) +
    "</h2>" +
    `<p>${escapeHtml(copy.ACCOUNT_TEXT)} ` +
    '<a href="https://privacy.stammkneipe.dev/konto/">Mehr zum Konto</a></p>' +
    `<p lang="en">${escapeHtml(copy.ACCOUNT_SUMMARY_EN)}</p></section>`
  );
}

// Android: Play closed test (group first, then opt-in), Obtainium and GitHub. Kept separate from the iOS hero.
function androidSection(): string {
  return (
    '<section aria-labelledby="android"><h2 id="android">' +
    escapeHtml(copy.ANDROID_TITLE) +
    "</h2>" +
    `<p>${escapeHtml(copy.ANDROID_TEXT)}</p>` +
    `<p>${escapeHtml(copy.PLAY_TEST_INTRO)}</p><ol>` +
    `<li><a href="${escapeHtml(copy.PLAY_GROUP_URL)}">Der Gruppe makarra-testers beitreten</a></li>` +
    `<li><a href="${escapeHtml(copy.PLAY_OPT_IN_URL)}">Tester werden</a></li>` +
    `<li><a href="${escapeHtml(copy.PLAY_STORE_URL)}">Im Play Store installieren</a> (nach dem Beitreten kann es ein paar Minuten dauern)</li>` +
    "</ol>" +
    '<div class="android-links">' +
    `<a href="${escapeHtml(copy.OBTAINIUM_WATCH_URL)}">Obtainium – mit Watch</a>` +
    `<a href="${escapeHtml(copy.OBTAINIUM_FOSS_URL)}">Obtainium – ohne Google</a>` +
    `<a href="${escapeHtml(copy.GITHUB_RELEASES_URL)}">GitHub Releases</a>` +
    "</div></section>"
  );
}

function freeSection(): string {
  return (
    '<section aria-labelledby="kostenlos"><div class="card free">' +
    `<h2 id="kostenlos">${escapeHtml(copy.FREE_TITLE)}</h2>` +
    `<p>${escapeHtml(copy.FREE_TEXT)}</p>` +
    downloadCallToAction(DOWNLOAD) +
    "</div></section>"
  );
}

function structuredData(): string {
  return JSON.stringify({
    "@context": "https://schema.org",
    "@type": "MobileApplication",
    name: "Makarra",
    operatingSystem: "iOS",
    applicationCategory: "Health & Fitness",
    inLanguage: "de",
    description: copy.LANDING_DESCRIPTION,
    url: SITE_ORIGIN + "/",
    image: SITE_ORIGIN + "/og.jpg",
    screenshot: [
      SITE_ORIGIN + "/img/training.webp",
      SITE_ORIGIN + "/img/planen.webp",
      SITE_ORIGIN + "/img/progression.webp",
    ],
    author: { "@type": "Person", name: "Henry Sachs", url: SITE_ORIGIN + "/impressum" },
    downloadUrl: DOWNLOAD_URL,
    offers: { "@type": "Offer", price: "0", priceCurrency: "EUR" },
  });
}

export function landingPage(visitor: Visitor): string {
  const body = [
    siteHeader(visitor),
    '<main class="wrap">',
    heroSection(),
    androidSection(),
    featureSection(),
    freeSection(),
    textSection("coach", copy.COACH_TITLE, copy.COACH_TEXT),
    textSection("datenschutz", "Deine Daten", copy.PRIVACY_TEXT + " " + copy.DESIGN_TEXT),
    accountSection(),
    "</main>",
    siteFooter(),
  ].join("");

  return publicPage(
    {
      path: "/",
      title: copy.LANDING_TITLE,
      description: copy.LANDING_DESCRIPTION,
      extraHead: jsonLdScript(structuredData()) + verificationTags(SITE_VERIFICATIONS),
    },
    body,
  );
}
