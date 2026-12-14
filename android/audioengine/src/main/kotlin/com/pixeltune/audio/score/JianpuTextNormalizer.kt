package com.pixeltune.audio.score

/**
 * 简谱文本清洗器（模型识谱输出 / 手动粘贴）。
 *
 * 视觉模型返回的简谱常混入标题、演唱者、歌词、排版符号等噪声；
 * 这里把结果整理成 [JianpuParser] 能直接解析的文本：
 *
 * - 提取 `key=` / `time=` / `bpm=` 头（支持 `1=#G`、`♩=88`）；
 * - 丢弃标题、作者、歌词等含大量中文的行；
 * - 只保留音符行，拆分粘连数字（`111` → `1 1 1`），保留 `|`、八度 `'`/`,`、时值 `_`/`-`/`.`；
 * - 容错 OCR 把小节线识别成 `l` / `I`，把重复记号识别成 `:`。
 *
 * 注意：模型仍可能读错八度点、减时线和附点；清洗只是格式整理，结果必须由用户校对。
 */
object JianpuTextNormalizer {

    private val CJK = Regex("[\\u3400-\\u4dbf\\u4e00-\\u9fff]")
    private val KEY1 = Regex("(?:1\\s*[=＝]\\s*|key\\s*[=:：]?\\s*)([#b♯♭]?[A-Ga-g][#b♯♭]?m?)", RegexOption.IGNORE_CASE)
    private val KEY2 = Regex("key\\s*([#b♯♭]?[A-Ga-g][#b♯♭]?m?)", RegexOption.IGNORE_CASE)
    private val BPM = Regex("(?:bpm|bm|♩|♪|\\uD834\\uDD1E|\\b[jJdD])\\s*[=＝]\\s*(\\d{2,3})")
    private val BPM_LOOSE = Regex("[=＝]\\s*(\\d{2,3})\\s*$")
    // OCR 常把 ♩ 识别成 1：1=88；真正的调号 1=G 后面不是纯数字
    private val BPM_MISREAD = Regex("(?:^|\\s)1\\s*[=＝]\\s*(\\d{2,3})(?=\\s|$)")
    private val TIME = Regex("(\\d)\\s*[/／]\\s*(\\d)")
    private val TITLE = Regex("(?:title|曲名|歌名|标题)\\s*[=:：]\\s*(.+)", RegexOption.IGNORE_CASE)

    fun normalize(raw: String): String {
        val text = normalizeChars(raw)
        var title: String? = null
        var key: String? = null
        var bpm: Int? = null
        var time: String? = null
        val body = ArrayList<String>()

        for (rawLine in text.lines()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            // 头信息：从整行里提取，不要求独占一行（如 “1=#G 4/4”）
            TITLE.find(line)?.let { title = it.groupValues[1].trim() }
            KEY1.find(line)?.let { m -> key = normalizeKey(m.groupValues[1]) }
                ?: KEY2.find(line)?.let { m -> key = normalizeKey(m.groupValues[1]) }
            BPM.find(line)?.let { m -> m.groupValues[1].toIntOrNull()?.let { bpm = it } }
                ?: BPM_MISREAD.find(line)?.let { m ->
                    m.groupValues[1].toIntOrNull()?.takeIf { it in 20..400 }?.let { bpm = it }
                }
                ?: BPM_LOOSE.find(line)?.takeIf { line.length <= 8 }?.let { m ->
                    m.groupValues[1].toIntOrNull()?.takeIf { it in 20..400 }?.let { bpm = it }
                }
            TIME.find(line)?.let { m -> time = "${m.groupValues[1]}/${m.groupValues[2]}" }

            val isHeader = TITLE.containsMatchIn(line) ||
                KEY1.containsMatchIn(line) || KEY2.containsMatchIn(line) ||
                BPM.containsMatchIn(line) || BPM_MISREAD.containsMatchIn(line) || TIME.containsMatchIn(line)
            if (isHeader) continue

            val cleaned = cleanBodyLine(line) ?: continue
            if (cleaned.isNotBlank()) body.add(cleaned)
        }

        val out = StringBuilder()
        title?.let { out.append("title=").append(it).append('\n') }
        key?.let { out.append("key=").append(it).append('\n') }
        time?.let { out.append("time=").append(it).append('\n') }
        bpm?.let { out.append("bpm=").append(it).append('\n') }
        body.forEach { out.append(it).append('\n') }
        return out.toString().trim()
    }

    /** 全角/乐谱符号 → 半角 ASCII。 */
    private fun normalizeChars(raw: String): String {
        val map = mapOf(
            '０' to '0', '１' to '1', '２' to '2', '３' to '3', '４' to '4',
            '５' to '5', '６' to '6', '７' to '7', '８' to '8', '９' to '9',
            '｜' to '|', '－' to '-', '—' to '-', '–' to '-', '＿' to '_',
            '’' to '\'', '‘' to '\'', '，' to ',', '。' to '.', '（' to '(',
            '）' to ')', '：' to ':', '／' to '/', '＝' to '=', '♯' to '#', '♭' to 'b'
        )
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            sb.append(map[ch] ?: ch)
        }
        return sb.toString()
    }

    /** `#G`/`bB`/`Bb`/`C#m` → 解析器接受的 `G#`/`Bb`/`Bb`/`C#m`。 */
    private fun normalizeKey(v: String): String? {
        val m = Regex("([#b]?)([A-Ga-g])([#b]?)(m?)").find(v.replace(" ", "")) ?: return null
        val pre = m.groupValues[1]
        val note = m.groupValues[2].uppercase()
        val post = m.groupValues[3]
        val mode = m.groupValues[4].lowercase()
        return (note + pre + post + mode).replace("##", "#").replace("bb", "b")
    }

    /**
     * 清洗一行谱面：去掉歌词/说明，保留记号；返回 null 表示这不是音符行。
     */
    private fun cleanBodyLine(line: String): String? {
        val cjk = CJK.findAll(line).count()
        val digits = line.count { it.isDigit() }
        // 标题、作者、歌词：中文多且音符少
        if (cjk >= 2 && cjk >= digits / 2) return null
        // 纯文字行
        if (digits == 0) return null

        var s = line
            .replace(Regex("[:：]"), "")
            .replace('l', '|')
            .replace('I', '|')
            .replace('!', '|')
        // 去掉中文与除记号外的字符
        s = s.filter { c ->
            c.isDigit() || c in "|()' ,_-. #b"
        }
        // 八度/时值符号与音符之间的空隙合并
        s = Regex("(\\d)\\s+('+)").replace(s, "$1$2")
        s = Regex("(\\d)\\s+(,+)").replace(s, "$1$2")
        s = Regex("(\\d)\\s+(_+)").replace(s, "$1$2")
        s = Regex("(\\d)\\s+(-+)").replace(s, "$1$2")
        // OCR 常把连续音符粘在一起（1111、66666）
        s = Regex("(?<=\\d)(?=\\d)").replace(s, " ")
        // 连续空白合并
        s = s.replace(Regex("\\s+"), " ").trim()
        if (s.count { it.isDigit() } < 3) return null
        return s
    }
}
