# Makarra for Claude Code

Training log for Claude Code: read your Makarra week, log bodyweight and swims, and create plans, templates and programs — via the Makarra MCP server at `https://makarra.stammkneipe.dev/mcp`.

This plugin is MIT-licensed, like the rest of the Makarra repo.

## Install

Claude Code fetches the marketplace from the public GitHub repository:

```
/plugin marketplace add stammkneipe-dev/makarra
/plugin install makarra@stammkneipe-dev
```

These are Claude Code commands. On claude.ai (web, desktop chat, mobile) there is no `/plugin`; add `https://makarra.stammkneipe.dev/mcp` under Settings → Connectors → Add custom connector instead.

The marketplace manifest lives at the repo root (`.claude-plugin/marketplace.json`) and lists this plugin at `./claude-plugin` — so `/plugin marketplace add stammkneipe-dev/makarra` registers the whole repo as the `stammkneipe-dev` marketplace.

## Sign-in: OAuth (default)

The bundled `.mcp.json` declares the remote Makarra MCP server **without a token**. Claude Code connects with OAuth (dynamic client registration) and opens the Makarra sign-in in your browser on first use. Nothing to configure, no secret in any file.

## Alternative: API token

If your client cannot do OAuth, use a Makarra API token instead:

1. In the Makarra dashboard, create an API token. New tokens start with `stk_v1_…` and are shown **once** — copy it then.
2. Export it as an environment variable: `export MAKARRA_API_TOKEN="stk_v1_…"`
3. Copy `examples/mcp.token.json` over the plugin's `.mcp.json` (or into your own MCP config). It sends the token as `Authorization: Bearer ${MAKARRA_API_TOKEN}` — the placeholder stays in the file, the real token only lives in your environment. Never commit a filled-in token.

## Try it (read-only)

After installing and signing in, try this prompt — it only reads:

> Lies mit den Makarra-Werkzeugen meine Trainingsstatistik dieser Woche. Ändere keine Daten.

## Skills

Three skills ship with the plugin. The text is English (the model answers in the user's language) and is generated from `scripts/plugin-prompts.ts`, the same source as the Cursor and ChatGPT copies. Edit that file; the guard rejects a copy that drifts.

- `wochenauswertung` — weekly stats, target, muscle volume. Read-only.
- `koerpergewicht-schwimmen-loggen` — log a strength session, a weigh-in, or a swim. One weigh-in per day; a second one is refused. Strength sessions and swims are retry-safe with `client_request_id`; a strength session may complete a plan. Nothing deletes a logged session.
- `plan-und-programm-erstellen` — create plans, templates and programs, start a program, delete a plan (with separate confirmation).

## Privacy and terms

- Privacy: https://privacy.stammkneipe.dev/makarra/
- Terms: https://privacy.stammkneipe.dev/nutzungsbedingungen/

## License

MIT — see `LICENSE` in this directory (same text as the repo root license).
