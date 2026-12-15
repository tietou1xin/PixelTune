package com.pixeltune.audio.score

import com.pixeltune.audio.arrange.Arranger
import com.pixeltune.audio.arrange.Styles
import com.pixeltune.audio.model.ConversionCancelledException
import com.pixeltune.audio.model.Diagnostics
import com.pixeltune.audio.model.EngineException
import com.pixeltune.audio.model.EngineParams
import com.pixeltune.audio.model.ErrorCode
import com.pixeltune.audio.model.Stage
import com.pixeltune.audio.render.WavWriter
import com.pixeltune.audio.synth.EnvelopeConfig
import com.pixeltune.audio.synth.Mastering
import com.pixeltune.audio.synth.NesSynth
import com.pixeltune.audio.transcribe.MusicEvents
import com.pixeltune.audio.transcribe.Note

/** 乐谱转换结果（与音频路径的 ConversionResult 字段对齐，便于 UI 复用）。 */
data class ScoreConversionResult(
    val rendered: FloatArray,
    val wavBytes: ByteArray,
    val diagnostics: Diagnostics,
    val sampleRate: Int,
    val durationSec: Double,
    val melody: List<Note>,
    val bass: List<Note>,
    val chords: Int,
    val chipEvents: List<com.pixeltune.audio.arrange.ChipNote>,
    val title: String
)

/**
 * 乐谱 → 8-bit 端到端流水线：
 * ParsedScore → MusicEvents（ScoreToEvents）→ 编曲（Arranger）→ NES 合成 → WAV。
 *
 * 复用音频路径完全相同的 Arranger / NesSynth / Mastering / WavWriter，
 * 仅上游由"音频分析"换成"乐谱解析"。纯 JVM，无 Android 依赖。
 */
object ScorePipeline {

    fun convert(
        score: ParsedScore,
        params: EngineParams,
        onProgress: ((Stage, Float) -> Unit)? = null,
        cancel: () -> Boolean = { false },
        outputFile: java.io.File? = null,
        autoDrums: Boolean = true
    ): ScoreConversionResult {
        val timings = LinkedHashMap<String, Long>()
        var t0 = System.nanoTime()
        fun mark(key: String) {
            timings[key] = (System.nanoTime() - t0) / 1_000_000
            t0 = System.nanoTime()
        }
        fun checkCancel() {
            if (cancel()) throw ConversionCancelledException()
        }
        fun stage(s: Stage, p: Float) {
            checkCancel()
            onProgress?.invoke(s, p.coerceIn(0f, 1f))
        }

        // ---------- 解析后处理：分声部 ----------
        stage(Stage.ANALYZING, 0.2f)
        val events: MusicEvents = ScoreToEvents.toMusicEvents(score, autoDrums = autoDrums)
        if (events.melody.isEmpty() && events.bass.isEmpty()) {
            throw EngineException(ErrorCode.NO_PITCH_FOUND, "乐谱中未找到任何音符")
        }
        stage(Stage.ANALYZING, 1f)
        mark("scoremapping")

        // ---------- 编曲 ----------
        stage(Stage.ARRANGING, 0.2f)
        val chipEvents = Arranger(params, scoreMode = true).arrange(events)
        stage(Stage.ARRANGING, 1f)
        mark("arrange")

        // ---------- 合成 ----------
        stage(Stage.SYNTHESIZING, 0f)
        val style = Styles.of(params.style)
        val env = EnvelopeConfig(style.attack, style.decay, style.sustain, style.release)
        val synth = NesSynth(params.outputSampleRate)
        val renderedDuration = events.duration / params.tempoScale.coerceIn(0.5f, 2.0f) + 0.35
        val mix = synth.render(
            chipEvents, renderedDuration, env,
            { cancel() }, com.pixeltune.audio.synth.SynthProfiles.of(params.style)
        )
        stage(Stage.SYNTHESIZING, 0.9f)
        val mastered = Mastering.finalize(mix, params.outputSampleRate)
        stage(Stage.SYNTHESIZING, 1f)
        mark("synth")

        // ---------- 导出 ----------
        stage(Stage.EXPORTING, 0.3f)
        val wav: ByteArray
        if (outputFile != null) {
            outputFile.parentFile?.mkdirs()
            WavWriter.writeToFile(outputFile, mastered, params.outputSampleRate, 2)
            wav = ByteArray(0)
        } else {
            val stereo = WavWriter.toStereo(mastered)
            wav = WavWriter.toWavBytes(stereo, params.outputSampleRate, 2)
        }
        stage(Stage.EXPORTING, 1f)
        mark("export")

        val channelCounts = chipEvents.groupingBy { it.channel }.eachCount()
        val diag = Diagnostics(
            durationSec = events.duration,
            bpm = events.bpm,
            bpmConfidence = 1.0,
            keyLabel = "${com.pixeltune.audio.analysis.Harmony.noteNames[events.keyRoot]} ${events.keyMode}",
            keyConfidence = 1.0,
            melodyNotes = events.melody.size,
            melodyConfidence = 1.0,
            melodyRange = "score",
            bassNotes = events.bass.size,
            chordSegments = events.chords.size,
            drumHits = events.drums.size,
            chipEvents = chipEvents.size,
            channelCounts = channelCounts,
            stageMillis = timings,
            warnings = score.warnings
        )
        stage(Stage.DONE, 1f)
        return ScoreConversionResult(
            rendered = mastered,
            wavBytes = wav,
            diagnostics = diag,
            sampleRate = params.outputSampleRate,
            durationSec = mastered.size.toDouble() / params.outputSampleRate,
            melody = events.melody,
            bass = events.bass,
            chords = events.chords.size,
            chipEvents = chipEvents,
            title = score.title
        )
    }
}
