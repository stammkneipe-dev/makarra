package dev.stammkneipe.makarra.wear

import android.content.Context

// Suppression: the signature must match the play flavor's, which builds a client from the context.

/**
 * The `foss` flavor's transport: no Wear OS companion, no Play Services. The phone features
 * work as before; a watch simply never receives a snapshot and never sends commands back.
 */
@Suppress("UNUSED_PARAMETER")
fun defaultWatchTransport(context: Context): PhoneWatchLink.Transport = PhoneWatchLink.NoOpTransport
