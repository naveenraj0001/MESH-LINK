package com.naveen.mesh_link

import android.Manifest
import android.annotation.SuppressLint
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var tvRadioState: TextView
    private lateinit var tvVaultStatus: TextView
    private lateinit var tvDecryptedMessage: TextView
    private lateinit var tvLiveLog: TextView
    private lateinit var logScrollView: ScrollView
    private lateinit var etMyNodeId: EditText
    private lateinit var etTargetNodeId: EditText
    private lateinit var etSecretMessage: EditText
    private lateinit var etVaultPin: EditText
    private lateinit var ivMeshLogo: ImageView

    private lateinit var voiceManager: AlertVoiceManager
    private var myNodeId: Int = 1

    private var lockedPacketPayload: ByteArray? = null
    private var lockedPacketSenderId: Int = -1

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results.values.all { it }) {
            startMeshService()
        } else {
            tvRadioState.text = "RADIO: PERMISSIONS DENIED"
            appendLog("[ERROR] Please allow Bluetooth & Location permissions.")
        }
    }

    private val meshEventReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                MeshDutyCycleService.EVENT_LOG_UPDATE -> {
                    val line = intent.getStringExtra(MeshDutyCycleService.EXTRA_TEXT) ?: return
                    appendLog(line)
                }
                MeshDutyCycleService.EVENT_RADIO_STATE -> {
                    val state = intent.getStringExtra(MeshDutyCycleService.EXTRA_TEXT) ?: return
                    tvRadioState.text = state
                    if (state.contains("BURST")) {
                        MeshAnimator.pulseRadioBurst(tvRadioState)
                        MeshAnimator.pulseRadioBurst(ivMeshLogo)
                    }
                }
                MeshDutyCycleService.EVENT_LOCKED_PACKET_ARRIVED -> {
                    lockedPacketSenderId = intent.getIntExtra(MeshDutyCycleService.EXTRA_SRC_ID, -1)
                    lockedPacketPayload = intent.getByteArrayExtra(MeshDutyCycleService.EXTRA_PAYLOAD)
                    tvVaultStatus.text = "STATUS: LOCKED MESSAGE FROM NODE #$lockedPacketSenderId"
                    tvDecryptedMessage.text = "Decrypted Message: [LOCKED — Enter PIN to View]"
                    MeshAnimator.flashVaultCard(tvVaultStatus)
                    Toast.makeText(this@MainActivity, "Encrypted Alert Arrived!", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        ivMeshLogo = findViewById(R.id.ivMeshLogo)
        tvRadioState = findViewById(R.id.tvRadioState)
        tvVaultStatus = findViewById(R.id.tvVaultStatus)
        tvDecryptedMessage = findViewById(R.id.tvDecryptedMessage)
        tvLiveLog = findViewById(R.id.tvLiveLog)
        logScrollView = findViewById(R.id.logScrollView)
        etMyNodeId = findViewById(R.id.etMyNodeId)
        etTargetNodeId = findViewById(R.id.etTargetNodeId)
        etSecretMessage = findViewById(R.id.etSecretMessage)
        etVaultPin = findViewById(R.id.etVaultPin)

        // Allow smooth independent finger scrolling inside the log box
        logScrollView.setOnTouchListener { view, event ->
            view.parent.requestDisallowInterceptTouchEvent(true)
            if ((event.action and android.view.MotionEvent.ACTION_MASK) == android.view.MotionEvent.ACTION_UP) {
                view.parent.requestDisallowInterceptTouchEvent(false)
            }
            false
        }


        voiceManager = AlertVoiceManager(this) { logMsg ->
            appendLog(logMsg)
        }

        // 1. ACTIVATE NODE
        findViewById<Button>(R.id.btnSetNode).setOnClickListener {
            myNodeId = etMyNodeId.text.toString().toIntOrNull()?.coerceIn(1, 250) ?: 1
            startMeshService()
            Toast.makeText(this, "Activated Node #$myNodeId", Toast.LENGTH_SHORT).show()
        }

        // 2. DEACTIVATE NODE (Stops background radio & foreground service completely)
        findViewById<Button>(R.id.btnDeactivateNode).setOnClickListener {
            stopService(Intent(this, MeshDutyCycleService::class.java))
            tvRadioState.text = "RADIO: DEACTIVATED (OFF | 0 mA)"
            appendLog("[SERVICE] Radio & background service deactivated by user.")
            Toast.makeText(this, "Mesh Radio Deactivated", Toast.LENGTH_SHORT).show()
        }

        // 3. CLEAR LOG
        findViewById<Button>(R.id.btnClearLog).setOnClickListener {
            tvLiveLog.text = "[LOG CLEARED]\n"
        }

        // 4. ENCRYPT & BURST TRANSMIT
        findViewById<Button>(R.id.btnSendEncrypted).setOnClickListener {
            val targetId = etTargetNodeId.text.toString().toIntOrNull()?.coerceIn(1, 250) ?: 3
            val msg = etSecretMessage.text.toString().trim()
            if (msg.isEmpty()) {
                Toast.makeText(this, "Enter an emergency message first", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            val sharedSecret = etVaultPin.text.toString().ifBlank { "1234" }
            val plainBytes = msg.toByteArray(Charsets.UTF_8)
            val encryptedBytes = CryptoVault.encryptForNode(plainBytes, targetId, sharedSecret)

            etSecretMessage.text.clear()

            val sendIntent = Intent(this, MeshDutyCycleService::class.java).apply {
                action = MeshDutyCycleService.ACTION_SEND_ENCRYPTED
                putExtra(MeshDutyCycleService.EXTRA_DEST_ID, targetId)
                putExtra(MeshDutyCycleService.EXTRA_PAYLOAD, encryptedBytes)
            }
            ContextCompat.startForegroundService(this, sendIntent)
        }

        // 5. UNLOCK VAULT, DISPLAY MESSAGE & SPEAK
        findViewById<Button>(R.id.btnUnlockAndSpeak).setOnClickListener {
            val payload = lockedPacketPayload
            if (payload == null) {
                Toast.makeText(this, "No locked packet in vault yet", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            val pin = etVaultPin.text.toString().ifBlank { "1234" }
            try {
                val decryptedText = CryptoVault.decryptPacket(payload, myNodeId, pin)
                tvVaultStatus.text = "STATUS: UNLOCKED (From Node #$lockedPacketSenderId)"
                tvDecryptedMessage.text = "FROM NODE #$lockedPacketSenderId:\n$decryptedText"
                MeshAnimator.flashVaultCard(tvDecryptedMessage)
                appendLog("[VAULT] Decrypted successfully -> Speaking aloud.")
                voiceManager.announceEmergencyMessage(lockedPacketSenderId, decryptedText)

                CryptoVault.secureWipe(lockedPacketPayload)
                lockedPacketPayload = null
            } catch (e: Exception) {
                tvVaultStatus.text = "STATUS: ACCESS DENIED (Wrong Key)"
                MeshAnimator.shakeOnWrongKey(etVaultPin)
                voiceManager.playAccessDeniedTone()
                appendLog("[SECURITY] Decryption failed! Wrong key or tampered packet.")
            }
        }

        requestMeshPermissions()
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(MeshDutyCycleService.EVENT_LOG_UPDATE)
            addAction(MeshDutyCycleService.EVENT_RADIO_STATE)
            addAction(MeshDutyCycleService.EVENT_LOCKED_PACKET_ARRIVED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(meshEventReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(meshEventReceiver, filter)
        }
    }

    override fun onStop() {
        super.onStop()
        unregisterReceiver(meshEventReceiver)
    }

    private fun startMeshService() {
        val intent = Intent(this, MeshDutyCycleService::class.java).apply {
            action = MeshDutyCycleService.ACTION_SET_NODE_ID
            putExtra(MeshDutyCycleService.EXTRA_NODE_ID, myNodeId)
        }
        ContextCompat.startForegroundService(this, intent)
    }

    private fun requestMeshPermissions() {
        val required = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            required.add(Manifest.permission.BLUETOOTH_SCAN)
            required.add(Manifest.permission.BLUETOOTH_ADVERTISE)
            required.add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            required.add(Manifest.permission.POST_NOTIFICATIONS)
            required.add(Manifest.permission.NEARBY_WIFI_DEVICES)
        }

        val missing = required.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            startMeshService()
        } else {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun appendLog(line: String) {
        tvLiveLog.append("$line\n")
        logScrollView.post {
            logScrollView.fullScroll(View.FOCUS_DOWN)
        }
    }

    override fun onDestroy() {
        voiceManager.shutdown()
        super.onDestroy()
    }
}
