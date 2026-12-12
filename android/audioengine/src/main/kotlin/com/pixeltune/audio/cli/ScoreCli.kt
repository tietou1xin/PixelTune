package com.pixeltune.audio.cli

import com.pixeltune.audio.model.ChipStyle
import com.pixeltune.audio.model.EngineParams
import com.pixeltune.audio.score.ScoreParser
import com.pixeltune.audio.score.ScorePipeline
import java.io.File

/**
 * 乐谱 → 8-bit 命令行转换器（开发/验证用）。
 *
 *   ./tools/gradle.sh :audioengine:score -PscoreArgs="input.mid output.wav [nes|gameboy|arcade|retro]"
 *
 * 也支持简谱文本（后续）：目前仅 MIDI。
 */
object ScoreCli {

    @JvmStatic
    fun main(args: Array<String>) {
        if (args.size < 2) {
            println("用法: score <input.mid> <output.wav> [nes|gameboy|arcade|retro]")
            return
        }
        val input = File(args[0])
        val output = File(args[1])
        val style = when (args.getOrNull(2)?.lowercase()) {
            "gameboy", "gb" -> ChipStyle.GAMEBOY
            "arcade" -> ChipStyle.ARCADE
            "retro", "retro_synth" -> ChipStyle.RETRO_SYNTH
            else -> ChipStyle.NES_CLASSIC
        }
        require(input.exists()) { "找不到输入文件: $input" }

        val score = ScoreParser.parse(input.name, input.readBytes())
        println("乐谱: ${input.name}  BPM=${"%.1f".format(score.bpm)}  轨数=${score.tracks.size}  " +
            "总音符=${score.tracks.sumOf { it.notes.size }}  时长≈${"%.1f".format(score.totalBeats * 60 / score.bpm)}s")
        for (t in score.tracks) {
            println("  - ${t.name}${if (t.isDrumTrack) " [鼓]" else ""}  ${t.notes.size} 音")
        }

        val started = System.currentTimeMillis()
        val result = ScorePipeline.convert(
            score = score,
            params = EngineParams(style = style),
            onProgress = { _, _ -> }
        )
        output.parentFile?.mkdirs()
        output.writeBytes(result.wavBytes)
        println("完成，用时 ${System.currentTimeMillis() - started} ms  时长 ${"%.1f".format(result.durationSec)}s")
        println("  melody=${result.melody.size}  bass=${result.bass.size}  chords=${result.chords}  " +
            "chipEvents=${result.chipEvents.size}")
        println("输出: ${output.absolutePath}")
    }
}
