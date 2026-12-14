package com.pixeltune.app.util

import com.pixeltune.audio.model.ChipStyle

/** 导出文件名里使用的短风格名。 */
fun ChipStyle.shortName(): String = when (this) {
    ChipStyle.NES_CLASSIC -> "NES"
    ChipStyle.GAMEBOY -> "GB"
    ChipStyle.ARCADE -> "Arcade"
    ChipStyle.RETRO_SYNTH -> "Retro"
    ChipStyle.MSX -> "MSX"
    ChipStyle.C64_SID -> "SID"
    ChipStyle.PICO8 -> "PICO8"
    ChipStyle.PC98_FM -> "PC98"
}

fun styleShortName(styleEnumName: String): String = runCatching {
    ChipStyle.valueOf(styleEnumName).shortName()
}.getOrDefault(styleEnumName)
