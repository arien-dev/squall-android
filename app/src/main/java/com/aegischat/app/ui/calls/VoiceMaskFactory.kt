package com.aegischat.app.ui.calls

import android.content.Context
import com.aegischat.app.domain.VoiceMaskProcessor
import org.webrtc.ExternalAudioProcessingFactory
import org.webrtc.PeerConnectionFactory
import org.webrtc.audio.JavaAudioDeviceModule
import java.nio.ByteOrder

/**
 * Wires the biquad voice-mask chain into WebRTC via ExternalAudioProcessingFactory.
 * The factory bypass flag toggles the mask for all peer connections without swapping tracks.
 */
class VoiceMaskFactory(context: Context) {
    val processor = VoiceMaskProcessor()
    private val external = ExternalAudioProcessingFactory()
    private val adm: JavaAudioDeviceModule =
        JavaAudioDeviceModule.builder(context.applicationContext).createAudioDeviceModule()

    init {
        external.setCapturePostProcessing(object : ExternalAudioProcessingFactory.AudioProcessing {
            override fun initialize(sampleRateHz: Int, numChannels: Int) {
                processor.initialize(sampleRateHz, numChannels)
            }

            override fun reset(newRate: Int) {
                processor.reset(newRate)
            }

            override fun process(numBands: Int, numFrames: Int, buffer: java.nio.ByteBuffer) {
                if (!processor.isEnabled()) return
                val fb = buffer.order(ByteOrder.nativeOrder()).asFloatBuffer()
                val total = minOf(fb.remaining(), numBands * numFrames)
                processor.processFloatBuffer(fb, total, numBands.coerceAtLeast(1))
            }
        })
        external.setBypassFlagForCapturePost(true)
    }

    fun applyTo(builder: PeerConnectionFactory.Builder): PeerConnectionFactory.Builder =
        builder
            .setAudioDeviceModule(adm)
            .setAudioProcessingFactory(external)

    fun setEnabled(enabled: Boolean) {
        processor.setEnabled(enabled)
        external.setBypassFlagForCapturePost(!enabled)
    }

    fun isEnabled(): Boolean = processor.isEnabled()

    fun release() {
        runCatching { external.destroy() }
        runCatching { adm.release() }
    }
}
