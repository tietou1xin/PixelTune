package com.pixeltune.audio

import com.pixeltune.audio.analysis.Harmony
import com.pixeltune.audio.analysis.PitchTracker
import com.pixeltune.audio.analysis.Rhythm
import com.pixeltune.audio.analysis.Spec
import com.pixeltune.audio.analysis.Spectrogram
import com.pixeltune.audio.arrange.Arranger
import com.pixeltune.audio.arrange.Styles
import com.pixeltune.audio.dsp.Signals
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
import com.pixeltune.audio.transcribe.Transcription
import kotlin.math.pow

data class ConversionResult(
    val rendered: FloatArray,
    val wavBytes: ByteArray,
    val diagnostics: Diagnostics,
    val sampleRate: Int,
    val durationSec: Double,
    val melody: List<Note> = emptyList(),
    val bass: List<Note> = emptyList(),
    val chipEvents: List<com.pixeltune.audio.arrange.ChipNote> = emptyList()
)

/**
 * 端到端转换流水线：PCM → 分析 → 事件 → 编曲 → 合成 → WAV。
 *
 * 纯 JVM 实现，无 Android 依赖；进度通过回调上报真实阶段与比例。
 * 大数组（幅度谱 / 谐波谱 / 打击谱）在用完后显式释放，控制峰值内存。
 */
object ConversionPipeline {

    private const val ANALYSIS_SR = 22050
    private const val HOP = 512
    private const val FPS = ANALYSIS_SR.toDouble() / HOP

    fun convert(
        pcm: FloatArray,
        sampleRate: Int,
        params: EngineParams,
        onProgress: ((Stage, Float) -> Unit)? = null,
        cancel: () -> Boolean = { false },
        outputFile: java.io.File? = null
    ): ConversionResult {
        val timings = LinkedHashMap<String, Long>()
        val warnings = ArrayList<String>()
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

        stage(Stage.ANALYZING, 0f)

        // ---------- 预处理 ----------
        var x = if (sampleRate != ANALYSIS_SR) Signals.resample(pcm, sampleRate, ANALYSIS_SR) else pcm
        x = normalize(x)
        val duration = x.size.toDouble() / ANALYSIS_SR
        if (duration < 3.0) throw EngineException(ErrorCode.TOO_SHORT, "Audio shorter than 3 seconds")
        if (Signals.rmsDb(x) < -60.0) {
            throw EngineException(ErrorCode.SILENT_AUDIO, "Audio is silent")
        }
        mark("preprocess")

        // ---------- 谱分析 ----------
        stage(Stage.ANALYZING, 0.15f)
        var mag: Spec? = Spectrogram.stft(x)
        stage(Stage.ANALYZING, 0.5f)
        val (harmRaw, percRaw) = Spectrogram.hpss(mag!!)
        var harm: Spec? = harmRaw
        var perc: Spec? = percRaw
        stage(Stage.ANALYZING, 0.8f)
        val logSpec = Spectrogram.logSpec(harm!!)
        harm = null // 半音谱已提取，释放 30MB 级数组
        mark("stft")

        // ---------- 音高显著度 ----------
        stage(Stage.ANALYZING, 0.9f)
        val salience = Spectrogram.salience(logSpec)
        stage(Stage.ANALYZING, 1f)
        mark("salience")

        // ---------- 节拍 ----------
        stage(Stage.RHYTHM, 0.1f)
        val onset = Rhythm.onsetEnvelope(mag!!)
        val tempo = Rhythm.estimateTempo(onset)
        var bpm = params.bpmOverride ?: tempo.bpm
        var bpmConf = tempo.confidence
        stage(Stage.RHYTHM, 0.6f)
        val beatFrames = Rhythm.trackBeats(onset, bpm)
        var beatTimes = DoubleArray(beatFrames.size) { beatFrames[it] / FPS }
        if (beatTimes.size < 4) {
            warnings.add("节拍检测不稳定，使用固定 BPM 网格")
            bpm = params.bpmOverride ?: 120.0
            bpmConf = 0.0
            val list = ArrayList<Double>()
            var t = 0.0
            val step = 60.0 / bpm
            while (t < duration) {
                list.add(t)
                t += step
            }
            beatTimes = list.toDoubleArray()
        }
        stage(Stage.RHYTHM, 1f)
        mark("rhythm")

        // ---------- 低音（先算，用于抵消其对旋律的污染） ----------
        stage(Stage.PITCH, 0.05f)
        val energyDb = Spectrogram.energyDb(mag!!)
        val bassTrack = PitchTracker.track(
            salience, 24, 55, restCost = 0.95f, lamStep = 0.25f, lamJump = 0.9f
        )
        val smoothedBass = PitchTracker.smoothPitch(bassTrack.midi, 7)
        val bassRaw = Transcription.mergeRepeats(
            Transcription.segmentNotes(bassTrack.copy(midi = smoothedBass), energyDb, minDur = 0.09),
            maxGap = 0.06
        )
        stage(Stage.PITCH, 0.4f)
        checkCancel()

        // ---------- 旋律 ----------
        // 硬切 58 以下 + 抵消低音谐波：主旋律几乎不会低于 A#3，贝斯谐波是最大的干扰源
        val melodySpec = Spectrogram.cancelBass(logSpec, smoothedBass, floorPitch = 58)
        val salienceMelody = Spectrogram.salience(melodySpec)
        val melodyTrack = PitchTracker.track(salienceMelody, 58, 84)
        val melodyConfidence = melodyTrack.confidence
        val smoothedMelody = PitchTracker.smoothPitch(melodyTrack.midi, 5)
        val melodyRaw = Transcription.mergeRepeats(
            Transcription.segmentNotes(melodyTrack.copy(midi = smoothedMelody), energyDb)
        )
        // ---------- 调性 / 和弦 ----------
        stage(Stage.RHYTHM, 0.2f)
        val chroma = Harmony.chroma(logSpec, 48, 84)
        val (keyRoot, keyMode, keyConf) = Harmony.detectKey(chroma, melodyRaw)
        val nBeats = maxOf(1, beatTimes.size - 1)
        val beatChroma = Array(nBeats) { FloatArray(12) }
        for (i in 0 until nBeats) {
            val f0 = (beatTimes[i] * FPS).toInt()
            val f1 = (beatTimes[i + 1] * FPS).toInt()
            if (f1 <= f0 || f0 >= chroma.frames) continue
            val end = minOf(f1, chroma.frames)
            for (t in f0 until end) {
                for (c in 0 until 12) beatChroma[i][c] += chroma[t, c]
            }
            val count = (end - f0).toFloat()
            for (c in 0 until 12) beatChroma[i][c] /= count
        }
        val chords = Harmony.detectChords(beatChroma)
        val drums = Harmony.detectDrums(perc!!, mag!!)
        perc = null // 鼓点分析完成，释放
        mag = null
        mark("harmony")

        // ---------- 量化 ----------
        stage(Stage.RHYTHM, 0.9f)
        val phase = if (beatTimes.isNotEmpty()) beatTimes[0] else 0.0
        var melody = Transcription.quantize(melodyRaw, bpm, phase, params.quantizeStrength)
        if (params.snapToKey && keyConf >= 0.6f) {
            melody = Transcription.snapToKey(melody, keyRoot, keyMode, bpm)
        }
        melody = Transcription.limitDensity(melody, maxPerWindow = 6)
        var bass = Transcription.quantize(
            notes = bassRaw,
            bpm = bpm,
            phase = phase,
            strength = 0.8f,
            minTicks = 6
        )
        bass = Transcription.limitDensity(bass, maxPerWindow = 4)
        mark("quantize")

        if (melody.isEmpty() && bass.isEmpty()) {
            throw EngineException(ErrorCode.NO_PITCH_FOUND, "No melody or bass detected")
        }
        if (melodyConfidence < 0.25f) {
            warnings.add("旋律识别置信度较低，转换结果可能偏离原曲")
        }
        if (melodyRaw.isEmpty()) {
            warnings.add("未识别到明确旋律，使用和弦与低音重建")
        }

        val events = MusicEvents(
            bpm = bpm, beatTimes = beatTimes, melody = melody, bass = bass,
            chords = chords, drums = drums, keyRoot = keyRoot, keyMode = keyMode,
            duration = duration
        )

        // ---------- 编曲 ----------
        stage(Stage.ARRANGING, 0.2f)
        val chipEvents = Arranger(params).arrange(events)
        stage(Stage.ARRANGING, 1f)
        mark("arrange")

        // ---------- 合成 ----------
        stage(Stage.SYNTHESIZING, 0f)
        val style = Styles.of(params.style)
        val env = EnvelopeConfig(style.attack, style.decay, style.sustain, style.release)
        val synth = NesSynth(params.outputSampleRate)
        val renderedDuration = duration / params.tempoScale.coerceIn(0.5f, 2.0f) + 0.35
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
            // 流式写盘：不额外分配 stereo/byte 缓冲（长音频更安全）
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
            durationSec = duration,
            bpm = bpm,
            bpmConfidence = bpmConf,
            keyLabel = "${Harmony.noteNames[keyRoot]} $keyMode",
            keyConfidence = keyConf.toDouble(),
            melodyNotes = melody.size,
            melodyConfidence = melodyConfidence.toDouble(),
            melodyRange = "vocal-bass-cancel",
            wideJump = 0.0,
            bassNotes = bass.size,
            chordSegments = chords.size,
            drumHits = drums.size,
            chipEvents = chipEvents.size,
            channelCounts = channelCounts,
            stageMillis = timings,
            warnings = warnings
        )
        stage(Stage.DONE, 1f)
        return ConversionResult(
            rendered = mastered,
            wavBytes = wav,
            diagnostics = diag,
            sampleRate = params.outputSampleRate,
            durationSec = mastered.size.toDouble() / params.outputSampleRate,
            melody = melody,
            bass = bass,
            chipEvents = chipEvents
        )
    }

    /** 以 95 分位帧 RMS 为参考归一到 -18dBFS。 */
    private fun normalize(x: FloatArray): FloatArray {
        val frame = maxOf(1, (0.05 * ANALYSIS_SR).toInt())
        val n = x.size / frame
        if (n == 0) return x
        val rms = FloatArray(n)
        for (i in 0 until n) {
            var sum = 0.0
            for (j in 0 until frame) {
                val v = x[i * frame + j].toDouble()
                sum += v * v
            }
            rms[i] = Math.sqrt(sum / frame).toFloat()
        }
        rms.sort()
        val ref = rms[((n - 1) * 0.95).toInt()]
        if (ref <= 1e-5f) return x
        val gain = 10.0.pow(-18.0 / 20.0).toFloat() / ref
        return FloatArray(x.size) { x[it] * gain }
    }
}
