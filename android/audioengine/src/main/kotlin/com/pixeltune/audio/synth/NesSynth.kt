package com.pixeltune.audio.synth

import com.pixeltune.audio.arrange.ChipNote
import com.pixeltune.audio.dsp.Fft
import com.pixeltune.audio.dsp.Signals
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh

/** NES 2A03 的 CPU 时钟（NTSC）。 */
const val CPU_HZ = 1789773.0
private const val TABLE = 4096

val NOISE_PERIODS = intArrayOf(4, 8, 16, 32, 64, 96, 128, 160, 202, 254, 380, 508, 762, 1016, 2034, 4068)

/** 混音方式：NES 2A03 非线性混音，或更干净的线性混音。 */
enum class MixMode { NES_NONLINEAR, LINEAR }

/**
 * 每种音源风格的合成器配置。
 *
 * 风格不只是换占空比：混音曲线、波表形状、低通亮度、脉冲失谐、噪声比例都不同，
 * 这样 Game Boy / Arcade / Retro Synth 听起来才有明确区别。
 */
data class SynthProfile(
    val mix: MixMode = MixMode.NES_NONLINEAR,
    /** `wave` 声道的 32 步波表形状：square / saw / sine。 */
    val waveShape: String = "square",
    /** 和声声部（pulse2）的失谐，单位音分；用于 Arcade / Retro 的合唱感。 */
    val pulseDetuneCents: Float = 0f,
    /** 输出一阶低通系数，1 = 不滤波；越小越暗。 */
    val lowpass: Float = 1f,
    val pulseGain: Float = 1f,
    val bassGain: Float = 1f,
    val noiseGain: Float = 1f,
    val drive: Float = 1f,
    /** PC-98 风格 2-op FM：调制器频率比与调制深度。 */
    val fmRatio: Float = 2f,
    val fmIndex: Float = 2.2f
)

object SynthProfiles {
    val NES = SynthProfile()

    /** Game Boy：4-bit 波表贝斯、较暗的掌机音色、噪声收敛。 */
    val GAMEBOY = SynthProfile(
        mix = MixMode.LINEAR,
        waveShape = "sine",
        pulseDetuneCents = 0f,
        lowpass = 0.55f,
        pulseGain = 0.95f,
        bassGain = 0.90f,
        noiseGain = 0.70f,
        drive = 0.95f
    )

    /** Arcade：三脉冲、明亮、脉冲失谐与更硬的混音。 */
    val ARCADE = SynthProfile(
        mix = MixMode.LINEAR,
        waveShape = "saw",
        pulseDetuneCents = 7f,
        lowpass = 0.80f,
        pulseGain = 1.05f,
        bassGain = 1.0f,
        noiseGain = 1.15f,
        drive = 1.15f
    )

    /** Retro Synth：锯齿波贝斯、温暖低通、轻微失谐。 */
    val RETRO = SynthProfile(
        mix = MixMode.LINEAR,
        waveShape = "saw",
        pulseDetuneCents = 5f,
        lowpass = 0.35f,
        pulseGain = 0.95f,
        bassGain = 1.0f,
        noiseGain = 0.80f,
        drive = 1.0f
    )

    /** MSX AY-3-8910：三方波、干净明亮、低音用脉冲。 */
    val MSX = SynthProfile(
        mix = MixMode.LINEAR,
        waveShape = "square",
        pulseDetuneCents = 2f,
        lowpass = 0.90f,
        pulseGain = 1.0f,
        bassGain = 0.80f,
        noiseGain = 0.80f,
        drive = 1.0f
    )

    /** C64 SID：锯齿/脉冲混合、较暗的滤波、厚实低音。 */
    val SID = SynthProfile(
        mix = MixMode.LINEAR,
        waveShape = "saw",
        pulseDetuneCents = 3f,
        lowpass = 0.45f,
        pulseGain = 1.0f,
        bassGain = 0.95f,
        noiseGain = 0.75f,
        drive = 1.10f
    )

    /** PICO-8：短促、明亮、四通道。 */
    val PICO8 = SynthProfile(
        mix = MixMode.LINEAR,
        waveShape = "square",
        pulseDetuneCents = 0f,
        lowpass = 0.95f,
        pulseGain = 1.0f,
        bassGain = 0.75f,
        noiseGain = 1.0f,
        drive = 1.0f
    )

    /** PC-98 YM2203：三路 2-op FM，金属感。 */
    val PC98 = SynthProfile(
        mix = MixMode.LINEAR,
        waveShape = "sine",
        pulseDetuneCents = 0f,
        lowpass = 0.90f,
        pulseGain = 1.0f,
        bassGain = 1.0f,
        noiseGain = 0.70f,
        drive = 1.0f,
        fmRatio = 2f,
        fmIndex = 2.4f
    )

    fun of(style: com.pixeltune.audio.model.ChipStyle): SynthProfile = when (style) {
        com.pixeltune.audio.model.ChipStyle.NES_CLASSIC -> NES
        com.pixeltune.audio.model.ChipStyle.GAMEBOY -> GAMEBOY
        com.pixeltune.audio.model.ChipStyle.ARCADE -> ARCADE
        com.pixeltune.audio.model.ChipStyle.RETRO_SYNTH -> RETRO
        com.pixeltune.audio.model.ChipStyle.MSX -> MSX
        com.pixeltune.audio.model.ChipStyle.C64_SID -> SID
        com.pixeltune.audio.model.ChipStyle.PICO8 -> PICO8
        com.pixeltune.audio.model.ChipStyle.PC98_FM -> PC98
    }
}


data class EnvelopeConfig(
    val attack: Double = 0.003,
    val decay: Double = 0.06,
    val sustain: Float = 0.72f,
    val release: Double = 0.012
)

object NesTables {
    private val pulseCache = HashMap<Long, FloatArray>()
    private val triTable: FloatArray by lazy { buildTriangle() }
    private val waveTables = HashMap<String, FloatArray>()

    fun pulseHz(pitch: Int): Pair<Double, Int> {
        val f = 440.0 * 2.0.pow((pitch - 69) / 12.0)
        val period = (CPU_HZ / (16.0 * f)).roundToInt() - 1
        val clamped = period.coerceIn(8, 2047)
        return CPU_HZ / (16.0 * (clamped + 1)) to clamped
    }

    fun triangleHz(pitch: Int): Pair<Double, Int> {
        val f = 440.0 * 2.0.pow((pitch - 69) / 12.0)
        val period = (CPU_HZ / (32.0 * f)).roundToInt() - 1
        val clamped = period.coerceIn(2, 2047)
        return CPU_HZ / (32.0 * (clamped + 1)) to clamped
    }

    /** 带限脉冲波表（加性合成，IFFT 生成），按 (duty, 谐波数) 缓存。 */
    fun pulse(duty: Float, harmonics: Int): FloatArray {
        val key = (duty * 1000).roundToInt().toLong() * 100000L + harmonics
        pulseCache[key]?.let { return it }
        val spec = FloatArray(TABLE)
        val im = FloatArray(TABLE)
        val re = FloatArray(TABLE)
        val n = min(harmonics, TABLE / 2 - 1)
        for (h in 1..n) {
            val a = (2.0 / (h * PI)) * sin(PI * h * duty)
            if (abs(a) < 1e-5) continue
            re[h] = (a * TABLE / 2.0).toFloat()
        }
        // 逆 FFT：conj(FFT(conj(X)))/N
        for (i in 0 until TABLE) im[i] = -im[i]
        val fft = Fft(TABLE)
        fft.transform(re, im)
        for (i in 0 until TABLE) spec[i] = (re[i] / TABLE).toFloat()
        var mean = 0.0
        for (v in spec) mean += v
        mean /= TABLE
        var peak = 1e-9f
        for (i in 0 until TABLE) {
            spec[i] = (spec[i] - mean).toFloat()
            if (abs(spec[i]) > peak) peak = abs(spec[i])
        }
        for (i in 0 until TABLE) spec[i] /= peak
        pulseCache[key] = spec
        return spec
    }

    fun triangle(): FloatArray = triTable

    fun gameBoyWave(shape: String = "square"): FloatArray =
        waveTables.getOrPut(shape) {
            val steps = FloatArray(32)
            when (shape) {
                "saw" -> for (i in 0 until 32) steps[i] = ((i % 8) * 2).toFloat()
                "sine" -> for (i in 0 until 32) steps[i] =
                    (7.5 + 7.5 * sin(2 * PI * i / 32.0)).roundToInt().toFloat()
                else -> for (i in 0 until 32) steps[i] = if (i < 16) 15f else 0f
            }
            var mean = 0.0
            for (v in steps) mean += v
            mean /= 32
            val out = FloatArray(TABLE)
            for (i in 0 until TABLE) {
                val pos = i.toDouble() / TABLE * 32
                val i0 = pos.toInt() % 32
                val i1 = (i0 + 1) % 32
                val frac = pos - floor(pos)
                out[i] = ((steps[i0] - mean) * (1 - frac) + (steps[i1] - mean) * frac).toFloat()
            }
            var peak = 1e-9f
            for (v in out) if (abs(v) > peak) peak = abs(v)
            for (i in 0 until TABLE) out[i] /= peak
            out
        }

    private fun buildTriangle(): FloatArray {
        val steps = floatArrayOf(
            15f, 14f, 13f, 12f, 11f, 10f, 9f, 8f, 7f, 6f, 5f, 4f, 3f, 2f, 1f, 0f,
            0f, 1f, 2f, 3f, 4f, 5f, 6f, 7f, 8f, 9f, 10f, 11f, 12f, 13f, 14f, 15f
        )
        var mean = 0f
        for (v in steps) mean += v
        mean /= 32f
        val out = FloatArray(TABLE)
        for (i in 0 until TABLE) {
            val pos = i.toDouble() / TABLE * 32
            val i0 = pos.toInt() % 32
            val i1 = (i0 + 1) % 32
            val frac = pos - floor(pos)
            out[i] = ((steps[i0] - mean) * (1 - frac) + (steps[i1] - mean) * frac).toFloat()
        }
        var peak = 1e-9f
        for (v in out) if (abs(v) > peak) peak = abs(v)
        for (i in 0 until TABLE) out[i] /= peak
        return out
    }
}

class NesSynth(private val sampleRate: Int = 44100) {

    private val seqShort: FloatArray by lazy { lfsr(93) }
    private val seqLong: FloatArray by lazy { lfsr(32767) }

    private fun lfsr(steps: Int): FloatArray {
        var reg = 1
        val out = FloatArray(steps)
        for (i in 0 until steps) {
            val bit = (reg and 1) xor ((reg shr 1) and 1)
            reg = (reg shr 1) or (bit shl 14)
            out[i] = if (reg and 1 != 0) 1f else -1f
        }
        return out
    }

    /**
     * 分块渲染：每块最多 5 秒，避免为整首歌分配多个声道缓冲。
     */
    fun render(
        events: List<ChipNote>,
        duration: Double,
        env: EnvelopeConfig,
        cancel: () -> Boolean = { false },
        profile: SynthProfile = SynthProfiles.NES
    ): FloatArray {
        val totalSamples = (duration * sampleRate).toInt() + 1
        val out = FloatArray(totalSamples)
        val blockSeconds = 4.0
        val blockSize = (blockSeconds * sampleRate).toInt()
        val channels = listOf("pulse1", "pulse2", "pulse3", "triangle", "wave", "noise", "fm1", "fm2", "fm3")
        val buffers = HashMap<String, FloatArray>()
        for (c in channels) buffers[c] = FloatArray(blockSize)
        var lowpassState = 0f

        var blockStart = 0
        while (blockStart < totalSamples) {
            if (cancel()) throw com.pixeltune.audio.model.ConversionCancelledException()
            val blockLen = min(blockSize, totalSamples - blockStart)
            for (c in channels) java.util.Arrays.fill(buffers[c]!!, 0, blockLen, 0f)

            for (c in channels) {
                val chEvents = events.filter { it.channel == c }
                if (chEvents.isEmpty()) continue
                val buf = buffers[c]!!
                for (ev in chEvents) {
                    val s0 = (ev.start * sampleRate).roundToInt()
                    val s1 = ((ev.start + ev.dur) * sampleRate).roundToInt()
                    if (s1 <= blockStart || s0 >= blockStart + blockLen) continue
                    renderEvent(c, ev, buf, blockStart, blockLen, env, profile)
                }
            }

            val p1 = buffers["pulse1"]!!
            val p2 = buffers["pulse2"]!!
            val p3 = buffers["pulse3"]!!
            val tri = buffers["triangle"]!!
            val wav = buffers["wave"]!!
            val noi = buffers["noise"]!!
            val fm1 = buffers["fm1"]!!
            val fm2 = buffers["fm2"]!!
            val fm3 = buffers["fm3"]!!

            if (profile.mix == MixMode.NES_NONLINEAR) {
                // NES 非线性混音
                for (i in 0 until blockLen) {
                    val v1 = (p1[i] * 15f).coerceIn(-15f, 15f)
                    val v2 = (p2[i] * 15f).coerceIn(-15f, 15f)
                    val v3 = (p3[i] * 15f).coerceIn(-15f, 15f)
                    // NES 混音曲线作用在“电平”上；输出经 AC 耦合后是对称的，
                    // 因此对幅度取曲线、保留符号，避免半波整流带来的高频失真。
                    val pulseSum = v1 + v2 + v3 * 0.6f
                    val pulseMag = abs(pulseSum)
                    val pulseOut = if (pulseMag > 1e-6f)
                        (if (pulseSum < 0) -1f else 1f) * 95.88f / (8128f / pulseMag + 100f) else 0f

                    // 三角波在真实硬件上无音量控制，这里按混音占比 0.62 处理，
                    // 否则会盖住主旋律（实测贝斯比旋律还响 0.3dB）
                    val vt = (tri[i] * 15f * 0.62f).coerceIn(-15f, 15f)
                    val vw = (wav[i] * 15f).coerceIn(-15f, 15f)
                    val vn = (noi[i] * 15f * 0.85f).coerceIn(-15f, 15f)
                    val tndIn = vt / 8227f + vn / 12241f + vw / 9000f
                    val tndMag = abs(tndIn)
                    val tndOut = if (tndMag > 1e-9f)
                        (if (tndIn < 0) -1f else 1f) * 159.79f / (1f / tndMag + 100f) else 0f
                    out[blockStart + i] = pulseOut + tndOut
                }
            } else {
                // 线性混音：每种风格用不同增益与低通塑造音色。
                val pulseSumGain = profile.pulseGain
                val bassGain = profile.bassGain
                val noiseGain = profile.noiseGain
                for (i in 0 until blockLen) {
                    val raw = (
                        p1[i] * 0.50f * pulseSumGain +
                            p2[i] * 0.34f * pulseSumGain +
                            p3[i] * 0.24f * pulseSumGain +
                            tri[i] * 0.55f * bassGain +
                            wav[i] * 0.50f * bassGain +
                            noi[i] * 0.38f * noiseGain +
                            fm1[i] * 0.50f * pulseSumGain +
                            fm2[i] * 0.34f * pulseSumGain +
                            fm3[i] * 0.55f * bassGain
                        ) * profile.drive
                    lowpassState += profile.lowpass * (raw - lowpassState)
                    out[blockStart + i] = lowpassState
                }
            }
            blockStart += blockLen
        }
        return out
    }

    private fun renderEvent(
        channel: String,
        ev: ChipNote,
        buf: FloatArray,
        blockStart: Int,
        blockLen: Int,
        envCfg: EnvelopeConfig,
        profile: SynthProfile
    ) {
        val noteStart = (ev.start * sampleRate).roundToInt()
        val noteEnd = ((ev.start + ev.dur) * sampleRate).roundToInt()
        val from = max(noteStart, blockStart)
        val to = min(noteEnd, blockStart + blockLen)
        if (to <= from) return
        val offset = from - blockStart
        val len = to - from
        val noteLen = noteEnd - noteStart
        val gain = if (channel == "triangle") 1f
        else ((ev.volume / 15f).toDouble().pow(1.3)).toFloat()

        var table: FloatArray
        var freq: Double
        if (channel == "noise") {
            val seq = if (ev.noiseShort) seqShort else seqLong
            val period = NOISE_PERIODS[ev.noisePeriod.coerceIn(0, 15)]
            val rate = CPU_HZ / period / sampleRate
            var phase = (from - noteStart) * rate
            for (i in 0 until len) {
                val idx = phase.toLong().toInt() % seq.size
                buf[offset + i] = seq[idx] * gain * envAt(from + i - noteStart, noteLen, envCfg)
                phase += rate
            }
            return
        }

        if (channel.startsWith("fm")) {
            val f = 440.0 * 2.0.pow((ev.pitch - 69) / 12.0)
            val ratio = profile.fmRatio.coerceIn(0.5f, 8f).toDouble()
            val index = profile.fmIndex.coerceIn(0f, 8f).toDouble()
            val startSec = (from - noteStart).toDouble() / sampleRate
            for (i in 0 until len) {
                val t = startSec + i.toDouble() / sampleRate
                val mod = sin(2.0 * PI * f * ratio * t)
                val wave = sin(2.0 * PI * f * t + index * mod)
                buf[offset + i] = wave.toFloat() * gain *
                    envAt(from + i - noteStart, noteLen, envCfg)
            }
            return
        }

        when (channel) {
            "pulse1", "pulse2", "pulse3" -> {
                val (f, period) = NesTables.pulseHz(ev.pitch)
                val harmonics = min(500, max(1, (20000.0 / f).toInt()))
                table = NesTables.pulse(ev.duty, harmonics)
                freq = f
            }
            "triangle" -> {
                val (f, _) = NesTables.triangleHz(ev.pitch)
                table = NesTables.triangle()
                freq = f
            }
            "wave" -> {
                freq = 440.0 * 2.0.pow((ev.pitch - 69) / 12.0)
                table = NesTables.gameBoyWave(profile.waveShape)
            }
            else -> return
        }
        if (channel == "pulse2" && profile.pulseDetuneCents != 0f) {
            freq *= 2.0.pow(profile.pulseDetuneCents / 1200.0)
        }

        val vibrato = ev.vibratoCents > 0f
        val sweep = ev.sweepCents != 0f
        if (!vibrato && !sweep) {
            val inc = freq / sampleRate
            var phase = (from - noteStart) * inc
            for (i in 0 until len) {
                val p = (phase % 1.0) * TABLE
                val i0 = p.toInt() and (TABLE - 1)
                val i1 = (i0 + 1) and (TABLE - 1)
                val frac = (p - floor(p)).toFloat()
                val wave = table[i0] * (1 - frac) + table[i1] * frac
                buf[offset + i] = wave * gain * envAt(from + i - noteStart, noteLen, envCfg)
                phase += inc
            }
        } else {
            var phase = 0.0
            val noteLenSec = noteLen.toDouble() / sampleRate
            val sweepStart = noteLenSec * 0.65
            for (i in 0 until len) {
                val tNote = (from + i - noteStart).toDouble() / sampleRate
                var cents = 0.0
                if (vibrato) cents += ev.vibratoCents * sin(2 * PI * 5.5 * tNote)
                if (sweep && tNote > sweepStart) {
                    val k = ((tNote - sweepStart) / max(1e-6, noteLenSec - sweepStart)).coerceIn(0.0, 1.0)
                    cents += ev.sweepCents * k
                }
                val f = freq * 2.0.pow(cents / 1200.0)
                phase += f / sampleRate
                val p = (phase % 1.0) * TABLE
                val i0 = p.toInt() and (TABLE - 1)
                val i1 = (i0 + 1) and (TABLE - 1)
                val frac = (p - floor(p)).toFloat()
                val wave = table[i0] * (1 - frac) + table[i1] * frac
                buf[offset + i] = wave * gain * envAt(from + i - noteStart, noteLen, envCfg)
            }
        }
    }

    /** 分段线性包络（起止均为 0），逐样点求值。 */
    private fun envAt(t: Int, noteLen: Int, cfg: EnvelopeConfig): Float {
        if (noteLen <= 0) return 0f
        val durSec = noteLen.toDouble() / sampleRate
        val tSec = t.toDouble() / sampleRate
        val a = max(1e-4, min(cfg.attack, durSec * 0.5))
        val r = max(1e-4, min(cfg.release, durSec - a))
        val d = max(0.0, min(cfg.decay, durSec - a - r))
        return when {
            tSec < a -> (tSec / a).toFloat()
            tSec < a + d -> {
                val k = (tSec - a) / d
                (1.0 - k * (1.0 - cfg.sustain)).toFloat()
            }
            tSec < durSec - r -> cfg.sustain
            else -> {
                val k = ((durSec - tSec) / r).coerceIn(0.0, 1.0)
                (cfg.sustain * k).toFloat()
            }
        }
    }
}

object Mastering {

    /** 直流阻断 + 淡入淡出 + 归一化 + 软限幅。 */
    fun finalize(mix: FloatArray, sampleRate: Int, peakDb: Double = -1.0): FloatArray {
        var x = Signals.dcBlock(mix, sampleRate)
        var meanAcc = 0.0
        for (v in x) meanAcc += v
        val mean = (meanAcc / x.size).toFloat()
        val fadeIn = min(x.size, (0.005 * sampleRate).toInt())
        val fadeOut = min(x.size, (0.30 * sampleRate).toInt())
        for (i in 0 until fadeIn) x[i] = ((x[i] - mean) * (i.toFloat() / fadeIn))
        for (i in 1..fadeOut) {
            val idx = x.size - i
            x[idx] = ((x[idx] - mean) * (i.toFloat() / fadeOut))
        }
        for (i in fadeIn until x.size - fadeOut) x[i] = (x[i] - mean)
        var peak = 1e-9f
        for (v in x) if (abs(v) > peak) peak = abs(v)
        val target = 10.0.pow(peakDb / 20.0).toFloat()
        val scale = target / peak
        for (i in x.indices) {
            var v = x[i] * scale
            if (abs(v) > 0.98f) {
                val s = if (v > 0) 1f else -1f
                v = s * (0.98f + 0.02f * tanh((abs(v) - 0.98f) / 0.02f))
            }
            x[i] = v
        }
        return x
    }
}
