package com.example.data

import android.content.Context
import com.example.R
import com.example.data.db.AppDao
import com.example.data.db.LearningEventEntity
import com.example.data.db.MakamEntity
import com.example.data.db.SessionEntity
import com.example.dsp.KomaSystem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

class MakamRepository(
    private val context: Context,
    private val dao: AppDao
) {
    val makamsFlow: Flow<List<Makam>> = dao.observeMakams().map { list ->
        list.map { it.toDomain() }
    }

    val learningEventsFlow: Flow<List<LearningEventEntity>> = dao.observeLearningEvents()

    /**
     * Deterministically aggregates PersonalTemplates from confirmed/corrected LearningEvents.
     * Deleting or undoing an individual event immediately and accurately updates the template!
     */
    val personalTemplatesFlow: Flow<Map<String, PersonalTemplate>> = learningEventsFlow.map { events ->
        val grouped = events.groupBy { it.makamId }
        val map = mutableMapOf<String, PersonalTemplate>()
        for ((makamId, evList) in grouped) {
            val accHist = DoubleArray(KomaSystem.BINS_PER_OCTAVE)
            var totalDur = 0.0
            var totalBiasWeighted = 0.0
            var totalWeight = 0.0
            var latestTs = 0L

            for (ev in evList) {
                val h = JsonCodec.jsonToDoubleArray(ev.histogramJson)
                val w = ev.weightMultiplier.coerceAtLeast(0.5)
                for (i in accHist.indices) {
                    accHist[i] += h[i] * w
                }
                totalDur += ev.durationSec
                totalBiasWeighted += ev.avgBiasKoma * w
                totalWeight += w
                if (ev.createdAtMs > latestTs) latestTs = ev.createdAtMs
            }

            // Normalize personal histogram peak to 1.0
            val maxVal = accHist.maxOrNull() ?: 0.0
            if (maxVal > 1e-9) {
                for (i in accHist.indices) accHist[i] /= maxVal
            }

            map[makamId] = PersonalTemplate(
                makamId = makamId,
                histogram = accHist,
                sessionCount = evList.size,
                totalDurationSec = totalDur,
                lastUpdatedMs = latestTs,
                avgBiasKoma = if (totalWeight > 0) totalBiasWeighted / totalWeight else 0.0
            )
        }
        map
    }

    val sessionsFlow: Flow<List<SessionEntity>> = dao.observeSessions()

    suspend fun ensureSeeded() = withContext(Dispatchers.IO) {
        if (dao.getMakamCount() == 0) {
            val rawJson = context.resources.openRawResource(R.raw.makamlar)
                .bufferedReader().use { it.readText() }
            val defaultMakams = JsonCodec.jsonToMakams(rawJson)
            dao.upsertMakams(defaultMakams.map { it.toEntity() })
        }
    }

    suspend fun resetDefaultMakams() = withContext(Dispatchers.IO) {
        val rawJson = context.resources.openRawResource(R.raw.makamlar)
            .bufferedReader().use { it.readText() }
        val defaultMakams = JsonCodec.jsonToMakams(rawJson)
        dao.upsertMakams(defaultMakams.map { it.toEntity() })
    }

    suspend fun saveMakam(makam: Makam) = withContext(Dispatchers.IO) {
        dao.upsertMakam(makam.toEntity())
    }

    suspend fun createCustomMakam(name: String): Makam = withContext(Dispatchers.IO) {
        val slug = name.trim().lowercase(Locale.forLanguageTag("tr"))
            .replace("ş", "s").replace("ğ", "g").replace("ü", "u")
            .replace("ö", "o").replace("ç", "c").replace("ı", "i")
            .replace("â", "a").replace("î", "i").replace("û", "u")
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
        val id = "custom_${slug}_${System.currentTimeMillis() % 10000}"
        val palette = listOf("#E5A93C", "#2FB3B5", "#E86A7A", "#46C98E", "#9F7AEA", "#F08C4B")
        val makam = Makam(
            id = id,
            ad = name.trim(),
            karar = 0,
            dizi = emptyList(), // Starts purely from personal template as requested!
            agirlik = emptyList(),
            guclu = 0,
            seyir = "cikici-inici",
            ayirtedici = emptyList(),
            varsayilanKararPerde = 9,
            renkHex = palette[(id.hashCode() and 0x7FFFFFFF) % palette.size],
            dogrulanmali = false,
            isCustom = true
        )
        dao.upsertMakam(makam.toEntity())
        makam
    }

    suspend fun deleteCustomMakam(id: String) = withContext(Dispatchers.IO) {
        dao.deleteCustomMakam(id)
        dao.deleteLearningEventsForMakam(id)
    }

    suspend fun recordLearningEvent(
        makam: Makam,
        histogram: DoubleArray,
        durationSec: Double,
        weightMultiplier: Double,
        avgBiasKoma: Double,
        source: String
    ): Long = withContext(Dispatchers.IO) {
        // Normalize histogram sum before storing
        val norm = histogram.copyOf()
        val sum = norm.sum()
        if (sum > 1e-9) {
            for (i in norm.indices) norm[i] /= sum
        }
        val entity = LearningEventEntity(
            makamId = makam.id,
            makamName = makam.ad,
            histogramJson = JsonCodec.doubleArrayToJson(norm),
            durationSec = durationSec.coerceAtLeast(1.0),
            weightMultiplier = weightMultiplier,
            avgBiasKoma = avgBiasKoma,
            source = source,
            createdAtMs = System.currentTimeMillis()
        )
        dao.insertLearningEvent(entity)
    }

    suspend fun restoreLearningEvent(event: LearningEventEntity) = withContext(Dispatchers.IO) {
        dao.insertLearningEvent(event)
    }

    suspend fun deleteLearningEvent(id: Long) = withContext(Dispatchers.IO) {
        dao.deleteLearningEventById(id)
    }

    suspend fun clearAllLearning() = withContext(Dispatchers.IO) {
        dao.clearAllLearningEvents()
    }

    suspend fun saveSession(entity: SessionEntity): Long = withContext(Dispatchers.IO) {
        dao.insertSession(entity)
    }

    suspend fun deleteSession(session: SessionEntity) = withContext(Dispatchers.IO) {
        dao.deleteSessionById(session.id)
        session.savedAudioPath?.let { path ->
            try {
                File(path).delete()
            } catch (_: Exception) {
            }
        }
    }

    suspend fun importMakamsFromJson(json: String): Int = withContext(Dispatchers.IO) {
        val parsed = JsonCodec.jsonToMakams(json)
        if (parsed.isNotEmpty()) {
            dao.upsertMakams(parsed.map { it.toEntity() })
        }
        parsed.size
    }

    fun exportLearningTemplatesToJson(
        templates: Map<String, PersonalTemplate>,
        events: List<LearningEventEntity>
    ): String {
        val root = JSONObject()
        root.put("exportedAtMs", System.currentTimeMillis())
        val templatesObj = JSONObject()
        for ((k, v) in templates) {
            templatesObj.put(k, JSONObject().apply {
                put("sessionCount", v.sessionCount)
                put("totalDurationSec", v.totalDurationSec)
                put("lastUpdatedMs", v.lastUpdatedMs)
                put("avgBiasKoma", v.avgBiasKoma)
                put("histogram", JSONArray(v.histogram.map { it }))
            })
        }
        root.put("templates", templatesObj)
        val eventsArr = JSONArray()
        for (e in events) {
            eventsArr.put(JSONObject().apply {
                put("makamId", e.makamId)
                put("makamName", e.makamName)
                put("durationSec", e.durationSec)
                put("weightMultiplier", e.weightMultiplier)
                put("source", e.source)
                put("createdAtMs", e.createdAtMs)
            })
        }
        root.put("events", eventsArr)
        return root.toString(2)
    }

    fun exportSessionsToJson(sessions: List<SessionEntity>): String {
        val ja = JSONArray()
        for (s in sessions) {
            ja.put(JSONObject().apply {
                put("id", s.id)
                put("startedAtMs", s.startedAtMs)
                put("durationMs", s.durationMs)
                put("sourceType", s.sourceType)
                put("primaryMakamName", s.primaryMakamName)
                put("primaryTonicName", s.primaryTonicName)
                put("avgAbsDeviation", s.avgAbsDeviation)
                put("segments", JSONArray(s.segmentsJson))
                put("modulations", JSONArray(s.modulationsJson))
            })
        }
        return ja.toString(2)
    }

    private fun MakamEntity.toDomain() = Makam(
        id = id,
        ad = ad,
        karar = karar,
        dizi = JsonCodec.jsonToIntList(diziJson),
        agirlik = JsonCodec.jsonToDoubleList(agirlikJson),
        guclu = guclu,
        seyir = seyir,
        ayirtedici = JsonCodec.jsonToIntList(ayirtediciJson),
        varsayilanKararPerde = varsayilanKararPerde,
        renkHex = renkHex,
        dogrulanmali = dogrulanmali,
        isCustom = isCustom
    )

    private fun Makam.toEntity() = MakamEntity(
        id = id,
        ad = ad,
        karar = karar,
        diziJson = JsonCodec.intListToJson(dizi),
        agirlikJson = JsonCodec.doubleListToJson(agirlik),
        guclu = guclu,
        seyir = seyir,
        ayirtediciJson = JsonCodec.intListToJson(ayirtedici),
        varsayilanKararPerde = varsayilanKararPerde,
        renkHex = renkHex,
        dogrulanmali = dogrulanmali,
        isCustom = isCustom
    )
}
