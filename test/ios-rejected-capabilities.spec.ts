import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";

const REJECTED_KEY =
  /<key>\s*(?:UIBackgroundModes|com\.apple\.developer\.usernotifications\.time-sensitive)\s*<\/key>/u;

const REJECTED_SETTING =
  /^\s*["']?(?:UIBackgroundModes|INFOPLIST_KEY_UIBackgroundModes|com\.apple\.developer\.usernotifications\.time-sensitive)["']?\s*:/u;

type SourceFile = { readonly file: string; readonly source: string };

function hits(sources: readonly SourceFile[]): string[] {
  const found: string[] = [];

  for (const { file, source } of sources) {
    const declarations = source.replaceAll(/<!--[\s\S]*?-->/gu, (comment: string) =>
      comment.replaceAll(/[^\n]/gu, " "),
    );

    for (const [index, line] of declarations.split("\n").entries())
      if (REJECTED_KEY.test(line) || REJECTED_SETTING.test(line))
        found.push(file + ":" + String(index + 1));
  }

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

  it.each([
    { setting: "UIBackgroundModes: [audio]" },
    { setting: '"UIBackgroundModes": [audio]' },
    { setting: "'UIBackgroundModes': [audio]" },
    { setting: "INFOPLIST_KEY_UIBackgroundModes: audio" },
    { setting: "com.apple.developer.usernotifications.time-sensitive: true" },
  ])("flags XcodeGen setting $setting", ({ setting }: { readonly setting: string }) => {
    expect(
      hits([{ file: "ios/project.yml", source: `info:\n  properties:\n    ${setting}\n` }]),
    ).toEqual(["ios/project.yml:3"]);
  });

  it("ignores XML comments while retaining source line numbers", () => {
    const source = [
      "<!-- <key>UIBackgroundModes</key> -->",
      "<!--",
      "<key>com.apple.developer.usernotifications.time-sensitive</key>",
      "-->",
      "<key>WKBackgroundModes</key>",
      "<key>UIBackgroundModes</key>",
    ].join("\n");

    expect(hits([{ file: "ios/Info.plist", source }])).toEqual(["ios/Info.plist:6"]);
  });
});
