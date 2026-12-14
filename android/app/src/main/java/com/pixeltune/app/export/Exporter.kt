package com.pixeltune.app.export

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.pixeltune.app.util.FileNames
import com.pixeltune.app.util.styleShortName
import java.io.File

object Exporter {

    /** 写入用户通过 SAF 选择的位置。 */
    fun writeTo(context: Context, target: Uri, source: File): Result<Unit> = runCatching {
        context.contentResolver.openOutputStream(target, "w")?.use { out ->
            source.inputStream().use { input -> input.copyTo(out, 64 * 1024) }
        } ?: error("无法打开目标文件")
        Unit
    }

    fun share(context: Context, file: File, displayName: String = file.name) {
        // 分享前复制成友好文件名：内部文件名是 pixeltune_<id>.wav，不能直接给用户看。
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        dir.listFiles()?.forEach { runCatching { it.delete() } }
        val out = File(dir, FileNames.withWav(displayName))
        file.copyTo(out, overwrite = true)
        val uri = FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", out
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "audio/wav"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "分享 8-bit 音频"))
    }

    fun suggestedName(title: String, style: String? = null): String =
        FileNames.exportName(title, style?.let(::styleShortName).orEmpty())
}
