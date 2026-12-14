package com.pixeltune.audio.model

/** 芯片音源风格。不同风格对应真实不同的声道配置与合成参数。 */
enum class ChipStyle(val label: String, val description: String) {
    NES_CLASSIC("NES Classic", "红白机 2A03 音源：双脉冲 + 三角波贝斯 + 噪声鼓"),
    GAMEBOY("Game Boy", "掌机音源：双脉冲 + 4-bit 波表贝斯 + 噪声鼓"),
    ARCADE("Arcade", "街机风格：三脉冲、快速琶音、更亮的包络"),
    RETRO_SYNTH("Retro Synth", "复古合成：长释放、轻微颤音与下滑音"),
    MSX("MSX", "AY-3-8910：三方波 + 噪声，明亮紧凑的 8 位电脑音色"),
    C64_SID("C64 SID", "Commodore 64：脉冲/锯齿/三角 + 柔性滤波，厚实低音"),
    PICO8("PICO-8", "幻想主机：四通道脉冲/三角/噪声，短促明亮"),
    PC98_FM("PC-98 FM", "YM2203 风格：三路 2-op FM + 噪声，金属感强");
}

/** 转换质量档位（映射到引擎参数）。 */
enum class QualityPreset(val label: String) {
    CLEAN("清晰"),
    BALANCED("均衡"),
    DENSE("密集")
}

data class EngineParams(
    val style: ChipStyle = ChipStyle.NES_CLASSIC,
    val quality: QualityPreset = QualityPreset.BALANCED,
    val melodyRetention: Float = 0.85f,
    val complexity: Float = 0.55f,
    val tempoScale: Float = 1.0f,
    val quantizeStrength: Float = 0.85f,
    val snapToKey: Boolean = false,
    val addDrums: Boolean = true,
    val melodyPriority: Boolean = true,
    val bpmOverride: Double? = null,
    val seed: Long = 0x506978656CL,
    val outputSampleRate: Int = 44100
)

enum class Stage(val label: String) {
    DECODING("读取音频"),
    ANALYZING("分析音频"),
    PITCH("提取旋律"),
    RHYTHM("识别节奏"),
    ARRANGING("自动编曲"),
    SYNTHESIZING("芯片合成"),
    EXPORTING("写入文件"),
    DONE("完成")
}

data class Diagnostics(
    val durationSec: Double = 0.0,
    val bpm: Double = 0.0,
    val bpmConfidence: Double = 0.0,
    val keyLabel: String = "",
    val keyConfidence: Double = 0.0,
    val melodyNotes: Int = 0,
    val melodyConfidence: Double = 0.0,
    val melodyRange: String = "",
    val wideJump: Double = 0.0,
    val bassNotes: Int = 0,
    val chordSegments: Int = 0,
    val drumHits: Int = 0,
    val chipEvents: Int = 0,
    val channelCounts: Map<String, Int> = emptyMap(),
    val stageMillis: Map<String, Long> = emptyMap(),
    val warnings: List<String> = emptyList()
) {
    fun toJson(): String {
        fun esc(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"")
        val ch = channelCounts.entries.joinToString(",") { "\"${esc(it.key)}\":${it.value}" }
        val st = stageMillis.entries.joinToString(",") { "\"${esc(it.key)}\":${it.value}" }
        val warn = warnings.joinToString(",") { "\"${esc(it)}\"" }
        return buildString {
            append("{")
            append("\"duration\":${"%.2f".format(durationSec)},")
            append("\"bpm\":${"%.1f".format(bpm)},")
            append("\"bpmConfidence\":${"%.3f".format(bpmConfidence)},")
            append("\"key\":\"${esc(keyLabel)}\",")
            append("\"keyConfidence\":${"%.3f".format(keyConfidence)},")
            append("\"melodyNotes\":$melodyNotes,")
            append("\"melodyConfidence\":${"%.3f".format(melodyConfidence)},")
            append("\"melodyRange\":\"${esc(melodyRange)}\",")
            append("\"wideJump\":${"%.2f".format(wideJump)},")
            append("\"bassNotes\":$bassNotes,")
            append("\"chordSegments\":$chordSegments,")
            append("\"drumHits\":$drumHits,")
            append("\"chipEvents\":$chipEvents,")
            append("\"channels\":{$ch},")
            append("\"stageMillis\":{$st},")
            append("\"warnings\":[$warn]")
            append("}")
        }
    }
}

class ConversionCancelledException : Exception("Conversion cancelled")

class EngineException(val code: ErrorCode, message: String, cause: Throwable? = null) :
    Exception(message, cause)

enum class ErrorCode {
    UNSUPPORTED_FORMAT,
    DECODE_FAILED,
    TOO_SHORT,
    SILENT_AUDIO,
    NO_PITCH_FOUND,
    IO_ERROR,
    OOM,
    CANCELLED
}
