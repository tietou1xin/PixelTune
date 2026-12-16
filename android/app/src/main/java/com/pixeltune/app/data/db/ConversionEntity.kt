package com.pixeltune.app.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "conversions")
data class ConversionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val sourceUri: String,
    val sourceName: String,
    val style: String,
    val quality: String,
    val createdAt: Long,
    val durationSec: Double,
    val outputPath: String?,
    val status: String,
    val bpm: Double = 0.0,
    val keyLabel: String = "",
    val melodyConfidence: Double = 0.0,
    val diagnosticsJson: String = "{}",
    val warnings: String = "",
    /** 转换使用的乐谱副本路径（MIDI / MusicXML / 简谱文本），用于在结果里回看乐谱与识别误差。 */
    val scorePath: String? = null
)
