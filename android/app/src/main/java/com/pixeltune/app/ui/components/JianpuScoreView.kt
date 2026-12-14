package com.pixeltune.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixeltune.app.ui.theme.Outline
import com.pixeltune.app.ui.theme.Surface2
import com.pixeltune.app.ui.theme.TextPrimary
import com.pixeltune.app.ui.theme.TextSecondary
import com.pixeltune.app.ui.theme.Violet

/**
 * 简谱只读预览：把识别出的文本按谱面排版。
 *
 * 只改变呈现，不改数据：数字仍然是原文本里的数字，
 * 只是把八度点、减时线、附点、延长线和小节线画出来。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun JianpuScoreView(
    text: String,
    modifier: Modifier = Modifier
) {
    val parsed = remember(text) { JianpuNotation.parse(text) }
    Column(modifier.fillMaxWidth()) {
        if (parsed.header.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                parsed.header.forEach { (k, v) ->
                    Text(
                        "$k=$v",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Surface2)
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        parsed.lines.forEach { measures ->
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                measures.forEach { measure ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        measure.glyphs.forEach { glyph ->
                            GlyphView(glyph)
                        }
                        if (measure.bar) {
                            Box(
                                Modifier
                                    .padding(horizontal = 4.dp)
                                    .width(1.5.dp)
                                    .height(42.dp)
                                    .background(Outline)
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun GlyphView(glyph: JianpuNotation.Glyph) {
    when {
        glyph.bar -> Box(
            Modifier
                .padding(horizontal = 4.dp)
                .width(1.5.dp)
                .height(42.dp)
                .background(Outline)
        )
        glyph.dash -> Text(
            "—",
            color = TextSecondary,
            fontSize = 18.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(26.dp)
        )
        glyph.chord -> Text(
            glyph.raw,
            color = Violet,
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
        else -> Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.width(24.dp)
        ) {
            DotRow(count = glyph.up, color = TextSecondary, modifier = Modifier.height(9.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                if (glyph.accidental.isNotEmpty()) {
                    Text(
                        glyph.accidental,
                        color = Violet,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    glyph.digit,
                    color = TextPrimary,
                    fontSize = 19.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium
                )
                if (glyph.dot) {
                    Text("·", color = TextPrimary, fontSize = 14.sp)
                }
            }
            DotRow(count = glyph.down, color = TextSecondary, modifier = Modifier.height(9.dp))
            Underlines(count = glyph.under, modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun DotRow(
    count: Int,
    color: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    if (count <= 0) {
        Box(modifier.fillMaxWidth())
        return
    }
    Canvas(modifier.fillMaxWidth()) {
        val radius = 1.5.dp.toPx()
        val gap = 6.dp.toPx()
        val total = (count - 1) * gap
        var x = size.width / 2f - total / 2f
        repeat(count.coerceAtMost(3)) {
            drawCircle(color, radius, Offset(x, size.height / 2f))
            x += gap
        }
    }
}

@Composable
private fun Underlines(count: Int, modifier: Modifier = Modifier) {
    if (count <= 0) {
        Box(modifier.fillMaxWidth())
        return
    }
    Canvas(modifier.fillMaxWidth()) {
        val y0 = size.height - 1.dp.toPx()
        repeat(count.coerceAtMost(2)) { i ->
            val y = y0 - i * 3.dp.toPx()
            drawLine(
                color = TextSecondary,
                start = Offset(size.width * 0.05f, y),
                end = Offset(size.width * 0.95f, y),
                strokeWidth = 1.2.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}

/** 简谱文本 → 谱面 token（纯函数，便于单测与调试）。 */
internal object JianpuNotation {

    data class Glyph(
        val digit: String = "",
        val up: Int = 0,
        val down: Int = 0,
        val under: Int = 0,
        val dot: Boolean = false,
        val dash: Boolean = false,
        val bar: Boolean = false,
        val chord: Boolean = false,
        val accidental: String = "",
        val raw: String = ""
    )

    data class Measure(val glyphs: List<Glyph>, val bar: Boolean = true)

    data class Parsed(val header: List<Pair<String, String>>, val lines: List<List<Measure>>)

    private val tokenRegex = Regex("\\([^)]*\\)|\\||[^\\s|]+")

    fun parse(text: String): Parsed {
        val header = ArrayList<Pair<String, String>>()
        val lines = ArrayList<List<Measure>>()
        for (rawLine in text.lines()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val lower = line.lowercase()
            if (lower.startsWith("key") || lower.startsWith("bpm") ||
                lower.startsWith("time") || lower.startsWith("1=") ||
                lower.startsWith("title") || lower.startsWith("曲名") ||
                lower.startsWith("歌名") || lower.startsWith("标题")
            ) {
                val k = line.substringBefore('=').trim()
                val v = line.substringAfter('=', "").trim()
                if (k.isNotEmpty()) header.add(k to v)
                continue
            }
            val measures = parseLine(line)
            if (measures.isNotEmpty()) lines.add(measures)
        }
        return Parsed(header, lines)
    }

    private fun parseLine(line: String): List<Measure> {
        val measures = ArrayList<Measure>()
        var current = ArrayList<Glyph>()
        for (match in tokenRegex.findAll(line)) {
            val token = match.value
            if (token == "|" || token.startsWith(":") || token.all { it == '|' }) {
                measures.add(Measure(current, bar = true))
                current = ArrayList()
                continue
            }
            val glyph = parseToken(token)
            current.add(glyph)
            // 模型常把延音写成 "1-"（无空格）：拆成数字 + 延音线。
            if (token.length > 1 && token.endsWith("-") && !glyph.dash) {
                current.add(Glyph(dash = true))
            }
        }
        if (current.isNotEmpty()) measures.add(Measure(current, bar = false))
        return measures
    }

    private fun parseToken(token: String): Glyph {
        if (token.startsWith("(")) {
            return Glyph(chord = true, raw = token)
        }
        if (token.startsWith("-")) {
            return Glyph(dash = true)
        }
        var i = 0
        var accidental = ""
        while (i < token.length && token[i] in "#b♯♭") {
            accidental += token[i]
            i++
        }
        if (i >= token.length || token[i] !in '0'..'7') {
            return Glyph(chord = true, raw = token)
        }
        val digit = token[i].toString()
        val rest = token.substring(i + 1)
        return Glyph(
            digit = digit,
            up = rest.count { it == '\'' || it == '’' },
            down = rest.count { it == ',' || it == '，' },
            under = rest.count { it == '_' },
            dot = rest.contains('.') || rest.contains('·'),
            accidental = accidental,
            raw = token
        )
    }
}
