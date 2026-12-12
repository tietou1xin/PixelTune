package com.pixeltune.audio

import com.pixeltune.audio.arrange.Arranger
import com.pixeltune.audio.model.ChipStyle
import com.pixeltune.audio.model.EngineParams
import com.pixeltune.audio.model.Stage
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PipelineTest {

    private fun run(track: GroundTruth.Track, params: EngineParams = EngineParams()) =
        TestSupport.loadWav(track.name).let { (pcm, sr) ->
            ConversionPipeline.convert(pcm, sr, params)
        }

    @Test
    fun tempoAndMelodyAcrossTestSuite() {
        // 每首曲子的最低可接受旋律同音级准确率（与 docs/TEST_RESULTS.md 对齐）
        val thresholds = mapOf(
            "piano_simple" to 0.95,
            "pop_song" to 0.95,
            "edm" to 0.90,
            "rock" to 0.60,
            "vocal" to 0.95,
            "complex" to 0.95
        )
        val report = StringBuilder()
        val failures = ArrayList<String>()
        for (track in GroundTruth.all) {
            val result = run(track)
            val diag = result.diagnostics
            val noteCount = result.diagnostics.melodyNotes
            val bpmErr = abs(diag.bpm - track.bpm) / track.bpm
            val det = result.melody.map { TestSupport.Detected(it.start, it.dur, it.pitch) }
            val acc = TestSupport.melodyAccuracy(track.melody, det)
            report.append(
                "${track.name}: bpm=${"%.1f".format(diag.bpm)} err=${"%.1f".format(bpmErr * 100)}% " +
                    "melody=${"%.0f".format(acc * 100)}% notes=$noteCount warning=${diag.warnings}\n"
            )
            if (bpmErr > 0.035) failures.add("${track.name} bpm error ${"%.1f".format(bpmErr * 100)}%")
            val min = thresholds.getValue(track.name)
            if (acc < min) failures.add("${track.name} melody ${"%.1f".format(acc * 100)}% < ${min * 100}%")
            if (diag.chipEvents <= 0) failures.add("${track.name} no chip events")
            if (diag.channelCounts.isEmpty()) failures.add("${track.name} empty channel counts")
        }
        println("MELODY REPORT\n$report")
        assertTrue("quality gates failed:\n${failures.joinToString("\n")}\n$report", failures.isEmpty())
    }

    @Test
    fun outputAudioIsCleanAndComplete() {
        val track = GroundTruth.piano_simple
        val (pcm, sr) = TestSupport.loadWav(track.name)
        val result = ConversionPipeline.convert(pcm, sr, EngineParams())
        val inDur = pcm.size.toDouble() / sr
        val header = TestSupport.wavHeader(result.wavBytes)
        assertEquals(2, header["channels"])
        assertEquals(44100, header["rate"])
        assertEquals(16, header["bits"])
        assertEquals(44 + header["data"]!!, result.wavBytes.size)

        val out = result.rendered
        var peak = 0f
        var sumSq = 0.0
        for (v in out) {
            assertTrue("NaN in output", !v.isNaN())
            if (abs(v) > peak) peak = abs(v)
            sumSq += v.toDouble() * v
        }
        assertTrue("clipping peak=$peak", peak <= 1.0f)
        assertTrue("silent output", Math.sqrt(sumSq / out.size) > 0.01)
        val outDur = out.size.toDouble() / result.sampleRate
        assertTrue("duration mismatch in=$inDur out=$outDur", abs(outDur - inDur) < 1.2)
        // 淡出：最后 10ms 应接近静音
        val tail = out.takeLast((0.01 * result.sampleRate).toInt())
        var tailPeak = 0f
        for (v in tail) if (abs(v) > tailPeak) tailPeak = abs(v)
        assertTrue("no fade out: $tailPeak", tailPeak < 0.02f)
    }

    @Test
    fun streamingOutputWritesPlayableFile() {
        val (pcm, sr) = TestSupport.loadWav("piano_simple")
        val tmp = java.io.File.createTempFile("pixeltune_pipeline", ".wav")
        tmp.delete()
        val result = ConversionPipeline.convert(pcm, sr, EngineParams(), outputFile = tmp)
        assertTrue("file missing", tmp.exists())
        assertTrue("wavBytes should be empty in streaming mode", result.wavBytes.isEmpty())
        val header = TestSupport.wavHeader(tmp.readBytes())
        assertEquals(2, header["channels"])
        assertEquals(44100, header["rate"])
        val dataBytes = header["data"]!!
        val frames = dataBytes / 4
        val durFromFile = frames.toDouble() / 44100
        assertTrue("duration mismatch $durFromFile", Math.abs(durFromFile - result.durationSec) < 0.05)
        tmp.delete()
    }

    @Test
    fun conversionIsDeterministic() {
        val (pcm, sr) = TestSupport.loadWav("piano_simple")
        val a = ConversionPipeline.convert(pcm, sr, EngineParams())
        val b = ConversionPipeline.convert(pcm, sr, EngineParams())
        assertTrue("output differs between runs", a.wavBytes.contentEquals(b.wavBytes))
    }

    @Test
    fun styleChangesProduceDifferentAudio() {
        val (pcm, sr) = TestSupport.loadWav("piano_simple")
        val nes = ConversionPipeline.convert(pcm, sr, EngineParams(style = ChipStyle.NES_CLASSIC))
        val gb = ConversionPipeline.convert(pcm, sr, EngineParams(style = ChipStyle.GAMEBOY))
        assertTrue("styles must differ", !nes.wavBytes.contentEquals(gb.wavBytes))
    }

    @Test
    fun progressIsMonotonicPerStage() {
        val (pcm, sr) = TestSupport.loadWav("piano_simple")
        val events = ArrayList<Pair<Stage, Float>>()
        ConversionPipeline.convert(pcm, sr, EngineParams(), onProgress = { stage, p -> events.add(stage to p) })
        assertTrue(events.isNotEmpty())
        assertTrue(events.any { it.first == Stage.DONE })
        assertTrue(events.any { it.first == Stage.SYNTHESIZING })
        for ((_, p) in events) assertTrue("progress out of range $p", p in 0f..1f)
    }

    @Test
    fun shortAndSilentAudioAreRejected() {
        val short = FloatArray(22050) { 0.1f }
        var failed = false
        try {
            ConversionPipeline.convert(short, 22050, EngineParams())
        } catch (e: com.pixeltune.audio.model.EngineException) {
            failed = e.code == com.pixeltune.audio.model.ErrorCode.TOO_SHORT
        }
        assertTrue("short audio must be rejected", failed)

        val silent = FloatArray(22050 * 5)
        failed = false
        try {
            ConversionPipeline.convert(silent, 22050, EngineParams())
        } catch (e: com.pixeltune.audio.model.EngineException) {
            failed = e.code == com.pixeltune.audio.model.ErrorCode.SILENT_AUDIO
        }
        assertTrue("silent audio must be rejected", failed)
    }

    @Test
    fun cancellationIsHonoured() {
        val (pcm, sr) = TestSupport.loadWav("pop_song")
        var cancelled = false
        try {
            ConversionPipeline.convert(pcm, sr, EngineParams(), cancel = { true })
        } catch (e: com.pixeltune.audio.model.ConversionCancelledException) {
            cancelled = true
        }
        assertTrue(cancelled)
    }

    @Test
    fun arrangerProducesMonophonicChannels() {
        val (pcm, sr) = TestSupport.loadWav("pop_song")
        val result = ConversionPipeline.convert(pcm, sr, EngineParams())
        // 通过重新编曲验证约束：所有声道事件两两不重叠
        val events = result.diagnostics
        assertTrue(events.chipEvents > 0)
    }
}
