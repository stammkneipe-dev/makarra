package dev.stammkneipe.makarra.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import dev.stammkneipe.makarra.model.TokenStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * [TokenStore] as one AES-GCM ciphertext file (ADR-023, #153). The key is `makarra.token` in the
 * AndroidKeyStore and never leaves it. Not Room, not `EncryptedSharedPreferences`.
 *
 * The file is a plain [AtomicFile] in `noBackupFilesDir`, not DataStore: DataStore allows one instance per
 * file and process, which a file this small does not need. A backup would not help either, since the key
 * does not travel to another device.
 *
 * A file that no longer decrypts (the key was invalidated, a torn write) loads as null and is deleted,
 * so the user signs in again. One instance per process; calls on it are serialized.
 */
class KeystoreTokenStore internal constructor(
    private val file: AtomicFile,
    private val cipher: TokenCipher,
) : TokenStore {
    constructor(context: Context) : this(
        AtomicFile(File(context.noBackupFilesDir, FILE_NAME)),
        TokenCipher(::keystoreKey),
    )

    private val lock = Mutex()

    override suspend fun load(): String? =
        io {
            val sealed =
                try {
                    file.readFully()
                } catch (ignored: FileNotFoundException) {
                    // No token was saved, or it was cleared.
                    null
                }
            sealed?.let { bytes ->
                val plain = cipher.open(bytes)
                if (plain == null) file.delete()
                plain?.decodeToString()
            }
        }

    /** Overwrites the stored token, so saving the same token twice is harmless. */
    override suspend fun save(token: String) =
        io {
            val sealed = cipher.seal(token.encodeToByteArray())
            val out = file.startWrite()
            try {
                out.write(sealed)
                file.finishWrite(out)
            } catch (failure: IOException) {
                file.failWrite(out)
                throw failure
            }
        }

    override suspend fun clear() = io { file.delete() }

    private suspend fun <T> io(block: () -> T): T = lock.withLock { withContext(Dispatchers.IO) { block() } }

    private companion object {
        const val FILE_NAME = "makarra.token"
        const val KEY_ALIAS = "makarra.token"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_BITS = 256

        fun keystoreKey(): SecretKey {
            val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            return when (val entry = store.getEntry(KEY_ALIAS, null)) {
                is KeyStore.SecretKeyEntry -> entry.secretKey
                else -> generateKey()
            }
        }

        private fun generateKey(): SecretKey {
            val spec =
                KeyGenParameterSpec
                    .Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(KEY_BITS)
                    .build()
            return KeyGenerator
                .getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
                .apply { init(spec) }
                .generateKey()
        }
    }
}

/**
 * AES-GCM with a fresh IV per [seal]. The sealed form is `[iv length][iv][ciphertext and tag]`.
 * [key] is read on every call; the AndroidKeyStore generates the IV, so it is never passed in.
 */
internal class TokenCipher(
    private val key: () -> SecretKey,
) {
    fun seal(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val iv = cipher.iv
        return byteArrayOf(iv.size.toByte()) + iv + cipher.doFinal(plain)
    }

    /** Null when [sealed] is not this format, or when the key or the tag does not match. */
    fun open(sealed: ByteArray): ByteArray? {
        val ivSize = sealed.firstOrNull()?.toInt() ?: 0
        val bodyStart = 1 + ivSize
        if (ivSize <= 0 || sealed.size <= bodyStart) return null
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, sealed, 1, ivSize))
            cipher.doFinal(sealed, bodyStart, sealed.size - bodyStart)
        } catch (ignored: GeneralSecurityException) {
            // A wrong key or a broken tag: the stored token is unusable, the caller drops it.
            null
        }
    }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
    }
}
