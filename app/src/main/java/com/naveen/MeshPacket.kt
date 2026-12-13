package com.naveen.mesh_link

import java.nio.ByteBuffer

data class MeshPacket(
    val packetId: Int,
    val srcId: Byte,
    val destId: Byte,
    val nextHopId: Byte,
    val hopCount: Byte,
    val encryptedPayload: ByteArray
) {

    companion object {

        const val HEADER_SIZE = 8

        fun encode(packet: MeshPacket): ByteArray {

            val buffer = ByteBuffer.allocate(
                HEADER_SIZE + packet.encryptedPayload.size
            )

            buffer.putInt(packet.packetId)
            buffer.put(packet.srcId)
            buffer.put(packet.destId)
            buffer.put(packet.nextHopId)
            buffer.put(packet.hopCount)
            buffer.put(packet.encryptedPayload)

            return buffer.array()
        }
        fun decode(rawBytes: ByteArray): MeshPacket? {

    if (rawBytes.size <= HEADER_SIZE) return null

    val buffer = ByteBuffer.wrap(rawBytes)

    val packetId = buffer.int
    val srcId = buffer.get()
    val destId = buffer.get()
    val nextHopId = buffer.get()
    val hopCount = buffer.get()

    val payload = ByteArray(buffer.remaining())
    buffer.get(payload)

    return MeshPacket(
        packetId,
        srcId,
        destId,
        nextHopId,
        hopCount,
        payload
    )
}
    }
    fun nextHopCopy(newNextHopId: Byte): MeshPacket {
    return copy(
        nextHopId = newNextHopId,
        hopCount = (hopCount + 1).toByte(),
        encryptedPayload = encryptedPayload.copyOf()
    )
}
fun wipePayloadFromRam() {
    CryptoVault.secureWipe(encryptedPayload)
}
}
