package com.pixeltune.audio

import com.pixeltune.audio.dsp.Fft
import com.pixeltune.audio.dsp.Signals
import com.pixeltune.audio.render.WavWriter
import com.pixeltune.audio.synth.EnvelopeConfig
import com.pixeltune.audio.synth.NesSynth
import com.pixeltune.audio.arrange.ChipNote
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DspTest {

    @Test
    fun fftPeakMatchesSineFrequency() {
        val n = 2048
        val sr = 22050
        val f = 1000.0
        val x = FloatArray(n) { sin(2 * PI * f * it / sr).toFloat() }
        val fft = Fft(n)
        val mag = FloatArray(n / 2 + 1)
        fft.magnitude(x, mag)
        var peak = 0
        for (i in mag.indices) if (mag[i] > mag[peak]) peak = i
        val peakHz = peak.toDouble() * sr / n
        assertEquals(f, peakHz, 12.0)
    }

    @Test
    fun resampleKeepsLengthAndTone() {
        val sr = 44100
        val x = FloatArray(sr) { sin(2 * PI * 440.0 * it / sr).toFloat() }
        val y = Signals.resample(x, sr, 22050)
        assertEquals(22050.0, y.size.toDouble(), 2.0)
        // 过零率应接近 880/s
        var zc = 0
        for (i in 1 until y.size) if (y[i - 1] < 0 && y[i] >= 0) zc++
        assertEquals(440.0, zc.toDouble(), 15.0)
    }

    @Test
    fun wavHeaderIsValid() {
        val sr = 44100
        val x = FloatArray(sr) { sin(2 * PI * 440.0 * it / sr).toFloat() * 0.5f }
        val bytes = WavWriter.toWavBytes(x, sr, 1)
        val header = TestSupport.wavHeader(bytes)
        assertEquals(1, header["channels"])
        assertEquals(sr, header["rate"])
        assertEquals(16, header["bits"])
        assertEquals(x.size * 2, header["data"])
        assertEquals(44 + x.size * 2, bytes.size)
    }

    @Test
    fun streamingWriterProducesValidWav() {
        val sr = 44100
        val x = FloatArray(sr) { kotlin.math.sin(2 * PI * 220.0 * it / sr).toFloat() * 0.4f }
        val f = java.io.File.createTempFile("pixeltune", ".wav")
        WavWriter.writeToFile(f, x, sr, 2)
        val bytes = f.readBytes()
        val header = TestSupport.wavHeader(bytes)
        assertEquals(2, header["channels"])
        assertEquals(sr, header["rate"])
        assertEquals(16, header["bits"])
        assertEquals(x.size * 4, header["data"])
        assertEquals(44 + x.size * 4, bytes.size)
        f.delete()
    }

    @Test
    fun pulseWaveIsBandLimitedAndSynchronous() {
        val sr = 44100
        val synth = NesSynth(sr)
        val note = ChipNote("pulse1", 0.0, 1.0, pitch = 69, volume = 15, duty = 0.5f)
        // NES 脉冲输出是单极性（0..15），先做直流阻断再测过零
        val out = com.pixeltune.audio.synth.Mastering.finalize(
            synth.render(listOf(note), 1.05, EnvelopeConfig()), sr
        )
        // MIDI 69 = 440Hz 方波
        var zc = 0
        for (i in 1 until out.size) if (out[i - 1] < 0 && out[i] >= 0) zc++
        assertEquals(440.0, zc.toDouble(), 20.0)
        var peak = 0f
        for (v in out) if (abs(v) > peak) peak = abs(v)
        assertTrue("peak $peak", peak <= 1.0f)
        // 稳态段：21kHz 以上不应有可闻混叠能量（避免把包络瞬态误判为混叠）
        val n = 16384
        val start = out.size / 2 - n / 2
        val seg = FloatArray(n) { i ->
            val w = 0.5 - 0.5 * kotlin.math.cos(2 * PI * i / (n - 1))
            out[start + i] * w.toFloat()
        }
        val fft = Fft(n)
        val mag = FloatArray(n / 2 + 1)
        fft.magnitude(seg, mag)
        val binHz = sr.toDouble() / n
        val fundamentalBin = (440.0 / binHz).toInt()
        var hfMax = 0.0
        for (i in (21000 / binHz).toInt() until mag.size) hfMax = maxOf(hfMax, mag[i].toDouble())
        val fundPeak = DoubleArray(9) { mag[fundamentalBin - 4 + it].toDouble() }.max()
        assertTrue("aliasing spike: hfMax=$hfMax fund=$fundPeak", hfMax < fundPeak * 0.01)
    }

    @Test
    fun renderIsDeterministic() {
        val notes = listOf(
            ChipNote("pulse1", 0.0, 0.5, 60, 14, 0.25f),
            ChipNote("triangle", 0.0, 0.5, 36, 15),
            ChipNote("noise", 0.0, 0.1, noisePeriod = 15)
        )
        val a = NesSynth(44100).render(notes, 0.6, EnvelopeConfig())
        val b = NesSynth(44100).render(notes, 0.6, EnvelopeConfig())
        assertTrue(a.contentEquals(b))
    }

    @Test
    fun triangleHasNoClippingAndSilenceStaysSilent() {
        val notes = listOf(ChipNote("triangle", 0.1, 0.4, 40, 15))
        val out = NesSynth(44100).render(notes, 0.8, EnvelopeConfig())
        for (i in 0 until 2000) assertEquals(0f, out[i], 1e-4f)
        var peak = 0f
        for (v in out) if (abs(v) > peak) peak = abs(v)
        assertTrue(peak <= 1.0f)
    }
}
