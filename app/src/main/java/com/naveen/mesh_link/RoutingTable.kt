package com.naveen.mesh_link

import java.util.Collections
import java.util.LinkedHashMap
import java.util.concurrent.ConcurrentHashMap

/**
 * RoutingTable: Manages 100-node shortest-path hop routing,
 * RSSI edge-first collision backoff, and packet loop prevention.
 * Zero message payloads are ever stored here.
 */
object RoutingTable {

    const val BROADCAST_NEXT_HOP: Byte = 0xFF.toByte()
    const val MAX_HOPS: Int = 100 // 100 hops x 20m = ~2 km chain range
    private const val ROUTE_EXPIRY_MS: Long = 90_000L // Expire stale routes after 90s
    private const val MAX_SEEN_PACKETS: Int = 512

    data class RouteEntry(
        val destNodeId: Byte,
        val nextHopNodeId: Byte,
        val hopCount: Int,
        val lastRssi: Int,
        val updatedAtMs: Long
    )

    // Thread-safe map: TargetNodeID -> Best RouteEntry
    private val routes = ConcurrentHashMap<Byte, RouteEntry>()

    // Thread-safe bounded LRU set of seen Packet IDs (prevents infinite mesh loops)
    private val seenPacketIds: MutableSet<Int> = Collections.newSetFromMap(
        object : LinkedHashMap<Int, Boolean>(MAX_SEEN_PACKETS, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Boolean>?): Boolean {
                return size > MAX_SEEN_PACKETS
            }
        }
    )

    /**
     * Checks and records a Packet ID. Returns true if already processed.
     */
    @Synchronized
    fun hasSeenPacket(packetId: Int): Boolean {
        if (seenPacketIds.contains(packetId)) {
            return true
        }
        seenPacketIds.add(packetId)
        return false
    }

    /**
     * Alias for hasSeenPacket so both PDF references compile seamlessly.
     */
    @Synchronized
    fun isDuplicateAndMark(packetId: Int): Boolean = hasSeenPacket(packetId)

    /**
     * Updates the shortest path to [srcNodeId] whenever a packet is heard.
     */
    fun updateRouteFromIncoming(
        srcNodeId: Byte,
        viaNodeId: Byte,
        incomingHopCount: Int,
        rssi: Int
    ) {
        val newHopCount = incomingHopCount + 1
        if (newHopCount > MAX_HOPS) return

        val now = System.currentTimeMillis()
        val existing = routes[srcNodeId]

        val isExpired = existing == null || (now - existing.updatedAtMs) > ROUTE_EXPIRY_MS
        val isShorter = existing != null && newHopCount < existing.hopCount
        val isBetterSignalSameHops = existing != null &&
                newHopCount == existing.hopCount && rssi > existing.lastRssi

        if (isExpired || isShorter || isBetterSignalSameHops) {
            routes[srcNodeId] = RouteEntry(
                destNodeId = srcNodeId,
                nextHopNodeId = viaNodeId,
                hopCount = newHopCount,
                lastRssi = rssi,
                updatedAtMs = now
            )
        }
    }

    /**
     * Returns the best NextHop Node ID for [destNodeId], or BROADCAST_NEXT_HOP if unknown.
     */
    fun getNextHop(destNodeId: Byte): Byte {
        val entry = routes[destNodeId] ?: return BROADCAST_NEXT_HOP
        if (System.currentTimeMillis() - entry.updatedAtMs > ROUTE_EXPIRY_MS) {
            routes.remove(destNodeId)
            return BROADCAST_NEXT_HOP
        }
        return entry.nextHopNodeId
    }

    /**
     * Edge-First Backoff: Farther nodes (weaker RSSI near -95 dBm) relay FIRST (~5ms),
     * while very close nodes (-45 dBm) wait (~65ms) to avoid radio collisions.
     */
    fun calculateEdgeFirstBackoffMs(rssi: Int): Long {
        val clamped = rssi.coerceIn(-100, -40)
        return ((clamped + 100) * 1.1).toLong()
    }

    /**
     * Returns count of active known nodes in the mesh (for UI status display).
     */
    fun activeNeighborCount(): Int {
        val now = System.currentTimeMillis()
        routes.entries.removeIf { now - it.value.updatedAtMs > ROUTE_EXPIRY_MS }
        return routes.size
    }
}
