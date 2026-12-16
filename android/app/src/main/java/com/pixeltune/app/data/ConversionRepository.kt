package com.pixeltune.app.data

import android.content.Context
import android.net.Uri
import androidx.core.content.ContextCompat
import com.pixeltune.app.service.ConversionService
import com.pixeltune.app.data.db.ConversionEntity
import com.pixeltune.audio.model.EngineParams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File

class ConversionRepository(private val context: Context) {

    private val dao = AppDatabaseHolder.dao(context)

    val history: Flow<List<ConversionEntity>> = dao.observeAll()

    suspend fun get(id: Long): ConversionEntity? = withContext(Dispatchers.IO) { dao.getById(id) }

    suspend fun recent(limit: Int): List<ConversionEntity> =
        withContext(Dispatchers.IO) { dao.recent(limit) }

    suspend fun start(
        uri: Uri,
        title: String,
        durationSec: Double,
        mime: String,
        params: EngineParams
    ): Long = withContext(Dispatchers.IO) {
        val id = dao.insert(
            ConversionEntity(
                title = title,
                sourceUri = uri.toString(),
                sourceName = title,
                style = params.style.name,
                quality = params.quality.name,
                createdAt = System.currentTimeMillis(),
                durationSec = durationSec,
                outputPath = null,
                status = "RUNNING",
                bpm = 0.0,
                keyLabel = mime
            )
        )
        ContextCompat.startForegroundService(
            context,
            ConversionService.startIntent(context, id, uri, title, params)
        )
        id
    }

    suspend fun startScore(
        uri: Uri,
        fileName: String,
        title: String,
        formatLabel: String,
        params: EngineParams
    ): Long = withContext(Dispatchers.IO) {
        val id = dao.insert(
            ConversionEntity(
                title = title,
                sourceUri = uri.toString(),
                sourceName = fileName,
                style = params.style.name,
                quality = params.quality.name,
                createdAt = System.currentTimeMillis(),
                durationSec = 0.0,
                outputPath = null,
                status = "RUNNING",
                bpm = 0.0,
                keyLabel = "乐谱·$formatLabel"
            )
        )
        ContextCompat.startForegroundService(
            context,
            ConversionService.startScoreIntent(context, id, uri, fileName, title, params)
        )
        id
    }

    fun cancel() {
        context.startService(
            android.content.Intent(context, ConversionService::class.java)
                .setAction(ConversionService.ACTION_CANCEL)
        )
    }

    suspend fun delete(id: Long) = withContext(Dispatchers.IO) {
        val entity = dao.getById(id)
        entity?.outputPath?.let { path ->
            runCatching { File(path).delete() }
        }
        entity?.scorePath?.let { path ->
            runCatching { File(path).delete() }
        }
        runCatching { File(File(context.filesDir, "exports"), "pixeltune_${id}_ref.wav").delete() }
        dao.delete(id)
    }

    fun outputFile(id: Long): File = File(File(context.filesDir, "exports"), "pixeltune_$id.wav")
}

internal object AppDatabaseHolder {
    fun dao(context: Context) = com.pixeltune.app.data.db.AppDatabase.get(context).conversionDao()
}
