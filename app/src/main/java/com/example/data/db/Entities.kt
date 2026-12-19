package com.example.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "makamlar")
data class MakamEntity(
    @PrimaryKey val id: String,
    val ad: String,
    val karar: Int,
    val diziJson: String,
    val agirlikJson: String,
    val guclu: Int,
    val seyir: String,
    val ayirtediciJson: String,
    val varsayilanKararPerde: Int,
    val renkHex: String,
    val dogrulanmali: Boolean,
    val isCustom: Boolean
)

@Entity(tableName = "learning_events")
data class LearningEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val makamId: String,
    val makamName: String,
    val histogramJson: String,
    val durationSec: Double,
    val weightMultiplier: Double, // 1.0 = Doğru, 2.0 = Düzeltilen, 1.5 = Öğret modu
    val avgBiasKoma: Double,
    val source: String, // "onay" | "duzeltme" | "ogret"
    val createdAtMs: Long
)

@Entity(tableName = "sessions")
data class SessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startedAtMs: Long,
    val durationMs: Long,
    val sourceType: String, // "mic" | "file"
    val primaryMakamId: String,
    val primaryMakamName: String,
    val primaryTonicName: String,
    val segmentsJson: String,
    val modulationsJson: String,
    val histogramJson: String,
    val avgAbsDeviation: Double,
    val savedAudioPath: String?
)
