package dev.stammkneipe.makarra.network

/**
 * What the app says about itself in `X-Makarra-Client` (ADR-027): `<platform>/<versionName> (<build>)`.
 * The phone sends `android`; the Worker also parses `ios`, `watchos`, and `wearos`, so the watch
 * apps need no new format if they ever call the API directly instead of through the phone.
 */
data class ClientVersion(
    val platform: String,
    val versionName: String,
    val build: String,
) {
    val header: String get() = "$platform/$versionName ($build)"

    companion object {
        fun phone(
            versionName: String,
            build: String,
        ): ClientVersion = ClientVersion("android", versionName, build)
    }
}
