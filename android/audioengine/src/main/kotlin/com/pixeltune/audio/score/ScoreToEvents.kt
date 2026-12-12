package com.pixeltune.audio.score

import com.pixeltune.audio.analysis.Chord
import com.pixeltune.audio.analysis.DrumHit
import com.pixeltune.audio.analysis.Harmony
import com.pixeltune.audio.transcribe.MusicEvents
import com.pixeltune.audio.transcribe.Note
import com.pixeltune.audio.transcribe.PPQ
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 乐谱 → MusicEvents 分声部映射（乐谱转 8-bit 的核心智能）。
 *
 * 输入：解析后的 ParsedScore（含多轨/多通道音符）。
 * 输出：与音频分析一致的 MusicEvents，交由现有 Arranger + NesSynth 合成。
 *
 * 规则（"谱子优先 + 自动补伴奏"）：
 * 1. 打击轨（MIDI 通道 9）→ drums（按音高粗分 kick/snare/hat）。
 * 2. 把每个音轨按音区归类：
 *    * 平均音高最高且音符时值较长的轨 → melody（主旋律）
 *    * 平均音高最低（贝斯音区 24..55 为主）的轨 → bass
 *    * 其余含多个同时发声音符的轨 → harmony（用于推断和弦）
 *    * 只有一个旋律轨的单声部谱 → melody，其余自动补
 * 3. 和弦：若存在和声轨，按小节聚合其音级推断三和弦；否则从旋律+贝斯推断；
 *    若什么和声信息都没有，则留空（Arranger 会自动按旋律补，不硬编）。
 * 4. 鼓：若谱子无鼓轨，可根据节奏密度自动补基础鼓（可配置）。
 */
object ScoreToEvents {

    /** 鼓的 MIDI 音高 → 类别（GM 鼓映射）。 */
    private fun drumKind(pitch: Int): String = when (pitch) {
        35, 36, 41, 43, 45, 47, 48, 50 -> "kick"
        38, 39, 40 -> "snare"
        42, 44, 46, 49, 51, 52, 53, 54, 55, 56, 57, 59 -> "hat"
        in 56..66 -> "hat"
        in 27..35 -> "kick"
        else -> if (pitch < 40) "kick" else if (pitch < 50) "snare" else "hat"
    }

    fun toMusicEvents(score: ParsedScore, autoDrums: Boolean = true): MusicEvents {
        val bpm = score.bpm.coerceIn(20.0, 400.0)
        val beatSec = 60.0 / bpm
        val warnings = ArrayList(score.warnings)

        val drumTracks = score.tracks.filter { it.isDrumTrack || it.notes.all { n -> n.voiceHint == VoiceHint.DRUM } }
        val tonalTracks = score.tracks.filter { it !in drumTracks }

        // ---- 鼓 ----
        val drums = ArrayList<DrumHit>()
        for (tr in drumTracks) {
            for (n in tr.notes) {
                drums.add(
                    DrumHit(
                        timeSec = n.startBeat * beatSec,
                        kind = drumKind(n.pitch),
                        velocity = n.velocity.coerceIn(0.2f, 1f)
                    )
                )
            }
        }
        drums.sortBy { it.timeSec }

        // ---- 按音区/特征给每个音轨打分 ----
        val stats = tonalTracks.map { track -> trackStats(track) }
        val melodyIdx = pickMelody(stats)
        val bassIdx = pickBass(stats, exclude = melodyIdx)
        val harmonyIdxs = stats.indices.filter { it != melodyIdx && it != bassIdx && stats[it].isPolyphonic }

        fun notesOf(trackIdx: Int): List<Note> = tonalTracks[trackIdx].notes.map {
            Note(
                pitch = it.pitch,
                start = it.startBeat * beatSec,
                dur = max(0.03, it.durBeats * beatSec),
                velocity = it.velocity,
                source = "score"
            )
        }

        val melody = if (melodyIdx >= 0) notesOf(melodyIdx).sortedBy { it.start } else emptyList()
        var bass: List<Note> = if (bassIdx >= 0) notesOf(bassIdx).sortedBy { it.start } else emptyList()

        // 若没有独立贝斯轨，但从和声/旋律能推断和弦，则后面用和弦根音当贝斯（Arranger 会做）
        // 这里先不放占位，交给 Arranger 的"和弦根音补贝斯"逻辑。

        // ---- 和弦 ----
        var chords = buildChords(score.tracks, harmonyIdxs, melodyIdx, bassIdx, bpm, beatSec)

        // 纯旋律（简谱/单声部谱）：谱子没给和声，则按调性逐小节自动配和弦，
        // 交由 Arranger 生成贝斯与琶音伴奏（"谱子优先 + 自动补伴奏"）。
        val key = detectKeyFromNotes(melody, bass)
        if (chords.isEmpty() && melody.isNotEmpty()) {
            chords = autoHarmonize(melody, key.first, key.second, beatSec)
            if (chords.isNotEmpty()) warnings.add("已根据旋律自动生成和弦伴奏")
        }

        // ---- 自动鼓（谱子无鼓时补基础节奏）----
        val finalDrums: List<DrumHit> = if (drums.isEmpty() && autoDrums && melody.isNotEmpty()) {
            autoBasicDrums(melody, beatSec, bpm)
        } else drums

        val duration = score.totalBeats * beatSec + 0.5
        // 仅在确实没有贝斯轨、但有和弦时，给 bass 留空，让 Arranger 用根音补
        if (bass.isEmpty() && chords.isEmpty()) {
            warnings.add("乐谱未包含低音与和声，8-bit 伴奏将仅依据旋律推断")
        }

        // beatTimes：乐谱恒定速度，按拍生成
        val totalBeats = (duration / beatSec).toInt() + 2
        val beatTimes = DoubleArray(totalBeats) { it * beatSec }

        return MusicEvents(
            bpm = bpm,
            beatTimes = beatTimes,
            melody = melody,
            bass = bass,
            chords = chords,
            drums = finalDrums,
            keyRoot = key.first,
            keyMode = key.second,
            duration = duration
        )
    }

    // ------------------------------------------------------------------ //
    private data class TrackStats(
        val medianPitch: Int,
        val meanPitch: Double,
        val polyphonic: Boolean,
        val noteCount: Int,
        val avgDurBeats: Double,
        val lowRatio: Double,   // 音高 < 55 的比例（贝斯特征）
        val isPolyphonic: Boolean
    )

    private fun trackStats(track: ScoreTrack): TrackStats {
        val pitches = track.notes.map { it.pitch }.sorted()
        val median = if (pitches.isEmpty()) 60 else pitches[pitches.size / 2]
        val mean = if (pitches.isEmpty()) 60.0 else pitches.average()
        val lowRatio = if (pitches.isEmpty()) 0.0 else pitches.count { it < 55 }.toDouble() / pitches.size
        val avgDur = if (track.notes.isEmpty()) 1.0 else track.notes.map { it.durBeats }.average()
        // 复调判定：存在明显的同时发声音符（重叠）
        val poly = isPolyphonic(track.notes)
        return TrackStats(median, mean, poly, track.notes.size, avgDur, lowRatio, poly)
    }

    private fun isPolyphonic(notes: List<ScoreNote>): Boolean {
        if (notes.size < 2) return false
        val sorted = notes.sortedBy { it.startBeat }
        var overlaps = 0
        for (i in 0 until minOf(sorted.size - 1, 2000)) {
            if (sorted[i + 1].startBeat < sorted[i].startBeat + sorted[i].durBeats - 0.05) overlaps++
        }
        return overlaps > max(2, sorted.size / 10)
    }

    /** 旋律轨：音高最高、单声部、时值较长的优先。 */
    private fun pickMelody(stats: List<TrackStats>): Int {
        if (stats.isEmpty()) return -1
        var best = 0
        var bestScore = -1e9
        for (i in stats.indices) {
            val s = stats[i]
            var score = s.meanPitch
            if (!s.isPolyphonic) score += 20.0   // 单声部更像独立旋律
            score += (s.avgDurBeats.coerceAtMost(2.0)) * 3 // 长音更像旋律
            score += s.noteCount.coerceAtMost(200) * 0.05
            if (score > bestScore) {
                bestScore = score
                best = i
            }
        }
        return best
    }

    /** 贝斯轨：音高最低、低音区占比高。 */
    private fun pickBass(stats: List<TrackStats>, exclude: Int): Int {
        var best = -1
        var bestScore = 1e9
        for (i in stats.indices) {
            if (i == exclude) continue
            val s = stats[i]
            if (s.lowRatio < 0.35 && s.meanPitch > 60) continue
            val score = s.meanPitch - s.lowRatio * 20.0
            if (score < bestScore) {
                bestScore = score
                best = i
            }
        }
        return best
    }

    /**
     * 和弦：在和声轨上用"逐拍窗口 + 低音锚定"推断三和弦。
     *
     * 为什么逐拍而不是按小节：流行歌和弦常每 1–2 拍变化，按 4 拍小节聚合会把
     * 两个和弦混在一起导致误判。逐拍窗口后合并相邻同和弦，可自适应任意和弦节奏。
     *
     * 若没有和声轨，则用旋律+贝斯作为（稀疏）来源：此时只保留有足够音级证据的窗口。
     */
    private fun buildChords(
        tracks: List<ScoreTrack>, harmonyIdxs: List<Int>, melodyIdx: Int, bassIdx: Int,
        bpm: Double, beatSec: Double
    ): List<Chord> {
        val harmonyNotes = ArrayList<ScoreNote>()
        for (idx in harmonyIdxs) harmonyNotes.addAll(tracks[idx].notes)
        val hasHarmony = harmonyNotes.isNotEmpty()

        // 和弦来源：优先和声轨；没有时用旋律+贝斯（稀疏，仅在证据足够时保留）
        val chordSource: List<ScoreNote> = when {
            hasHarmony -> harmonyNotes
            else -> {
                val extra = ArrayList<ScoreNote>()
                if (melodyIdx >= 0) extra.addAll(tracks[melodyIdx].notes)
                if (bassIdx >= 0) extra.addAll(tracks[bassIdx].notes)
                extra
            }
        }
        if (chordSource.isEmpty()) return emptyList()

        val chords = ArrayList<Chord>()
        val minConf = if (hasHarmony) 0.35f else 0.5f
        val window = 1.0 // 一拍
        val maxBeat = chordSource.maxOf { it.startBeat + it.durBeats }
        var w = 0.0
        while (w < maxBeat - 1e-6) {
            val wEnd = w + window
            val pcCount = FloatArray(12)
            var total = 0f
            var bassPc = -1
            var bassPitch = 999
            var evidence = 0
            for (n in chordSource) {
                val s = max(n.startBeat, w)
                val e = minOf(n.startBeat + n.durBeats, wEnd)
                if (e <= s) continue
                val weight = (e - s).toFloat()
                val pc = ((n.pitch % 12) + 12) % 12
                pcCount[pc] += weight
                total += weight
                evidence++
                if (n.pitch < bassPitch) { bassPitch = n.pitch; bassPc = pc }
            }
            val startBeatIdx = w.roundToInt()
            val endBeatIdx = wEnd.roundToInt()
            if (total > 0f && (hasHarmony || evidence >= 2)) {
                val (root, quality, conf) = bestTriad(pcCount, bassPc)
                if (quality.isNotEmpty() && conf >= minConf) {
                    if (chords.isNotEmpty() && chords.last().root == root &&
                        chords.last().quality == quality && chords.last().endBeat == startBeatIdx
                    ) {
                        chords[chords.size - 1] = chords.last().copy(
                            endBeat = endBeatIdx,
                            confidence = maxOf(chords.last().confidence, conf)
                        )
                    } else {
                        chords.add(Chord(root, quality, startBeatIdx, endBeatIdx, conf))
                    }
                }
            }
            w = wEnd
        }
        // 合并过短的和弦（<1 拍）到前一个，减少抖动
        if (chords.size > 1) {
            val cleaned = ArrayList<Chord>()
            for (c in chords) {
                if (c.endBeat - c.startBeat < 1 && cleaned.isNotEmpty()) {
                    cleaned[cleaned.size - 1] = cleaned.last().copy(endBeat = c.endBeat)
                } else {
                    cleaned.add(c)
                }
            }
            return cleaned
        }
        return chords
    }

    /**
     * 纯旋律自动配和弦：按小节（4 拍）在调内三和弦中选出与旋律音级最匹配者。
     * 仅用于"谱子没有和声"的情况，让单声部旋律（简谱等）也有伴奏。
     *
     * @param beatSec 一拍时长（秒），由上层依据 bpm 给出。
     */
    private fun autoHarmonize(
        melody: List<Note>, keyRoot: Int, mode: String, beatSec: Double
    ): List<Chord> {
        if (melody.isEmpty() || beatSec <= 0.0) return emptyList()
        val scale = if (mode == "minor") intArrayOf(0, 2, 3, 5, 7, 8, 10) else intArrayOf(0, 2, 4, 5, 7, 9, 11)
        data class Triad(val rootPc: Int, val quality: String, val tones: IntArray)
        // 大调：I ii iii IV V vi；小调：i III iv v VI VII
        val qualities = if (mode == "minor")
            listOf("min", "maj", "min", "min", "maj", "maj")
        else
            listOf("maj", "min", "min", "maj", "maj", "min")
        val triads = ArrayList<Triad>()
        for (di in qualities.indices) {
            if (di >= scale.size) break
            val q = qualities[di]
            val deg = scale[di]
            val rp = ((keyRoot + deg) % 12 + 12) % 12
            // 三度按调内音推算：取该度数再上一级（更符合调内和弦）
            val thirdDeg = scale[(di + 2) % scale.size]
            val t1 = ((keyRoot + thirdDeg) % 12 + 12) % 12
            val t2 = ((keyRoot + scale[(di + 4) % scale.size]) % 12 + 12) % 12
            triads.add(Triad(rp, q, intArrayOf(rp, t1, t2)))
        }

        val barSec = 4 * beatSec
        val maxEnd = melody.maxOf { it.end }
        val chords = ArrayList<Chord>()
        var t = 0.0
        while (t < maxEnd - 1e-6) {
            val e = t + barSec
            val pc = FloatArray(12)
            var total = 0f
            for (n in melody) {
                val s = max(n.start, t)
                val en = minOf(n.end, e)
                if (en <= s) continue
                val w = (en - s).toFloat()
                pc[((n.pitch % 12) + 12) % 12] += w
                total += w
            }
            if (total > 0f) {
                var best: Triad? = null
                var bestScore = -1f
                for (tr in triads) {
                    var inSet = 0f
                    for (p in tr.tones) inSet += pc[p]
                    val score = inSet / total
                    if (score > bestScore) { bestScore = score; best = tr }
                }
                val startBeat = (t / beatSec).roundToInt()
                val endBeat = (e / beatSec).roundToInt()
                if (best != null && bestScore >= 0.45f) {
                    if (chords.isNotEmpty() && chords.last().root == best.rootPc &&
                        chords.last().quality == best.quality && chords.last().endBeat == startBeat) {
                        chords[chords.size - 1] = chords.last().copy(endBeat = endBeat)
                    } else {
                        chords.add(Chord(best.rootPc, best.quality, startBeat, endBeat,
                            bestScore.coerceIn(0f, 1f)))
                    }
                }
            }
            t = e
        }
        return chords
    }

    private fun bestTriad(pc: FloatArray, bassPc: Int): Triple<Int, String, Float> {
        var total = pc.sum()
        if (total <= 0f) return Triple(0, "", 0f)
        var bestRoot = 0
        var bestQuality = ""
        var bestScore = -1f
        for (root in 0 until 12) {
            for ((quality, third) in listOf("maj" to 4, "min" to 3)) {
                val tones = intArrayOf(root, (root + third) % 12, (root + 7) % 12)
                var inSet = 0f
                for (t in tones) inSet += pc[t]
                val score0 = inSet / total
                var score = score0
                if (bassPc == root) score += 0.15f // 低音锚定根音
                if (score > bestScore) {
                    bestScore = score
                    bestRoot = root
                    bestQuality = quality
                }
            }
        }
        return Triple(bestRoot, bestQuality, bestScore.coerceIn(0f, 1f))
    }

    /** 无鼓轨时，按旋律音符起点补基础 4/4 鼓（kick 每拍、snare 二四拍）。 */
    private fun autoBasicDrums(melody: List<Note>, beatSec: Double, bpm: Double): List<DrumHit> {
        if (melody.isEmpty()) return emptyList()
        val lastBeat = (melody.maxOf { it.end } / beatSec).toInt()
        val hits = ArrayList<DrumHit>()
        for (beat in 0..lastBeat) {
            val t = beat * beatSec
            hits.add(DrumHit(t, "kick", if (beat % 4 == 0) 0.9f else 0.6f))
            if (beat % 4 == 1 || beat % 4 == 3) hits.add(DrumHit(t, "snare", 0.75f))
            if (beat % 2 == 0) hits.add(DrumHit(t + beatSec * 0.5, "hat", 0.4f))
        }
        return hits
    }

    private fun detectKeyFromNotes(melody: List<Note>, bass: List<Note>): Pair<Int, String> {
        // 复用 Harmony 的音级相关法：构造 12 维音级分布
        val profile = FloatArray(12)
        for (n in melody) profile[((n.pitch % 12) + 12) % 12] += n.dur.toFloat()
        for (n in bass) profile[((n.pitch % 12) + 12) % 12] += n.dur.toFloat() * 0.3f
        var sum = profile.sum()
        if (sum <= 0f) return 0 to "major"
        for (i in 0 until 12) profile[i] /= sum
        val majorProfile = floatArrayOf(
            6.35f, 2.23f, 3.48f, 2.33f, 4.38f, 4.09f, 2.52f, 5.19f, 2.39f, 3.66f, 2.29f, 2.88f
        )
        val minorProfile = floatArrayOf(
            6.33f, 2.68f, 3.52f, 5.38f, 2.60f, 3.53f, 2.54f, 4.75f, 3.98f, 2.69f, 3.34f, 3.17f
        )
        var bestScore = -1e9f
        var bestRoot = 0
        var bestMode = "major"
        for (root in 0 until 12) {
            for (mode in 0..1) {
                val tmpl = if (mode == 0) majorProfile else minorProfile
                var tSum = 0f
                for (v in tmpl) tSum += v
                var num = 0f
                var dp = 0f
                var dt = 0f
                var meanP = 0f
                var meanT = 0f
                for (i in 0 until 12) { meanP += profile[i]; meanT += tmpl[(i - root + 12) % 12] / tSum }
                meanP /= 12f; meanT /= 12f
                for (i in 0 until 12) {
                    val p = profile[i] - meanP
                    val t = tmpl[(i - root + 12) % 12] / tSum - meanT
                    num += p * t; dp += p * p; dt += t * t
                }
                val corr = if (dp > 1e-9f && dt > 1e-9f) num / kotlin.math.sqrt(dp * dt) else 0f
                val score = corr + (if (mode == 0) 0.04f else 0f)
                if (score > bestScore) {
                    bestScore = score
                    bestRoot = root
                    bestMode = if (mode == 0) "major" else "minor"
                }
            }
        }
        return bestRoot to bestMode
    }
}
