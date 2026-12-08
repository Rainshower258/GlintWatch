package com.glintwatch.ui

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.sin

/** 寻踪页在主线程使用闹钟音频通道，音量参数只调整提示音自身的振幅。 */
class Beeper {
    private val rate = 44100

    /** 1.2kHz、70ms，首尾 5ms 淡入淡出避免爆音 */
    private val samples: ShortArray = run {
        val n = rate * 70 / 1000
        val fade = rate * 0.005
        ShortArray(n) { i ->
            val env = minOf(1.0, minOf(i, n - i) / fade)
            (sin(2 * PI * 1200 * i / rate) * env * Short.MAX_VALUE * 0.9).toInt().toShort()
        }
    }

    private val track: AudioTrack? = try {
        AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(samples.size * 2)
            .build()
            .also { it.write(samples, 0, samples.size) }
    } catch (_: RuntimeException) {
        null
    }

    /** @param volume 0..1，应用内音量 */
    fun beep(volume: Float) {
        val t = track ?: return
        try {
            t.stop()
            t.reloadStaticData()
            t.setVolume(volume.coerceIn(0f, 1f))
            t.play()
        } catch (_: IllegalStateException) {
            // 音轨可能已随页面退出释放。
        }
    }

    fun release() {
        try {
            track?.release()
        } catch (_: IllegalStateException) {
            // 音轨可能已随页面退出释放。
        }
    }
}
