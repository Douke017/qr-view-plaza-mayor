package com.plazamayor.qrview.core.data.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.plazamayor.qrview.core.domain.port.PaymentSoundPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Reproduce un sonido nítido de campana de tienda (doble toque metálico C6 -> E6)
 * sintetizado en PCM 16-bit a 44.1 kHz mediante AudioTrack en modo estático.
 */
class AndroidBellSoundPlayer : PaymentSoundPlayer {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val bellSamples: ShortArray by lazy {
        synthesizeStoreBellPcm()
    }

    override fun playPaymentBell() {
        scope.launch {
            val samples = bellSamples
            val bufferSizeBytes = samples.size * Short.SIZE_BYTES
            var track: AudioTrack? = null
            try {
                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE_HZ)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(bufferSizeBytes)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                track.write(samples, 0, samples.size)
                track.setVolume(AudioTrack.getMaxVolume())
                track.play()

                delay(PLAYBACK_HOLD_MS)
            } catch (_: Exception) {
                // Evita que un fallo de audio interrumpa la captura o sincronización del pago
            } finally {
                runCatching {
                    track?.stop()
                    track?.release()
                }
            }
        }
    }

    private fun synthesizeStoreBellPcm(): ShortArray {
        val totalSamples = (SAMPLE_RATE_HZ * DURATION_SECONDS).toInt()
        val output = ShortArray(totalSamples)

        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            var wave = 0.0

            // Primer toque de campana (C6 = 1046.50 Hz + armónicos metálicos)
            val env1 = if (t < ATTACK_SECONDS) t / ATTACK_SECONDS else exp(-4.2 * t)
            val env1Shimmer = exp(-10.5 * t)
            wave += env1 * (
                0.52 * sin(2.0 * PI * 1046.50 * t) +
                    0.26 * sin(2.0 * PI * 2093.00 * t)
                ) + env1Shimmer * (
                0.14 * sin(2.0 * PI * 3135.96 * t) +
                    0.08 * sin(2.0 * PI * 4434.92 * t)
                )

            // Segundo toque más brillante a los 160 ms (E6 = 1318.51 Hz) -> "ding-ding!"
            if (t >= SECOND_STRIKE_SECONDS) {
                val t2 = t - SECOND_STRIKE_SECONDS
                val env2 = if (t2 < ATTACK_SECONDS) t2 / ATTACK_SECONDS else exp(-3.6 * t2)
                val env2Shimmer = exp(-9.5 * t2)
                wave += env2 * (
                    0.55 * sin(2.0 * PI * 1318.51 * t2) +
                        0.25 * sin(2.0 * PI * 2637.02 * t2)
                    ) + env2Shimmer * (
                    0.14 * sin(2.0 * PI * 3951.07 * t2) +
                        0.08 * sin(2.0 * PI * 5587.65 * t2)
                    )
            }

            val normalized = (wave * MASTER_GAIN).coerceIn(-0.98, 0.98)
            output[i] = (normalized * Short.MAX_VALUE).roundToInt().toShort()
        }

        return output
    }

    private companion object {
        const val SAMPLE_RATE_HZ = 44_100
        const val DURATION_SECONDS = 1.25
        const val ATTACK_SECONDS = 0.004
        const val SECOND_STRIKE_SECONDS = 0.16
        const val MASTER_GAIN = 0.72
        const val PLAYBACK_HOLD_MS = 1_350L
    }
}
