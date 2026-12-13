package com.naveen.mesh_link

import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Arrays
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * CryptoVault: Handles AES-256-GCM authenticated encryption,
 * per-node key derivation, and instant zero-fill RAM wiping.
 */
object CryptoVault {

    private const val AES_KEY_SIZE_BYTES = 32 // 256-bit key
    private const val GCM_NONCE_SIZE_BYTES = 12 // 96-bit random IV/nonce
    private const val GCM_TAG_SIZE_BITS = 128 // 16-byte tamper-proof auth tag

    /**
     * Derives a 256-bit AES key from a Node ID + Secret PIN/Card UID.
     * Both Sender and Receiver derive the exact same key offline without internet.
     */
    fun deriveNodeKey(nodeId: Int, secretPinOrCardId: String): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        val material = "MESH+LINK-NODE-$nodeId-$secretPinOrCardId".toByteArray(Charsets.UTF_8)
        val key = digest.digest(material)
        secureWipe(material)
        return key
    }

    /**
     * Encrypts plaintext into [12-byte Nonce + Ciphertext + 16-byte AuthTag]
     * and immediately wipes the plaintext byte array from RAM.
     */
    fun encryptForNode(
        plaintextBytes: ByteArray,
        targetNodeId: Int,
        recipientSecret: String
    ): ByteArray {
        val keyBytes = deriveNodeKey(targetNodeId, recipientSecret)
        val nonce = ByteArray(GCM_NONCE_SIZE_BYTES)
        SecureRandom().nextBytes(nonce)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val keySpec = SecretKeySpec(keyBytes, "AES")
        val gcmSpec = GCMParameterSpec(GCM_TAG_SIZE_BITS, nonce)

        // Bind targetNodeId as Associated Data so packet cannot be redirected to another node
        val aad = byteArrayOf(targetNodeId.toByte())
        cipher.init(Cipher.ENCRYPT_MODE, keySpec, gcmSpec)
        cipher.updateAAD(aad)

        val ciphertextWithTag = cipher.doFinal(plaintextBytes)

        // Immediately zero-fill sensitive key and plaintext buffers in RAM
        secureWipe(keyBytes)
        secureWipe(plaintextBytes)

        // Pack [Nonce (12B) + CiphertextWithTag]
        val packed = ByteBuffer.allocate(nonce.size + ciphertextWithTag.size)
        packed.put(nonce)
        packed.put(ciphertextWithTag)
        return packed.array()
    }

    /**
     * Decrypts a locked packet ONLY if the provided key matches targetNodeId.
     * Throws AEADBadTagException if wrong key or tampered bytes are used.
     */
    fun decryptPacket(
        packedPayload: ByteArray,
        myNodeId: Int,
        providedSecret: String
    ): String {
        if (packedPayload.size <= GCM_NONCE_SIZE_BYTES + 16) {
            throw IllegalArgumentException("Corrupted or incomplete encrypted packet")
        }

        val buffer = ByteBuffer.wrap(packedPayload)
        val nonce = ByteArray(GCM_NONCE_SIZE_BYTES)
        buffer.get(nonce)

        val ciphertextWithTag = ByteArray(buffer.remaining())
        buffer.get(ciphertextWithTag)

        val keyBytes = deriveNodeKey(myNodeId, providedSecret)
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val keySpec = SecretKeySpec(keyBytes, "AES")
            val gcmSpec = GCMParameterSpec(GCM_TAG_SIZE_BITS, nonce)

            cipher.init(Cipher.DECRYPT_MODE, keySpec, gcmSpec)
            cipher.updateAAD(byteArrayOf(myNodeId.toByte()))

            val decryptedBytes = cipher.doFinal(ciphertextWithTag)
            val result = String(decryptedBytes, Charsets.UTF_8)
            secureWipe(decryptedBytes)
            result
        } finally {
            secureWipe(keyBytes)
        }
    }

    /**
     * Overwrites sensitive byte arrays in volatile RAM with zeros (0x00).
     */
    fun secureWipe(buffer: ByteArray?) {
        if (buffer != null) {
            Arrays.fill(buffer, 0.toByte())
        }
    }

    /**
     * Formats first few bytes as readable hex for the Live X-Ray Log.
     */
    fun toPreviewHex(data: ByteArray, maxBytes: Int = 10): String {
        return data.take(maxBytes).joinToString("") { "%02X".format(it) } + "..."
    }
}
