package com.pixeltune.audio.cli

import com.pixeltune.audio.ConversionPipeline
import com.pixeltune.audio.model.ChipStyle
import com.pixeltune.audio.model.EngineParams
import com.pixeltune.audio.model.Stage
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 命令行转换器（开发/验证用，不参与 Android 打包）：
 *
 *   ./gradlew :audioengine:convert -PcliArgs="input.wav output.wav nes"
 */
object EngineCli {

    @JvmStatic
    fun main(args: Array<String>) {
        if (args.size < 2) {
            println("用法: convert <input.wav> <output.wav> [nes|gameboy|arcade|retro]")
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

        val (pcm, rate) = readWav(input)
        println("输入: ${input.name}  ${"%.1f".format(pcm.size.toDouble() / rate)}s  ${rate}Hz")

        val started = System.currentTimeMillis()
        var lastStage: Stage? = null
        val result = ConversionPipeline.convert(
            pcm = pcm,
            sampleRate = rate,
            params = EngineParams(style = style),
            onProgress = { stage, p ->
                if (stage != lastStage) {
                    lastStage = stage
                    print("\r${stage.label} ...          ")
                }
            }
        )
        println("\r完成，用时 ${System.currentTimeMillis() - started} ms")
        output.writeBytes(result.wavBytes)

        // 可选：导出引擎实际使用的主旋律音符（CSV + 正弦试听），便于人工核对
        if (args.getOrNull(3) == "notes") {
            writeMelody(result, output.parentFile ?: File("."), output.nameWithoutExtension)
        }
        if (args.getOrNull(3) == "stems") {
            writeStems(result, output.parentFile ?: File("."), output.nameWithoutExtension)
        }
        println("输出: ${output.absolutePath}")
        println("诊断: ${result.diagnostics.toJson()}")
    }

    /** 逐声道导出（调试用）：可只听 pulse1，判断旋律本身对不对。 */
    private fun writeStems(result: com.pixeltune.audio.ConversionResult, dir: File, base: String) {
        val style = com.pixeltune.audio.arrange.Styles.of(com.pixeltune.audio.model.ChipStyle.NES_CLASSIC)
        val env = com.pixeltune.audio.synth.EnvelopeConfig(style.attack, style.decay, style.sustain, style.release)
        val dur = result.durationSec
        val synth = com.pixeltune.audio.synth.NesSynth(44100)
        for (ch in listOf("pulse1", "pulse2", "triangle", "noise")) {
            val subset = result.chipEvents.filter { it.channel == ch }
            if (subset.isEmpty()) continue
            val mix = synth.render(subset, dur, env)
            val mastered = com.pixeltune.audio.synth.Mastering.finalize(mix, 44100)
            com.pixeltune.audio.render.WavWriter.writeToFile(
                File(dir, "${base}_$ch.wav"), mastered, 44100, 1
            )
        }
        // 旋律 + 和声（两个脉冲）
        val pulses = result.chipEvents.filter { it.channel == "pulse1" || it.channel == "pulse2" }
        val mix2 = synth.render(pulses, dur, env)
        com.pixeltune.audio.render.WavWriter.writeToFile(
            File(dir, "${base}_pulses.wav"),
            com.pixeltune.audio.synth.Mastering.finalize(mix2, 44100), 44100, 1
        )
        println("stems: 已输出 pulse1/pulse2/triangle/noise/pulses")
    }

    /** 导出主旋律音符：CSV + 正弦渲染（调试用）。 */
    private fun writeMelody(result: com.pixeltune.audio.ConversionResult, dir: File, base: String) {
        val csv = File(dir, "${base}_melody.csv")
        csv.writeText(buildString {
            append("start_sec,dur_sec,midi\n")
            for (n in result.melody) {
                append("%.3f,%.3f,%d\n".format(n.start, n.dur, n.pitch))
            }
        })
        val sr = 22050
        val total = ((result.melody.maxOfOrNull { it.start + it.dur } ?: 0.0) * sr).toInt() + 1
        val buf = FloatArray(total)
        for (n in result.melody) {
            val f = 440.0 * Math.pow(2.0, (n.pitch - 69) / 12.0)
            val s0 = (n.start * sr).toInt().coerceIn(0, total - 1)
            val len = (n.dur * sr).toInt().coerceAtMost(total - s0)
            for (i in 0 until len) {
                val t = i.toDouble() / sr
                val env = minOf(1.0, t / 0.01, (n.dur - t) / 0.02).coerceAtLeast(0.0)
                buf[s0 + i] += (0.25 * Math.sin(2 * Math.PI * f * t) * env).toFloat()
            }
        }
        com.pixeltune.audio.render.WavWriter.writeToFile(
            File(dir, "${base}_melody.wav"), buf, sr, 1
        )
        println("melody: ${csv.absolutePath} (${result.melody.size} notes)")
    }

    private fun readWav(file: File): Pair<FloatArray, Int> {
        val bytes = file.readBytes()
        require(String(bytes, 0, 4) == "RIFF" && String(bytes, 8, 4) == "WAVE") { "仅支持 WAV 输入" }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 12
        var channels = 2
        var rate = 44100
        var bits = 16
        var dataOffset = -1
        var dataSize = 0
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4)
            val size = buf.getInt(pos + 4)
            when (id) {
                "fmt " -> {
                    channels = buf.getShort(pos + 10).toInt()
                    rate = buf.getInt(pos + 12)
                    bits = buf.getShort(pos + 22).toInt()
                }
                "data" -> {
                    dataOffset = pos + 8
                    dataSize = size
                    break
                }
            }
            pos += 8 + size + (size and 1)
        }
        require(dataOffset > 0 && bits == 16) { "仅支持 16bit PCM WAV" }
        val frames = dataSize / (2 * channels)
        val out = FloatArray(frames)
        var p = dataOffset
        for (i in 0 until frames) {
            var sum = 0f
            for (c in 0 until channels) {
                sum += buf.getShort(p) / 32768f
                p += 2
            }
            out[i] = sum / channels
        }
        return out to rate
    }
}
