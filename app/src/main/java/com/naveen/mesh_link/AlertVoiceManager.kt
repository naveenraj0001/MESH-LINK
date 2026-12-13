package com.naveen.mesh_link

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.speech.tts.TextToSpeech
import java.util.Locale

class AlertVoiceManager(
    context: Context,
    private val onReadyLog: (String) -> Unit
) : TextToSpeech.OnInitListener {
        private var tts: TextToSpeech? =
        TextToSpeech(context.applicationContext, this)

    private var isReady = false
    override fun onInit(status: Int) {

    if (status == TextToSpeech.SUCCESS) {

        tts?.language = Locale.US

        tts?.setSpeechRate(0.95f)

        isReady = true

        onReadyLog("[AUDIO] AlertVoiceManager TTS engine ready.")

    } else {

        onReadyLog("[AUDIO ERROR] TTS initialization failed.")
    }
}
fun announceEmergencyMessage(
    senderNodeId: Int,
    decryptedMessage: String
) {
    playAlertBeep()

    if (isReady) {
        val spokenText =
            "Emergency alert from Node $senderNodeId. $decryptedMessage"

        tts?.speak(
            spokenText,
            TextToSpeech.QUEUE_FLUSH,
            null,
            "SOS_ALERT"
        )
    }
}
fun playAccessDeniedTone() {
    try {
        val toneGen = ToneGenerator(AudioManager.STREAM_ALARM, 80)
        toneGen.startTone(ToneGenerator.TONE_PROP_NACK, 300)
    } catch (_: Exception) {
    }
}
private fun playAlertBeep() {
    try {
        val toneGen = ToneGenerator(AudioManager.STREAM_ALARM, 90)
        toneGen.startTone(ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK, 400)
    } catch (_: Exception) {
    }
}
fun shutdown() {
    tts?.stop()
    tts?.shutdown()

}
}