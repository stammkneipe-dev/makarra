# Makarra for ChatGPT

Public-directory package source. Uses the existing remote MCP server with OAuth dynamic client registration. No credentials belong in this directory.

## Release blockers

- Icons: `assets/logo.png` (512 px) and `assets/icon.png` (48 px), with dark variants, all from `brand/`. Check them in the dashboard preview.
- Verify all listing URLs and privacy coverage for AI processing.
- Verify live OAuth, tool discovery and tool annotations; execute review cases with a dedicated test account. All cases currently not run.
- Confirm verified publisher, countries and commerce declaration; record and host a real demo.
- Package this directory alone as a ZIP after validation. Do not include reviewer credentials.

The skill text is generated from `scripts/plugin-prompts.ts` (the same source as the Cursor and Claude skills). Do not edit the `SKILL.md` copies. Confirmation instructions are model guidance, not a server-side authorization boundary.
