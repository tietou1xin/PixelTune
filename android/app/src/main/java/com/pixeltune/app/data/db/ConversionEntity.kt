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
    val warnings: String = ""
)
