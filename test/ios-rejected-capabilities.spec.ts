import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";

const REJECTED_KEY =
  /<key>\s*(?:UIBackgroundModes|com\.apple\.developer\.usernotifications\.time-sensitive)\s*<\/key>/u;

const REJECTED_SETTING =
  /^\s*(?:INFOPLIST_KEY_UIBackgroundModes|com\.apple\.developer\.usernotifications\.time-sensitive)\s*:/u;

type SourceFile = { readonly file: string; readonly source: string };

function hits(sources: readonly SourceFile[]): string[] {
  const found: string[] = [];

  for (const { file, source } of sources)
    for (const [index, line] of source.split("\n").entries())
      if (REJECTED_KEY.test(line) || REJECTED_SETTING.test(line))
        found.push(file + ":" + String(index + 1));

  return found;
}

describe("rejected Apple capabilities", () => {
  it("does not declare UIBackgroundModes or time-sensitive notifications", () => {
    expect(
      hits(env.TEST_IOS_CAPABILITY_SOURCES),
      "Do not declare UIBackgroundModes or the time-sensitive notification entitlement. App Review rejected audio background mode (guideline 2.5.4, #205). App Store Connect cannot enable time-sensitive notifications (#47). Use a default notification, and play the gong only in the foreground.",
    ).toEqual([]);
  });

  it("shrunk: flags the UIBackgroundModes key committed before 0f5d52e", () => {
    expect(
      hits([
        {
          file: "ios/Makarra/Support/Info.plist",
          source: "\t<key>UIBackgroundModes</key>\n",
        },
      ]),
      "Do not declare UIBackgroundModes or the time-sensitive notification entitlement. App Review rejected audio background mode (guideline 2.5.4, #205). App Store Connect cannot enable time-sensitive notifications (#47). Use a default notification, and play the gong only in the foreground.",
    ).toEqual(["ios/Makarra/Support/Info.plist:1"]);
  });
});
