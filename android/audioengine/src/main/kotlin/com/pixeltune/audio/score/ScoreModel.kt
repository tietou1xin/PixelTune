package com.pixeltune.audio.score

/**
 * 乐谱输入的内部事件模型（与音频分析产出的 MusicEvents 解耦）。
 *
 * 一个 ScoreNote 是一个"绝对"音符：绝对音高（MIDI）、起始/时长（以四分音符=拍 为单位），
 * 由解析器（MIDI / MusicXML / 简谱）产出，再经 ScoreToEvents 分声部映射成 MusicEvents。
 */
data class ScoreNote(
    val pitch: Int,          // MIDI 音高 0..127
    val startBeat: Double,   // 以拍为单位（四分音符）
    val durBeats: Double,
    val velocity: Float = 0.8f,
    val channelIndex: Int = 0, // 来源 MIDI 通道/轨道/声部，用于分声部
    val voiceHint: VoiceHint = VoiceHint.UNKNOWN
)

enum class VoiceHint { UNKNOWN, MELODY, HARMONY, BASS, DRUM }

/**
 * 一个音轨：若干音符 + 是否为打击轨。
 */
data class ScoreTrack(
    val name: String,
    val notes: List<ScoreNote>,
    val isDrumTrack: Boolean = false
)

/**
 * 解析后的乐谱：音轨集合 + 全局速度地图。
 *
 * bpm 取首段速度；beatTimes 不在此生成（由 ScoreToEvents 依据 bpm 与总拍数合成）。
 * 若为变速曲目，先把各音符换算成"绝对拍"，用统一 bpm 近似（v1 不处理变速细节）。
 */
data class ParsedScore(
    val tracks: List<ScoreTrack>,
    val bpm: Double,
    val timeSigNumerator: Int = 4,
    val timeSigDenominator: Int = 4,
    val title: String = "",
    val warnings: List<String> = emptyList()
) {
    val totalBeats: Double
        get() = tracks.flatMap { it.notes }.maxOfOrNull { it.startBeat + it.durBeats } ?: 0.0
}
