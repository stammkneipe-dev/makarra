package dev.stammkneipe.makarra.auth

/**
 * The bearer shapes the worker accepts (`src/bearer.ts`), checked before anything is sent or saved (ADR-023).
 *
 * - `ft_` plus 43 base64url characters: `ApiTokenSchema` in `src/auth.ts`.
 * - A Talos key, `stk_v1_<id>_<check>` in Base58: `talosKeySchema` in `src/talos.ts`, copied exactly. The
 *   worker resolves no other `stk_v1_` string, so a looser shape would only reach the network to get a 401.
 */
object TokenShape {
    private const val BASE58 = "[1-9A-HJ-NP-Za-km-z]"
    private val legacy = Regex("ft_[A-Za-z0-9_-]{43}")
    private val talos = Regex("stk_v1_$BASE58{40,80}_$BASE58{40,50}")

    /** A pasted token, trimmed, when it is either shape. Otherwise null, and no request is made. */
    fun accept(raw: String): String? = raw.trim().takeIf { legacy.matches(it) || talos.matches(it) }

    /** The handoff result for Android, trimmed, only when it is a Talos key (PLAN.md section 10). */
    fun talosKey(raw: String): String? = raw.trim().takeIf { talos.matches(it) }
}
