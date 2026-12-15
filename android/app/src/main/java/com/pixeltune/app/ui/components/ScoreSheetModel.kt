package com.pixeltune.app.ui.components

import com.pixeltune.audio.score.ParsedScore
import kotlin.math.ceil

/** 谱面里的一个音符（只保留绘制所需字段）。 */
data class SheetNote(
    val pitch: Int,
    val startBeat: Double,
    val durBeats: Double,
    val trackIndex: Int
)

/** 一行谱面（若干小节）。 */
data class SheetSystem(
    val index: Int,
    val startBeat: Double,
    val endBeat: Double,
    /** 第一小节的编号（从 1 开始）。 */
    val firstBar: Int,
    val barCount: Int,
    /** 与这一行时间范围有交集的音符。 */
    val notes: List<SheetNote>
)

/** 由 [ParsedScore] 生成的只读谱面数据。 */
data class ScoreSheet(
    val systems: List<SheetSystem>,
    /** 非鼓轨名称，下标即 [SheetNote.trackIndex]。 */
    val tracks: List<String>,
    val notes: List<SheetNote>,
    val minPitch: Int,
    val maxPitch: Int,
    val totalBars: Int,
    val totalBeats: Double,
    val beatsPerBar: Double,
    val timeSigNumerator: Int,
    val timeSigDenominator: Int,
    val barsPerSystem: Int,
    val hiddenDrumNotes: Int
)

/**
 * 把解析后的乐谱整理成滚动谱面：按小节切行，鼓轨隐藏，超出音域按实际音符计算。
 * 纯函数，便于单元测试。
 */
fun buildScoreSheet(score: ParsedScore, barsPerSystem: Int = 4): ScoreSheet {
    val num = score.timeSigNumerator.coerceIn(1, 16)
    val den = score.timeSigDenominator.coerceIn(1, 16)
    val beatsPerBar = num * 4.0 / den
    val bps = barsPerSystem.coerceAtLeast(1)

    val tracks = ArrayList<String>()
    val notes = ArrayList<SheetNote>()
    var drums = 0
    score.tracks.forEach { tr ->
        if (tr.isDrumTrack) {
            drums += tr.notes.size
            return@forEach
        }
        if (tr.notes.isEmpty()) return@forEach
        val idx = tracks.size
        tracks.add(tr.name.ifBlank { "声部 ${idx + 1}" })
        tr.notes.forEach { n ->
            notes.add(
                SheetNote(
                    pitch = n.pitch.coerceIn(0, 127),
                    startBeat = n.startBeat.coerceAtLeast(0.0),
                    durBeats = n.durBeats.coerceAtLeast(0.05),
                    trackIndex = idx
                )
            )
        }
    }

    val totalBeats = maxOf(
        score.totalBeats,
        notes.maxOfOrNull { it.startBeat + it.durBeats } ?: 0.0
    )
    val totalBars = if (totalBeats <= 0.0) 0 else ceil(totalBeats / beatsPerBar).toInt()
    val systemBeats = beatsPerBar * bps
    val systemCount = if (totalBars == 0) 0 else (totalBars + bps - 1) / bps

    val systems = ArrayList<SheetSystem>(systemCount)
    for (s in 0 until systemCount) {
        val sb = s * systemBeats
        val eb = sb + systemBeats
        val firstBar = s * bps + 1
        val barsHere = minOf(bps, totalBars - s * bps)
        val inSystem = notes.filter { it.startBeat < eb && it.startBeat + it.durBeats > sb }
        systems.add(SheetSystem(s, sb, eb, firstBar, barsHere, inSystem))
    }

    var minPitch = notes.minOfOrNull { it.pitch } ?: 60
    var maxPitch = notes.maxOfOrNull { it.pitch } ?: 72
    // 至少展示两个八度，避免单旋律时线条挤在一起
    if (maxPitch - minPitch < 24) {
        val mid = (maxPitch + minPitch) / 2
        minPitch = (mid - 12).coerceAtLeast(0)
        maxPitch = (mid + 12).coerceAtMost(127)
    }

    return ScoreSheet(
        systems = systems,
        tracks = tracks,
        notes = notes,
        minPitch = minPitch,
        maxPitch = maxPitch,
        totalBars = totalBars,
        totalBeats = totalBeats,
        beatsPerBar = beatsPerBar,
        timeSigNumerator = num,
        timeSigDenominator = den,
        barsPerSystem = bps,
        hiddenDrumNotes = drums
    )
}
