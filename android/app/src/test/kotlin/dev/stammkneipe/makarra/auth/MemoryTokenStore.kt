package dev.stammkneipe.makarra.auth

import dev.stammkneipe.makarra.model.TokenStore

/** Test only (#152): a [TokenStore] in memory. [saves] counts writes. */
class MemoryTokenStore(
    var token: String? = null,
) : TokenStore {
    var saves = 0
        private set

    override suspend fun load(): String? = token

    override suspend fun save(token: String) {
        saves += 1
        this.token = token
    }

    override suspend fun clear() {
        token = null
    }
}
