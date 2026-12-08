package dev.stammkneipe.makarra.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Deletes everything the database holds: the draft, the outbox, and every mirror table (PLAN.md section 10,
 * sign-out). The token is not in the database; the caller clears the [dev.stammkneipe.makarra.model.TokenStore].
 */
suspend fun MakarraDatabase.wipe() = withContext(Dispatchers.IO) { clearAllTables() }
