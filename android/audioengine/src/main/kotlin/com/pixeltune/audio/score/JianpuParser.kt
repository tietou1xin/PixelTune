package com.pixeltune.audio.score

import kotlin.math.roundToInt

/**
 * 简谱（数字谱）文本解析器。
 *
 * 面向国内用户：直接用「1 2 3 5」这样的数字写旋律，比 MIDI/MusicXML 更直观。
 *
 * 文本格式（宽松，行首可带注释）：
 * ```
 * key=Bb          # 调性；也可写 1=Bb。加 m 表示小调，如 key=Dm
 * time=4/4        # 拍号，可省略（默认 4/4）
 * bpm=130         # 速度，可省略（默认 120）
 *
 * 1 1 1 5 | 5 5 5 1' | 6 6 5 4 | 3 3 3 0 |
 * ```
 *
 * 音符记号：
 * * `1`..`7`：调内级数（首调唱名，do=1）
 * * `0`：休止
 * * 后缀 `'`（可多个）升高八度，后缀 `,`（可多个）降低八度
 * * 时值（默认 1 拍=四分音符）：
 *   - 后缀 `_` 表示减半（八分音符），`__` 再减半（十六分）
 *   - 后缀 `-` 表示延长一拍（长音），可多个
 *   - 后缀 `.` 表示附点（×1.5）
 * * `|` 为小节分隔（仅排版用）
 * * `(1 3 5)` 表示同时发声的和弦（按括号分组）
 * * `#`/`b` 前缀作临时升降：`#4`、`b7`
 *
 * 简谱为单声部；伴奏（贝斯/琶音/鼓）由引擎自动配（见 ScoreToEvents.autoHarmonize）。
 */
object JianpuParser {

    class JianpuParseException(message: String) : IllegalArgumentException(message)

    private val NOTE_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    private val MAJOR_SCALE = intArrayOf(0, 2, 4, 5, 7, 9, 11)
    private val MINOR_SCALE = intArrayOf(0, 2, 3, 5, 7, 8, 10)

    fun parse(text: String): ParsedScore {
        var keyRootPc = 0
        var mode = "major"
        var bpm = 120.0
        var num = 4
        var den = 4
        var title = ""

        val body = StringBuilder()
        for (rawLine in text.lines()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#")) continue // 整行注释；不再把行内 # 当注释（调号可能是 1=#G）
            val lower = line.lowercase()
            // 任意位置出现速度都识别（bpm=130 / bm=130 / ♩=88）
            Regex("(?:bp?m|♩|♪)\\s*=?\\s*(\\d{2,3})").find(lower)?.let {
                it.groupValues[1].toDoubleOrNull()?.let { v -> if (v in 20.0..400.0) bpm = v }
            }
            if (lower.startsWith("title=") || lower.startsWith("title：") ||
                lower.startsWith("曲名=") || lower.startsWith("曲名：")
            ) {
                title = line.substringAfter('=').substringAfter('：').trim()
            } else if (lower.startsWith("key") || lower.startsWith("1=")) {
                // 容错：key=Bb / key Bb / keyb / 1=Bb / 1=#G
                var v = if ('=' in line) line.substringAfter('=') else line.removePrefix("key").removePrefix("Key")
                v = v.trim().trimStart(':', '：', '=')
                Regex("([#b♯♭]?)([A-Ga-g])([#b♯♭]?)(m?)").find(v.replace(" ", ""))?.let { mm ->
                    val name = mm.groupValues[2].uppercase() +
                        mm.groupValues[1] + mm.groupValues[3] + mm.groupValues[4].lowercase()
                    val (r, mode2) = parseKey(name)
                    keyRootPc = r; mode = mode2
                }
                // 1=G 4/4：同一行里的拍号
                Regex("(\\d)\\s*/\\s*(\\d)").find(v)?.let { tm ->
                    tm.groupValues[1].toIntOrNull()?.let { num = it }
                    tm.groupValues[2].toIntOrNull()?.let { den = it }
                }
            } else if (lower.startsWith("time=")) {
                val v = line.substringAfter('=').trim()
                val parts = v.split("/")
                parts.getOrNull(0)?.toIntOrNull()?.let { num = it }
                parts.getOrNull(1)?.toIntOrNull()?.let { den = it }
            } else {
                if (lower.startsWith("bpm") || lower.startsWith("time")) continue
                body.append(' ').append(line)
            }
        }

        val scale = if (mode == "minor") MINOR_SCALE else MAJOR_SCALE
        // 首调：1 定为 C4..B4 区间的对应音级
        val tonicMidi = 60 + keyRootPc

        val notes = ArrayList<ScoreNote>()
        var beat = 0.0
        val tokens = tokenize(body.toString())

        for (tok in tokens) {
            when {
                tok == "|" -> { /* 小节线，忽略 */ }
                tok.startsWith("(") && tok.endsWith(")") -> {
                    // 和弦分组：同时发声，取各音级，时值沿用第一音
                    val inner = tok.substring(1, tok.length - 1)
                    val subs = inner.split(',', ' ', '/').filter { it.isNotBlank() }
                    var dur = 1.0
                    var started = false
                    for (s in subs) {
                        val p = parseNoteToken(s, tonicMidi, scale) ?: continue
                        if (!started && p.second != null) { dur = p.second!!; started = true }
                        val midi = p.first ?: continue
                        notes.add(ScoreNote(midi, beat, midiDur(p, dur), 0.8f, 0,
                            VoiceHint.HARMONY))
                    }
                    beat += dur
                }
                tok.startsWith("(") -> {
                    // OCR 常丢失右括号：按顺序解析，避免把整段当成一个超长和弦
                    val subs = tok.removePrefix("(").split(Regex("[\\s|]+")).filter { it.isNotBlank() }
                    for (s in subs) {
                        val p = parseNoteToken(s, tonicMidi, scale) ?: continue
                        val dur = p.second ?: 1.0
                        val midi = p.first
                        if (midi != null) {
                            notes.add(ScoreNote(midi, beat, midiDur(p, dur), 0.8f, 0,
                                VoiceHint.MELODY))
                        }
                        beat += dur
                    }
                }
                else -> {
                    val parsed = parseNoteToken(tok, tonicMidi, scale) ?: continue
                    val dur = parsed.second ?: 1.0
                    val midi = parsed.first
                    if (midi != null) {
                        notes.add(ScoreNote(midi, beat, midiDur(parsed, dur), 0.8f, 0,
                            VoiceHint.MELODY))
                    }
                    beat += dur
                }
            }
        }
        if (notes.isEmpty()) throw JianpuParseException("简谱中没有解析到有效音符")

        val track = ScoreTrack("Jianpu", notes.sortedBy { it.startBeat })
        return ParsedScore(
            tracks = listOf(track),
            bpm = bpm,
            timeSigNumerator = num,
            timeSigDenominator = den,
            title = title,
            warnings = listOf("简谱为单声部，已自动生成伴奏")
        )
    }

    private fun midiDur(p: Pair<Int?, Double?>, fallback: Double): Double = fallback

    /** 解析一个音符 token；返回 (midi|rest->null, 时值拍)。无法解析返回 null。 */
    private fun parseNoteToken(tokRaw: String, tonic: Int, scale: IntArray): Pair<Int?, Double?>? {
        var tok = tokRaw.trim()
        if (tok.isEmpty()) return null
        var accidental = 0
        if (tok.startsWith("#")) { accidental = 1; tok = tok.substring(1) }
        else if (tok.startsWith("b") && tok.length > 1 && tok[1].isDigit()) { accidental = -1; tok = tok.substring(1) }
        if (tok.isEmpty()) return null
        val first = tok[0]
        if (first == '0') {
            // 休止：时值由后缀决定
            val dur = parseDurationSuffix(tok.substring(1))
            return Pair(null, dur)
        }
        val digit = first - '0'
        if (digit !in 1..7) return null
        var rest = tok.substring(1)
        // 八度标记
        var oct = 0
        while (rest.isNotEmpty() && (rest[0] == '\'' || rest[0] == ',')) {
            oct += if (rest[0] == '\'') 1 else -1
            rest = rest.substring(1)
        }
        val semi = scale[digit - 1] + accidental
        val midi = (tonic + semi + oct * 12)
        val dur = parseDurationSuffix(rest)
        return Pair(midi, dur)
    }

    /** 解析时值后缀：默认 1 拍；`_` 减半、`-` 加一拍、`.` 附点 ×1.5。 */
    private fun parseDurationSuffix(s: String): Double {
        var mul = 1.0
        var ext = 0.0
        var i = 0
        // 支持重复的 _ 与 - 与一个 .
        while (i < s.length) {
            when (s[i]) {
                '_' -> mul *= 0.5
                '-' -> ext += 1.0
                '.' -> mul *= 1.5
                else -> { /* 忽略其它 */ }
            }
            i++
        }
        return (mul + ext).coerceAtLeast(0.0625)
    }

    private fun tokenize(s: String): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var depth = 0
        for (c in s) {
            when {
                c == '(' -> {
                    if (depth == 0 && sb.isNotEmpty()) { out.add(sb.toString()); sb.clear() }
                    depth++
                    sb.append(c)
                }
                c == ')' -> { depth--; sb.append(c); if (depth == 0) { out.add(sb.toString()); sb.clear() } }
                depth > 0 -> sb.append(c)
                c == '|' -> { if (sb.isNotEmpty()) { out.add(sb.toString()); sb.clear() }; out.add("|") }
                c.isWhitespace() -> if (sb.isNotEmpty()) { out.add(sb.toString()); sb.clear() }
                else -> sb.append(c)
            }
        }
        if (sb.isNotEmpty()) out.add(sb.toString())
        return out
    }

    private fun parseKey(v: String): Pair<Int, String> {
        var s = v.trim()
        var minor = false
        if (s.endsWith("m") || s.endsWith("M") && s.length > 1 && s.all { it.isLetter() || it == '#' || it == 'b' }) {
            if (s.endsWith("m")) { minor = true; s = s.dropLast(1) }
        }
        if (s.lowercase().endsWith("min")) { minor = true; s = s.dropLast(3) }
        val pc = noteNameToPc(s)
        return pc to (if (minor) "minor" else "major")
    }

    private fun noteNameToPc(name: String): Int {
        val n = name.trim().replace("♭", "b").replace("♯", "#")
        val base = when (n.firstOrNull()?.uppercaseChar()) {
            'C' -> 0; 'D' -> 2; 'E' -> 4; 'F' -> 5; 'G' -> 7; 'A' -> 9; 'B' -> 11; else -> 0
        }
        var acc = 0
        for (i in 1 until n.length) {
            when (n[i]) { '#' -> acc++; 'b' -> acc-- }
        }
        return ((base + acc) % 12 + 12) % 12
    }
}
