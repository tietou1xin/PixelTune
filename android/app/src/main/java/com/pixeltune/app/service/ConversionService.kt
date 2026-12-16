package com.pixeltune.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.pixeltune.app.MainActivity
import com.pixeltune.app.R
import com.pixeltune.app.audio.AudioDecoder
import com.pixeltune.app.data.ConversionBus
import com.pixeltune.app.data.ConversionState
import com.pixeltune.app.data.db.AppDatabase
import com.pixeltune.audio.ConversionPipeline
import com.pixeltune.audio.score.ReferenceSynth
import com.pixeltune.audio.score.ScoreParser
import com.pixeltune.audio.score.ScorePipeline
import com.pixeltune.audio.model.ChipStyle
import com.pixeltune.audio.model.ConversionCancelledException
import com.pixeltune.audio.model.EngineException
import com.pixeltune.audio.model.EngineParams
import com.pixeltune.audio.model.ErrorCode
import com.pixeltune.audio.model.QualityPreset
import com.pixeltune.audio.model.Stage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

class ConversionService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val cancelled = AtomicBoolean(false)
    private var currentId: Long = 0
    private var lastNotifiedStage: Stage? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val id = intent.getLongExtra(EXTRA_ID, 0L)
                currentId = id
                cancelled.set(false)
                val title = intent.getStringExtra(EXTRA_TITLE) ?: "转换中"
                startForeground(NOTIFICATION_ID, buildNotification(title, Stage.DECODING, 0f))
                scope.launch { runConversion(intent, id, title) }
            }
            ACTION_START_SCORE -> {
                val id = intent.getLongExtra(EXTRA_ID, 0L)
                currentId = id
                cancelled.set(false)
                val title = intent.getStringExtra(EXTRA_TITLE) ?: "乐谱转换"
                startForeground(NOTIFICATION_ID, buildNotification(title, Stage.ANALYZING, 0f))
                scope.launch { runScoreConversion(intent, id, title) }
            }
            ACTION_CANCEL -> {
                cancelled.set(true)
                ConversionBus.set(ConversionState.Cancelled)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun runConversion(intent: Intent, id: Long, title: String) {
        val uri = intent.getStringExtra(EXTRA_URI)?.let(Uri::parse)
        val style = runCatching { ChipStyle.valueOf(intent.getStringExtra(EXTRA_STYLE) ?: "") }
            .getOrDefault(ChipStyle.NES_CLASSIC)
        val quality = runCatching { QualityPreset.valueOf(intent.getStringExtra(EXTRA_QUALITY) ?: "") }
            .getOrDefault(QualityPreset.BALANCED)
        val params = EngineParams(
            style = style,
            quality = quality,
            melodyRetention = intent.getFloatExtra(EXTRA_MELODY, 0.85f),
            complexity = intent.getFloatExtra(EXTRA_COMPLEXITY, 0.55f),
            tempoScale = intent.getFloatExtra(EXTRA_TEMPO, 1.0f),
            addDrums = intent.getBooleanExtra(EXTRA_DRUMS, true),
            snapToKey = intent.getBooleanExtra(EXTRA_SNAP, true),
            bpmOverride = intent.getFloatExtra(EXTRA_BPM_OVERRIDE, 0f).takeIf { it > 0f }?.toDouble()
        )
        val dao = AppDatabase.get(this).conversionDao()

        try {
            if (uri == null) throw EngineException(ErrorCode.IO_ERROR, "无效的音频地址")

            ConversionBus.set(ConversionState.Running(id, title, Stage.DECODING, 0f, "解码中"))
            val decoded = AudioDecoder.decode(this, uri) { p ->
                notifyProgress(title, Stage.DECODING, p)
                ConversionBus.set(ConversionState.Running(id, title, Stage.DECODING, p, "解码中"))
            }

            val dir = File(filesDir, "exports").apply { mkdirs() }
            val outFile = File(dir, "pixeltune_${id}.wav")
            val result = ConversionPipeline.convert(
                pcm = decoded.pcm,
                sampleRate = decoded.sampleRate,
                params = params,
                onProgress = { stage, progress ->
                    notifyProgress(title, stage, progress)
                    ConversionBus.set(ConversionState.Running(id, title, stage, progress))
                },
                cancel = { cancelled.get() },
                outputFile = outFile
            )

            dao.markCompleted(
                id = id,
                path = outFile.absolutePath,
                status = "COMPLETED",
                diag = result.diagnostics.toJson(),
                warnings = result.diagnostics.warnings.joinToString(" | "),
                bpm = result.diagnostics.bpm,
                key = result.diagnostics.keyLabel,
                conf = result.diagnostics.melodyConfidence,
                duration = result.diagnostics.durationSec,
                scorePath = null
            )
            ConversionBus.set(ConversionState.Completed(id, title, outFile.absolutePath))
        } catch (e: ConversionCancelledException) {
            dao.updateStatus(id, "CANCELLED")
            ConversionBus.set(ConversionState.Cancelled)
        } catch (e: EngineException) {
            android.util.Log.e("PixelTune", "conversion failed: ${e.code}", e)
            val msg = messageFor(e.code)
            dao.updateStatus(id, "FAILED")
            ConversionBus.set(ConversionState.Failed(id, msg))
        } catch (e: OutOfMemoryError) {
            android.util.Log.e("PixelTune", "out of memory during conversion", e)
            dao.updateStatus(id, "FAILED")
            ConversionBus.set(ConversionState.Failed(id, "内存不足，请尝试更短的音频"))
        } catch (e: Exception) {
            android.util.Log.e("PixelTune", "unexpected conversion error", e)
            dao.updateStatus(id, "FAILED")
            ConversionBus.set(ConversionState.Failed(id, e.message ?: "转换失败"))
        } finally {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    /** 乐谱（MIDI / MusicXML / 简谱）→ 8-bit 的转换路径。 */
    private suspend fun runScoreConversion(intent: Intent, id: Long, title: String) {
        val uri = intent.getStringExtra(EXTRA_URI)?.let(Uri::parse)
        val params = EngineParams(
            style = runCatching { ChipStyle.valueOf(intent.getStringExtra(EXTRA_STYLE) ?: "") }
                .getOrDefault(ChipStyle.NES_CLASSIC),
            quality = runCatching { QualityPreset.valueOf(intent.getStringExtra(EXTRA_QUALITY) ?: "") }
                .getOrDefault(QualityPreset.BALANCED),
            melodyRetention = intent.getFloatExtra(EXTRA_MELODY, 1.0f),
            complexity = intent.getFloatExtra(EXTRA_COMPLEXITY, 0.55f),
            tempoScale = intent.getFloatExtra(EXTRA_TEMPO, 1.0f),
            addDrums = intent.getBooleanExtra(EXTRA_DRUMS, true)
        )
        val dao = AppDatabase.get(this).conversionDao()
        try {
            if (uri == null) throw EngineException(ErrorCode.IO_ERROR, "无效的乐谱地址")
            ConversionBus.set(ConversionState.Running(id, title, Stage.ANALYZING, 0.05f, "读取乐谱"))

            val fileName = intent.getStringExtra(EXTRA_NAME) ?: uri.lastPathSegment ?: "score"
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: throw EngineException(ErrorCode.IO_ERROR, "无法读取乐谱文件")
            val score = ScoreParser.parse(fileName, bytes)

            val dir = File(filesDir, "exports").apply { mkdirs() }
            val outFile = File(dir, "pixeltune_${id}.wav")
            // 把本次使用的乐谱保存到转换结果里（副本），方便在试听页回看谱面 / 识别误差。
            val rawExt = fileName.substringAfterLast('.', "").lowercase()
                .filter { it.isLetterOrDigit() }.take(8)
            val ext = if (rawExt in setOf("mid", "midi", "musicxml", "mxl", "xml", "jianpu", "jp", "txt")) rawExt else "score"
            val scoreFile = File(dir, "pixeltune_${id}_score.$ext")
            val scorePath = runCatching {
                scoreFile.writeBytes(bytes)
                scoreFile.absolutePath
            }.getOrNull()
            // 乐谱输入没有原始录音：渲染一条“乐谱原声”参考轨，供试听页 A/B 对比
            val refFile = File(dir, "pixeltune_${id}_ref.wav")
            runCatching { ReferenceSynth.writeToFile(score, refFile) }
                .onFailure { android.util.Log.w("PixelTune", "reference render failed", it) }
            val result = ScorePipeline.convert(
                score = score,
                params = params,
                onProgress = { stage, progress ->
                    notifyProgress(title, stage, progress)
                    ConversionBus.set(ConversionState.Running(id, title, stage, progress))
                },
                cancel = { cancelled.get() },
                outputFile = outFile
            )
            dao.markCompleted(
                id = id,
                path = outFile.absolutePath,
                status = "COMPLETED",
                diag = result.diagnostics.toJson(),
                warnings = result.diagnostics.warnings.joinToString(" | "),
                bpm = result.diagnostics.bpm,
                key = result.diagnostics.keyLabel,
                conf = 1.0,
                duration = result.diagnostics.durationSec,
                scorePath = scorePath
            )
            ConversionBus.set(ConversionState.Completed(id, title, outFile.absolutePath))
        } catch (e: ConversionCancelledException) {
            dao.updateStatus(id, "CANCELLED")
            ConversionBus.set(ConversionState.Cancelled)
        } catch (e: EngineException) {
            dao.updateStatus(id, "FAILED")
            ConversionBus.set(ConversionState.Failed(id, messageFor(e.code)))
        } catch (e: Exception) {
            android.util.Log.e("PixelTune", "score conversion failed", e)
            dao.updateStatus(id, "FAILED")
            ConversionBus.set(ConversionState.Failed(id, "乐谱解析失败：${e.message ?: "未知错误"}"))
        } finally {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun messageFor(code: ErrorCode): String = when (code) {
        ErrorCode.TOO_SHORT -> "音频太短（至少 3 秒）"
        ErrorCode.SILENT_AUDIO -> "音频几乎无声，无法转换"
        ErrorCode.NO_PITCH_FOUND -> "未能识别出旋律，请尝试更清晰的录音"
        ErrorCode.IO_ERROR -> "读写失败，请检查存储空间"
        ErrorCode.OOM -> "内存不足"
        ErrorCode.CANCELLED -> "已取消"
        ErrorCode.UNSUPPORTED_FORMAT -> "不支持该音频格式"
        ErrorCode.DECODE_FAILED -> "音频解码失败，请换一首"
    }

    private fun notifyProgress(title: String, stage: Stage, progress: Float) {
        if (lastNotifiedStage == stage && progress < 0.99f) return
        lastNotifiedStage = stage
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIFICATION_ID, buildNotification(title, stage, progress))
    }

    private fun buildNotification(title: String, stage: Stage, progress: Float): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val cancel = PendingIntent.getBroadcast(
            this, 1,
            Intent(this, ConversionService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("PixelTune · $title")
            .setContentText(stage.label)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .setProgress(100, (progress * 100).toInt(), false)
        if (stage != Stage.DONE) {
            builder.addAction(0, "取消", cancel)
        }
        return builder.build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "音乐转换", NotificationManager.IMPORTANCE_LOW
            ).apply { description = "显示 8-bit 转换进度" }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.pixeltune.app.START"
        const val ACTION_START_SCORE = "com.pixeltune.app.START_SCORE"
        const val ACTION_CANCEL = "com.pixeltune.app.CANCEL"
        const val EXTRA_ID = "id"
        const val EXTRA_URI = "uri"
        const val EXTRA_TITLE = "title"
        const val EXTRA_NAME = "name"
        const val EXTRA_STYLE = "style"
        const val EXTRA_QUALITY = "quality"
        const val EXTRA_MELODY = "melody"
        const val EXTRA_COMPLEXITY = "complexity"
        const val EXTRA_TEMPO = "tempo"
        const val EXTRA_DRUMS = "drums"
        const val EXTRA_SNAP = "snap"
        const val EXTRA_BPM_OVERRIDE = "bpm_override"
        private const val CHANNEL_ID = "conversion"
        private const val NOTIFICATION_ID = 1001

        fun startIntent(
            context: Context,
            id: Long,
            uri: Uri,
            title: String,
            params: EngineParams
        ): Intent = Intent(context, ConversionService::class.java).apply {
            action = ACTION_START
            putExtra(EXTRA_ID, id)
            putExtra(EXTRA_URI, uri.toString())
            putExtra(EXTRA_TITLE, title)
            putExtra(EXTRA_STYLE, params.style.name)
            putExtra(EXTRA_QUALITY, params.quality.name)
            putExtra(EXTRA_MELODY, params.melodyRetention)
            putExtra(EXTRA_COMPLEXITY, params.complexity)
            putExtra(EXTRA_TEMPO, params.tempoScale)
            putExtra(EXTRA_DRUMS, params.addDrums)
            putExtra(EXTRA_SNAP, params.snapToKey)
            putExtra(EXTRA_BPM_OVERRIDE, params.bpmOverride?.toFloat() ?: 0f)
        }

        fun startScoreIntent(
            context: Context,
            id: Long,
            uri: Uri,
            fileName: String,
            title: String,
            params: EngineParams
        ): Intent = Intent(context, ConversionService::class.java).apply {
            action = ACTION_START_SCORE
            putExtra(EXTRA_ID, id)
            putExtra(EXTRA_URI, uri.toString())
            putExtra(EXTRA_NAME, fileName)
            putExtra(EXTRA_TITLE, title)
            putExtra(EXTRA_STYLE, params.style.name)
            putExtra(EXTRA_QUALITY, params.quality.name)
            putExtra(EXTRA_MELODY, params.melodyRetention)
            putExtra(EXTRA_COMPLEXITY, params.complexity)
            putExtra(EXTRA_TEMPO, params.tempoScale)
            putExtra(EXTRA_DRUMS, params.addDrums)
        }
    }
}
