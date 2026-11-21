package com.stoneofhope.stoneofhope.data.remote.firestore

import com.stoneofhope.stoneofhope.data.crypto.NoteKeyProvider
import com.stoneofhope.stoneofhope.data.crypto.StoneOfHopeCrypto
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.tasks.await

/**
 * The note key comes from the `getNoteEncryptionKey` Cloud Function (iOS `SecureKeyService`): the server reads
 * `private/{uid}/secureKeys/noteKey` — and creates it, atomically, when the account has none yet. The app never
 * touches the `private` collection itself, so the Firestore rules can deny every client access to it.
 */
@Singleton
class CallableNoteKeyProvider @Inject constructor(
    private val bootstrap: FirebaseBootstrap,
) : NoteKeyProvider {

    class InvalidKeyDataException : Exception("getNoteEncryptionKey returned a missing or malformed key")

    override suspend fun fetchOrCreate(ownerUid: String): ByteArray {
        check(bootstrap.auth.currentUser?.uid == ownerUid) { "Not signed in as $ownerUid" }
        val data = bootstrap.functions.getHttpsCallable(FUNCTION_NAME).call().await().data
        return parse(data)
    }

    companion object {
        const val FUNCTION_NAME = "getNoteEncryptionKey"

        /** `{ noteKey: base64 of 32 bytes, encVersion }` — anything else is refused rather than guessed at. */
        fun parse(data: Any?): ByteArray {
            val encoded = (data as? Map<*, *>)?.get("noteKey") as? String ?: throw InvalidKeyDataException()
            val key = try {
                StoneOfHopeCrypto.base64Decode(encoded)
            } catch (e: StoneOfHopeCrypto.CryptoException) {
                throw InvalidKeyDataException()
            }
            if (key.size != StoneOfHopeCrypto.KEY_BYTE_COUNT) throw InvalidKeyDataException()
            return key
        }
    }
}
