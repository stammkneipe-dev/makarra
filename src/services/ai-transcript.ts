/** Live progress for a streamed answer; the JSON path passes none. */
export interface Emit {
  readonly reading: (tool: string) => void;
  readonly delta: (text: string) => void;
}

type Chunk = {
  readonly choices: readonly { readonly delta: { readonly content?: string | null } }[];
};

type Snapshot = {
  readonly choices: readonly { readonly message: { readonly tool_calls?: readonly object[] } }[];
};

/**
 * Everything the client is shown, so `done` and the recorded reply equal the deltas. It drops
 * leading whitespace, holds trailing whitespace until more text follows, and puts a paragraph
 * break between rounds.
 */
export function transcript(emit: Emit | undefined) {
  let shown = "";
  let held = "";
  let gap = false;

  const say = (delta: string) => {
    if (emit === undefined) return;
    const pending = shown.length === 0 ? (held + delta).trimStart() : held + delta;
    const body = pending.trimEnd();

    held = pending.slice(body.length);

    if (body.length === 0) return;
    const out = gap && shown.length > 0 ? "\n\n" + body.trimStart() : body;

    gap = false;
    shown += out;
    emit.delta(out);
  };

  /** A round ended; the next prose starts a new paragraph. */
  const pause = () => {
    gap = true;
    held = "";
  };

  /** Prose streams live until its round shows a tool call; prose after that stays unsaid. */
  const chunk = (next: Chunk, snapshot: Snapshot) => {
    const content = next.choices[0]?.delta.content;
    const calls = snapshot.choices[0]?.message.tool_calls ?? [];

    if (content !== undefined && content !== null && calls.length === 0) say(content);
  };

  const live: Emit | undefined =
    emit === undefined ? undefined : { reading: emit.reading, delta: say };

  /** The reply to return and record: what was streamed, or `text` on the JSON path. */
  const told = (text: string) => (live === undefined ? text : shown);

  return { live, chunk, pause, told };
}

export type Transcript = Readonly<ReturnType<typeof transcript>>;
