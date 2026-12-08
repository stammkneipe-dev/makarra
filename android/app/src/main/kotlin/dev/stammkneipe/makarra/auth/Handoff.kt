package dev.stammkneipe.makarra.auth

import android.net.Uri

/**
 * The browser login (ADR-023): a Custom Tab on the worker's OIDC start, then `makarra://auth/finish?code=…`
 * back into the app. The code is single-use and good for 60 seconds; it is never logged.
 */
object Handoff {
    const val SCHEME = "makarra"
    const val HOST = "auth"
    const val PATH = "/finish"

    /** `{base}/auth/oidc/ory/start?client=android`. [baseUrl] has no trailing slash. */
    fun startUrl(baseUrl: String): String = "${baseUrl.trimEnd('/')}/auth/oidc/ory/start?client=android"

    /** The `code` of `makarra://auth/finish?code=…`; null for any other URI or an empty code. */
    fun codeFrom(uri: Uri): String? =
        uri
            .takeIf { it.scheme == SCHEME && it.host == HOST && it.path == PATH }
            ?.getQueryParameter("code")
            ?.takeIf { it.isNotBlank() }
}
