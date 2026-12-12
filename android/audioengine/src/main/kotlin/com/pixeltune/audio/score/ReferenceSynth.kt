package com.pixeltune.audio.score

import com.pixeltune.audio.render.WavWriter
import com.pixeltune.audio.synth.Mastering
import java.io.File
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * 乐谱「原声」参考渲染器。
 *
 * 乐谱输入没有真实录音可对比；这里用柔和的加法合成（近似钢琴/音叉）把解析后的乐谱
 * 渲染成一条可试听的参考音轨，供试听页与 8-bit 结果 A/B 对比。
 *
 * 它不是高保真钢琴音源，只负责“音高/节奏与乐谱一致”，方便判断 8-bit 编曲是否跑调或错拍。
 */
object ReferenceSynth {

    private const val ATTACK_SEC = 0.006
    private const val DECAY_RATE = 2.2

    /** 渲染单声道 FloatArray（44.1kHz 默认）。只渲染乐谱本身的音符，不自动补伴奏。 */
    fun render(score: ParsedScore, sampleRate: Int = 44100): FloatArray {
        val bpm = score.bpm.coerceIn(20.0, 400.0)
        val beatSec = 60.0 / bpm
        val totalSec = (score.totalBeats * beatSec + 0.6).coerceAtLeast(0.6)
        val n = (totalSec * sampleRate).toInt().coerceAtLeast(1)
        val mix = FloatArray(n)

        fun addTone(pitch: Int, startSec: Double, durSec: Double, velocity: Float, gain: Float) {
            if (durSec <= 0.01) return
            val start = (startSec * sampleRate).toInt().coerceIn(0, n - 1)
            val len = (durSec * sampleRate).toInt().coerceAtLeast(1)
            val f = 440.0 * Math.pow(2.0, (pitch - 69) / 12.0)
            if (f >= sampleRate / 2.0) return
            val amp = velocity.coerceIn(0f, 1f) * gain
            // 每个音符保留一点余韵，但不超过混音缓冲
            val ring = min(len + (0.15 * sampleRate).toInt(), n - start)
            for (i in 0 until ring) {
                val t = i.toDouble() / sampleRate
                val attack = if (t < ATTACK_SEC) t / ATTACK_SEC else 1.0
                val env = attack * exp(-DECAY_RATE * t / durSec.coerceAtLeast(0.05))
                if (t > ATTACK_SEC && env < 0.001) break
                var s = sin(2.0 * PI * f * t)
                if (2 * f < sampleRate / 2.0) s += 0.32 * sin(2.0 * PI * 2 * f * t)
                if (3 * f < sampleRate / 2.0) s += 0.12 * sin(2.0 * PI * 3 * f * t)
                mix[start + i] += (s * env * amp).toFloat()
            }
        }

        for (track in score.tracks) {
            for (note in track.notes) {
                if (note.voiceHint == VoiceHint.DRUM) continue
                val gain = when (note.voiceHint) {
                    VoiceHint.BASS -> 0.55f
                    VoiceHint.HARMONY -> 0.34f
                    else -> 0.9f
                }
                addTone(
                    note.pitch,
                    note.startBeat * beatSec,
                    note.durBeats * beatSec,
                    note.velocity,
                    gain
                )
            }
        }
        return Mastering.finalize(mix, sampleRate)
    }

    /** 渲染并写入 WAV（立体声 16bit）。 */
    fun writeToFile(score: ParsedScore, file: File, sampleRate: Int = 44100) {
        val mono = render(score, sampleRate)
        file.parentFile?.mkdirs()
        WavWriter.writeToFile(file, mono, sampleRate, 2)
    }
}
