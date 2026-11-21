package com.stoneofhope.stoneofhope.data.remote.firestore

import com.stoneofhope.stoneofhope.data.crypto.StoneOfHopeCrypto
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** What the app accepts from `getNoteEncryptionKey`: exactly `{ noteKey: base64 of 32 bytes }`, nothing guessed. */
class CallableNoteKeyProviderTest {
    private val key = ByteArray(StoneOfHopeCrypto.KEY_BYTE_COUNT) { it.toByte() }

    @Test fun aWellFormedResponseGivesTheKey() {
        val data = mapOf("noteKey" to StoneOfHopeCrypto.base64Encode(key), "encVersion" to 1)
        assertArrayEquals(key, CallableNoteKeyProvider.parse(data))
    }

    @Test fun anythingElseIsRefused() {
        val bad = listOf(
            null,
            "not a map",
            emptyMap<String, Any>(),
            mapOf("noteKey" to 5),
            mapOf("noteKey" to "%%% not base64 %%%"),
            mapOf("noteKey" to StoneOfHopeCrypto.base64Encode(ByteArray(16))),
            mapOf("noteKey" to StoneOfHopeCrypto.base64Encode(ByteArray(33))),
        )
        for (data in bad) {
            assertThrows("$data", CallableNoteKeyProvider.InvalidKeyDataException::class.java) { CallableNoteKeyProvider.parse(data) }
        }
    }

    @Test fun theFunctionNameMatchesTheBackend() {
        assertEquals("getNoteEncryptionKey", CallableNoteKeyProvider.FUNCTION_NAME)
    }
}
