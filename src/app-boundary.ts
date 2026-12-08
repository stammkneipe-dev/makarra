import type { Context, ErrorHandler, MiddlewareHandler } from "hono";
import { bodyLimit } from "hono/body-limit";
import { errorBody } from "./http";

/**
 * Request bodies above this are refused before any route reads them. The largest valid body, a
 * session at its Zod caps (50 entries of 110 sets, escaped notes), stays under 1.3 MB.
 */
export const MAX_BODY_BYTES = 2 * 1024 * 1024;

/** validation, not a new code: installed apps decode only the codes they know. */
export const bodyLimited: MiddlewareHandler = bodyLimit({
  maxSize: MAX_BODY_BYTES,
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the onError contract; its Context is a mutable router type that no readonly mapping can express.
  onError: (c: Context) => c.json(errorBody("validation", "Request body is too large."), 413),
});

// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the onError contract; its Context is a mutable router type that no readonly mapping can express.
export const unexpectedFailure: ErrorHandler = (_error, c) =>
  c.json(errorBody("internal", "Unexpected failure."), 500);
