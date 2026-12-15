package dev.stammkneipe.makarra.wear

import android.content.Context

/**
 * The `foss` flavor's transport: no Wear OS companion, no Play Services. The phone features
 * work as before; a watch simply never receives a snapshot and never sends commands back.
 */
@Suppress("UNUSED_PARAMETER") // Keeps the play signature; foss builds no client from the context.
fun defaultWatchTransport(context: Context): PhoneWatchLink.Transport = PhoneWatchLink.NoOpTransport
