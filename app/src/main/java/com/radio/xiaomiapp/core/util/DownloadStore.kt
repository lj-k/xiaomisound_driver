package com.radio.xiaomiapp.core.util

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.OutputStream

/**
 * 将文件保存到系统“下载”目录。
 * Android 10+ 使用 MediaStore（无需存储权限）；Android 9 及以下写入公共 Download 目录。
 * 版本：0.1.4
 */
object DownloadStore {

    private const val SUB_DIR = "XiaomiSoundDriver"

    /** 返回给用户看的保存路径，失败返回 null */
    fun save(
        context: Context,
        fileName: String,
        mimeType: String,
        write: (OutputStream) -> Unit
    ): String? = runCatching {
        val safeName = fileName.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    Environment.DIRECTORY_DOWNLOADS + File.separator + SUB_DIR
                )
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return null
            try {
                resolver.openOutputStream(uri)?.use(write)
                    ?: throw IllegalStateException("无法打开下载文件")
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                "下载/$SUB_DIR/$safeName"
            } catch (e: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            }
        } else {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                SUB_DIR
            ).apply { mkdirs() }
            val file = File(dir, safeName)
            file.outputStream().use(write)
            file.absolutePath
        }
    }.getOrNull()
}
