package dev.stammkneipe.makarra.network

import kotlinx.serialization.json.Json

/**
 * The one [Json] of the network layer. A field the server adds is ignored (AGENTS.md, architecture
 * rule 6). Nulls and defaults are written, so an encoded model has every key its OpenAPI schema
 * requires; `SerializationRoundTripTest` fails with `explicitNulls = false`. A request body that must
 * leave a field out (a `PATCH`) builds its object in [OkHttpMakarraApi].
 */
val MakarraJson: Json =
    Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
