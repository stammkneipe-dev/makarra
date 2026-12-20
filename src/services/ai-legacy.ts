import type { Reply } from "./ai-agent";

/**
 * The JSON path serves iOS 1.5, which only decodes the fixed card kinds: a `tool` card goes out
 * as `note` without `title`; its summary carries the meaning.
 */
export function legacyReply(reply: Reply): Reply {
  if (reply.card?.kind !== "tool") return reply;
  const { title: _title, ...card } = reply.card;

  return { ...reply, card: { ...card, kind: "note" } };
}
