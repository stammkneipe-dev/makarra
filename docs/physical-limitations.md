# Physical limitations (issue #438)

A user can mark joints or body areas in the profile. New plans, templates and session proposals then
leave out exercises that heavily load a marked area. Existing plans, started workouts and completed
sessions are never changed.

## Profile

`limited_joints` is a JSON array in `profiles` (migration `0048_physical_limitations.sql`), read and
written through `GET /api/profile` and `PATCH /api/profile` and the MCP profile tools. Known ids:

`knee`, `shoulder`, `lower_back`, `hip`, `ankle`, `wrist`, `elbow`, `neck`.

An empty array means no limitation. Unknown ids are dropped when a stored value is read.

## Exercise loads

`src/domain/joint-loads.ts` is the explicit, reviewed map from exercise id to joint load. There is no
guessed load for the whole catalog:

- An exercise **with** a reviewed high load for a marked joint is excluded from a new plan or template
  and from a session proposal.
- An exercise **without** an entry is **not covered**. It is never excluded and never offered as a
  gentler alternative.
- A gentler alternative is only offered when every marked joint has a reviewed **low** load for it.

Current coverage (review basis in the file header):

| Joint  | High load reviewed               | Low load reviewed                                                                             |
| ------ | -------------------------------- | --------------------------------------------------------------------------------------------- |
| knee   | deep squat, lunge, jump families | barbell glute bridge, barbell hip thrust, butt lift bridge, dead bug, single-leg glute bridge |
| others | none                             | none                                                                                          |

Not covered, among others: step-ups, leg press, leg extension, wall sits, and every exercise outside
the squat/lunge/jump families. Marking `shoulder` or `lower_back` is stored and visible to the coach,
but no exercise is excluded for it yet because no load has been reviewed.

## Where it applies

- `POST /api/plans` and the coach plan tools filter exercises; a plan whose exercises all load a
  marked joint is refused with a validation error.
- `POST /api/templates` filters the same way.
- `GET /api/session-proposal` drops excluded exercises and can propose a reviewed alternative.
- `GET /api/exercises/:id/similar` ranks excluded swap candidates last.

The apps show a hint that the filter does not replace medical or physiotherapy advice.
