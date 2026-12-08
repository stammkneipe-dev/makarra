package dev.stammkneipe.makarra.data

import android.content.Context
import android.util.AtomicFile
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * #153 step 1. Robolectric has no AndroidKeyStore, so these tests pass a software AES key into the same
 * [TokenCipher]; the file format and the failure handling are what is under test.
 */
@RunWith(RobolectricTestRunner::class)
class KeystoreTokenStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val path = File(context.noBackupFilesDir, "makarra.token.test").apply { delete() }
    private val key = aesKey()
    private val store = KeystoreTokenStore(AtomicFile(path), TokenCipher { key })

    private val token = "stk_v1_" + "A".repeat(44) + "_" + "B".repeat(44)

    @Test
    fun loadIsNullWithoutAFile() =
        runTest {
            assertNull(store.load())
        }

    @Test
    fun saveThenLoadReturnsTheToken() =
        runTest {
            store.save(token)

            assertEquals(token, store.load())
        }

    @Test
    fun theFileHoldsCiphertextNotTheToken() =
        runTest {
            store.save(token)

            assertFalse(path.readBytes().decodeToString(throwOnInvalidSequence = false).contains("stk_v1_"))
        }

    @Test
    fun saveTwiceKeepsTheLastToken() =
        runTest {
            store.save("ft_" + "a".repeat(43))
            store.save(token)
            store.save(token)

            assertEquals(token, store.load())
        }

    @Test
    fun clearRemovesTheToken() =
        runTest {
            store.save(token)
            store.clear()

            assertNull(store.load())
            assertFalse(path.exists())
        }

    @Test
    fun aTamperedFileLoadsNullAndIsDeleted() =
        runTest {
            store.save(token)
            val bytes = path.readBytes()
            bytes[bytes.size - 1] = (bytes[bytes.size - 1].toInt() xor 1).toByte()
            path.writeBytes(bytes)

            assertNull(store.load())
            assertFalse(path.exists())
        }

    @Test
    fun anotherKeyCannotOpenTheFile() =
        runTest {
            store.save(token)
            val other = KeystoreTokenStore(AtomicFile(path), TokenCipher(::aesKey))

            assertNull(other.load())
        }

    @Test
    fun eachSaveUsesAFreshIv() {
        val cipher = TokenCipher { key }
        val first = cipher.seal(token.encodeToByteArray())
        val second = cipher.seal(token.encodeToByteArray())

        assertFalse(first.contentEquals(second))
        assertTrue(cipher.open(first).contentEquals(token.encodeToByteArray()))
    }

    private companion object {
        fun aesKey(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    }
}
