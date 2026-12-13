// Facts about the public site and the iOS app that every public page shares.

export const SITE_ORIGIN = "https://makarra.stammkneipe.dev";

/** App Store Connect app id. Safari's Smart App Banner shows nothing until the app is live. */
export const APP_STORE_ID = "6841664338";

/**
 * Where every download button points. While the app is in public beta this is the TestFlight
 * invite. Once the app is live on the App Store, this becomes `appStoreCampaignUrl("website")`, and
 * the button switches to `appStoreBadge` (Apple's guidelines reserve the badge for App Store links).
 */
export const DOWNLOAD_URL = "https://testflight.apple.com/join/Rd5jsHt7";

export const PRIVACY_URL = "https://privacy.stammkneipe.dev/makarra/";

export const SUPPORT_URL = "https://privacy.stammkneipe.dev/makarra/support/";

export const SUPPORT_EMAIL = "support@stammkneipe.dev";

/** Pages on this host that the sitemap lists. /datenschutz and /support redirect off-host. */
export const SITEMAP_PATHS: readonly string[] = ["/", "/impressum", "/mcp-setup"];

export interface SiteVerification {
  readonly name: string;
  readonly content: string;
}

/**
 * Meta tags that prove ownership to search consoles, rendered on the landing page only. Empty until
 * Henry creates the accounts, for example
 * `{ name: "google-site-verification", content: "…" }` or `{ name: "msvalidate.01", content: "…" }`.
 */
export const SITE_VERIFICATIONS: readonly SiteVerification[] = [];
