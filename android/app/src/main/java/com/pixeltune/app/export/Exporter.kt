package com.pixeltune.app.export

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

object Exporter {

    /** 写入用户通过 SAF 选择的位置。 */
    fun writeTo(context: Context, target: Uri, source: File): Result<Unit> = runCatching {
        context.contentResolver.openOutputStream(target, "w")?.use { out ->
            source.inputStream().use { input -> input.copyTo(out, 64 * 1024) }
        } ?: error("无法打开目标文件")
        Unit
    }

    fun share(context: Context, file: File, mime: String = "audio/wav") {
        val uri = FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "分享 8-bit 音频"))
    }

    fun suggestedName(title: String): String {
        val safe = title.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifEmpty { "pixeltune" }
        return "${safe}_8bit.wav"
    }
}
