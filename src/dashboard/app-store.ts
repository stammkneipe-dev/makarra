// App Store link and official badge (Laden im App Store). The badge image is Apple's German
// artwork and may only be used to link to the App Store product page.
import { escapeHtml } from "../http";
import { APP_STORE_ID } from "./site";

/** Channels with their own `ct` value, so App Store Connect shows downloads per channel. */
export type CampaignChannel = "website" | "x" | "instagram" | "tiktok";

/**
 * App Store Connect provider token (`pt`). Placeholder until Henry copies it from
 * App Store Connect → App Analytics → Campaigns.
 */
export const APP_STORE_PROVIDER_TOKEN = "";

/** Apple's official German App Store badge. */
export const APP_STORE_BADGE_PATH = "/img/app-store-badge-de.svg";

export function appStoreCampaignUrl(channel: CampaignChannel): string {
  const url = new URL(`https://apps.apple.com/de/app/makarra/id${APP_STORE_ID}`);

  if (APP_STORE_PROVIDER_TOKEN !== "") url.searchParams.set("pt", APP_STORE_PROVIDER_TOKEN);
  url.searchParams.set("ct", channel);
  url.searchParams.set("mt", "8");

  return url.href;
}

/** Official App Store badge link used for the download call to action. */
export function appStoreBadge(channel: CampaignChannel): string {
  return (
    `<a class="store-badge" href="${escapeHtml(appStoreCampaignUrl(channel))}">` +
    `<img src="${APP_STORE_BADGE_PATH}" width="120" height="40" alt="Laden im App Store"></a>`
  );
}

/** Where the download call to action leads. Each kind renders the link Apple allows for it. */
export type DownloadTarget =
  | { readonly kind: "testflight"; readonly url: string }
  | { readonly kind: "app_store"; readonly channel: CampaignChannel };

function testFlightButton(url: string): string {
  return (
    `<a class="button" href="${escapeHtml(url)}">Kostenlos testen (TestFlight)</a>` +
    '<p class="note">Die App ist in der öffentlichen Beta. ' +
    "Du installierst sie über Apples TestFlight-App.</p>"
  );
}

export function downloadCallToAction(target: DownloadTarget): string {
  return target.kind === "testflight"
    ? testFlightButton(target.url)
    : appStoreBadge(target.channel);
}
