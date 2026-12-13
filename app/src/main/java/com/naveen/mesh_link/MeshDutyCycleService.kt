package com.naveen.mesh_link

import android.annotation.SuppressLint
import android.app.*
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.*
import android.content.Context
import android.content.Intent
import android.os.*
import android.util.Log
import androidx.core.app.NotificationCompat
import java.util.Random

class MeshDutyCycleService : Service() {

    companion object {
        const val TAG = "MeshLinkRadio"
        const val CHANNEL_ID = "MeshLinkForegroundChannel"

        val MESH_SERVICE_UUID: ParcelUuid =
            ParcelUuid.fromString("0000FE99-0000-1000-8000-00805F9B34FB")

        const val ACTION_SET_NODE_ID = "ACTION_SET_NODE_ID"
        const val ACTION_SEND_ENCRYPTED = "ACTION_SEND_ENCRYPTED"

        const val EVENT_LOG_UPDATE = "EVENT_LOG_UPDATE"
        const val EVENT_RADIO_STATE = "EVENT_RADIO_STATE"
        const val EVENT_LOCKED_PACKET_ARRIVED = "EVENT_LOCKED_PACKET_ARRIVED"

        const val EXTRA_NODE_ID = "EXTRA_NODE_ID"
        const val EXTRA_SRC_ID = "EXTRA_SRC_ID"
        const val EXTRA_DEST_ID = "EXTRA_DEST_ID"
        const val EXTRA_PAYLOAD = "EXTRA_PAYLOAD"
        const val EXTRA_TEXT = "EXTRA_TEXT"
    }

    private var bleScanner: BluetoothLeScanner? = null
    private var bleAdvertiser: BluetoothLeAdvertiser? = null
    private var isExtendedSupported = false
    private val handler = Handler(Looper.getMainLooper())

    private var myNodeId: Byte = 0x01

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(101, buildNotification("IDLE: Low-Power Scan ON | TX OFF"))

        val btManager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val adapter: BluetoothAdapter? = btManager.adapter
        bleScanner = adapter?.bluetoothLeScanner
        bleAdvertiser = adapter?.bluetoothLeAdvertiser
        isExtendedSupported = adapter?.isLeExtendedAdvertisingSupported == true

        startAlwaysOnLowPowerScan()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SET_NODE_ID -> {
                val newId = intent.getIntExtra(EXTRA_NODE_ID, 1).coerceIn(1, 250)
                myNodeId = newId.toByte()
                updateNotification("Node #$myNodeId | IDLE: Low-Power Scan ON")
                emitLog("[SERVICE] Radio active as Node #$myNodeId (BLE 5 Extended: $isExtendedSupported)")
            }

            ACTION_SEND_ENCRYPTED -> {
                val destId = intent.getIntExtra(EXTRA_DEST_ID, 3).toByte()
                val encryptedPayload = intent.getByteArrayExtra(EXTRA_PAYLOAD) ?: return START_STICKY
                val packetId = Random().nextInt()
                RoutingTable.hasSeenPacket(packetId)

                val nextHop = RoutingTable.getNextHop(destId)
                val packet = MeshPacket(packetId, myNodeId, destId, nextHop, hopCount = 0, encryptedPayload)
                val frame = MeshPacket.encode(packet)

                emitLog("[TX] Packet #${packetId and 0xFFFF} -> Dest #$destId | Cipher: ${CryptoVault.toPreviewHex(encryptedPayload)}")
                transmitBurstAndWipe(frame, "Sending to Node #$destId")

                CryptoVault.secureWipe(encryptedPayload)
            }
        }
        return START_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun startAlwaysOnLowPowerScan() {
        if (bleScanner == null) {
            emitRadioState("RADIO: BLUETOOTH OFF (Turn On Bluetooth)")
            emitLog("[ERROR] Bluetooth scanner unavailable. Enable Bluetooth!")
            return
        }

        val filter = ScanFilter.Builder()
            .setServiceUuid(MESH_SERVICE_UUID)
            .build()

        val settingsBuilder = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_POWER)
            .setReportDelay(0)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && isExtendedSupported) {
            settingsBuilder.setLegacy(false)
        }

        bleScanner?.startScan(listOf(filter), settingsBuilder.build(), scanCallback)
        emitRadioState("RADIO: IDLE (Low-Power Scan ON | TX OFF)")
        emitLog("[SCANNER] Continuous hardware-filtered low-power scan started.")
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val rawFrame = result.scanRecord?.getServiceData(MESH_SERVICE_UUID) ?: return
            val packet = MeshPacket.decode(rawFrame) ?: return
            CryptoVault.secureWipe(rawFrame)

            RoutingTable.updateRouteFromIncoming(
                srcNodeId = packet.srcId,
                viaNodeId = RoutingTable.BROADCAST_NEXT_HOP,
                incomingHopCount = packet.hopCount.toInt(),
                rssi = result.rssi
            )

            if (RoutingTable.hasSeenPacket(packet.packetId)) {
                packet.wipePayloadFromRam()
                return
            }

            if (packet.destId == myNodeId) {
                emitLog("[VAULT] Encrypted Packet #${packet.packetId and 0xFFFF} arrived from Node #${packet.srcId} (Hops: ${packet.hopCount})!")
                updateNotification("Node #$myNodeId | LOCKED MSG FROM NODE #${packet.srcId}")

                val lockedIntent = Intent(EVENT_LOCKED_PACKET_ARRIVED).apply {
                    setPackage(packageName)
                    putExtra(EXTRA_SRC_ID, packet.srcId.toInt())
                    putExtra(EXTRA_PAYLOAD, packet.encryptedPayload.copyOf())
                }
                sendBroadcast(lockedIntent)
                packet.wipePayloadFromRam()
                return
            }

            val shouldRelay = (packet.nextHopId == myNodeId || packet.nextHopId == RoutingTable.BROADCAST_NEXT_HOP)
            if (shouldRelay && packet.hopCount.toInt() < RoutingTable.MAX_HOPS) {
                val updatedNextHop = RoutingTable.getNextHop(packet.destId)
                val nextPacket = MeshPacket(
                    packet.packetId,
                    packet.srcId,
                    packet.destId,
                    updatedNextHop,
                    (packet.hopCount + 1).toByte(),
                    packet.encryptedPayload.copyOf()
                )
                val forwardFrame = MeshPacket.encode(nextPacket)
                val backoffMs = RoutingTable.calculateEdgeFirstBackoffMs(result.rssi)

                emitLog("[RELAY] Forwarding #${packet.packetId and 0xFFFF} (Hop ${packet.hopCount + 1}/100) -> Dest #${packet.destId} in ${backoffMs}ms")
                handler.postDelayed({
                    transmitBurstAndWipe(forwardFrame, "Relaying Hop ${packet.hopCount + 1} -> Node #${packet.destId}")
                }, backoffMs)
            }

            packet.wipePayloadFromRam()
        }
    }

    @SuppressLint("MissingPermission")
    private fun transmitBurstAndWipe(frame: ByteArray, label: String) {
        if (bleAdvertiser == null) {
            CryptoVault.secureWipe(frame)
            return
        }

        emitRadioState("RADIO: HIGH-POWER TX BURST ($label)")
        updateNotification("Node #$myNodeId | TX BURST: $label")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && isExtendedSupported) {
            val params = AdvertisingSetParameters.Builder()
                .setLegacyMode(false)
                .setInterval(AdvertisingSetParameters.INTERVAL_LOW)
                .setTxPowerLevel(AdvertisingSetParameters.TX_POWER_HIGH)
                .setConnectable(false)
                .build()

            val data = AdvertiseData.Builder()
                .addServiceUuid(MESH_SERVICE_UUID)
                .addServiceData(MESH_SERVICE_UUID, frame)
                .build()

            val extCallback = object : AdvertisingSetCallback() {}
            bleAdvertiser?.startAdvertisingSet(params, data, null, null, null, extCallback)

            handler.postDelayed({
                bleAdvertiser?.stopAdvertisingSet(extCallback)
                CryptoVault.secureWipe(frame)
                emitLog("[RAM WIPED] TX buffer overwritten (0x00) -> Back to IDLE.")
                emitRadioState("RADIO: IDLE (Low-Power Scan ON | TX OFF)")
                updateNotification("Node #$myNodeId | IDLE: Low-Power Scan ON")
            }, 1200L)
        } else {
            val settings = AdvertiseSettings.Builder()
                .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
                .setConnectable(false)
                .build()

            val data = AdvertiseData.Builder()
                .addServiceUuid(MESH_SERVICE_UUID)
                .addServiceData(MESH_SERVICE_UUID, frame)
                .build()

            val legacyCallback = object : AdvertiseCallback() {}
            bleAdvertiser?.startAdvertising(settings, data, legacyCallback)

            handler.postDelayed({
                bleAdvertiser?.stopAdvertising(legacyCallback)
                CryptoVault.secureWipe(frame)
                emitLog("[RAM WIPED] TX buffer overwritten (0x00) -> Back to IDLE.")
                emitRadioState("RADIO: IDLE (Low-Power Scan ON | TX OFF)")
                updateNotification("Node #$myNodeId | IDLE: Low-Power Scan ON")
            }, 1200L)
        }
    }

    private fun emitLog(msg: String) {
        Log.i(TAG, msg)
        val i = Intent(EVENT_LOG_UPDATE).apply {
            setPackage(packageName)
            putExtra(EXTRA_TEXT, msg)
        }
        sendBroadcast(i)
    }

    private fun emitRadioState(state: String) {
        val i = Intent(EVENT_RADIO_STATE).apply {
            setPackage(packageName)
            putExtra(EXTRA_TEXT, state)
        }
        sendBroadcast(i)
    }

    private fun updateNotification(text: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(101, buildNotification(text))
    }
    private fun buildNotification(text: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("MESH+LINK Emergency Node")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setOngoing(true)
            .build()
    }
    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "MESH+LINK Radio Service", NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }
    @SuppressLint("MissingPermission")
    override fun onDestroy() {
        try {
            bleScanner?.stopScan(scanCallback)
        } catch (_: Exception) {
        }
        handler.removeCallbacksAndMessages(null)
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}