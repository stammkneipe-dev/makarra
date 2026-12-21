import { htmlPage } from "../http";
import { siteHeader, type NavLocation } from "./chrome";
import { ACCOUNT_CSS } from "./account-styles";
import { SITE_CSS } from "./styles";

/** Private pages keep htmlPage's noindex metadata and the site's paper palette. */
export function accountPage(title: string, content: string, current?: NavLocation): string {
  return htmlPage(
    title,
    siteHeader("signed_in", current) + '<div class="wrap account">' + content + "</div>",
  ).replace("</head>", `<style>${SITE_CSS}${ACCOUNT_CSS}</style></head>`);
}
