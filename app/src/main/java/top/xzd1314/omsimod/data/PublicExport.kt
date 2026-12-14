// SPDX-License-Identifier: AGPL-3.0-only
package top.xzd1314.omsimod.data

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import top.xzd1314.omsimod.core.ConversionException
import java.io.File

/**
 * Writes finished packages to the public Download folder so that MT Manager
 * (and other file managers) can browse, unzip and edit them without SAF.
 * On API 29+ this uses MediaStore and needs no storage permission.
 */
object PublicExport {

    const val FOLDER = "omsipmxtool"
    const val DISPLAY_PATH = "下载/$FOLDER"

    fun saveToDownloads(context: Context, file: File, mime: String = "application/zip"): String {
        val name = file.name
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$FOLDER")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw ConversionException("无法在下载目录创建文件")
            try {
                resolver.openOutputStream(uri)?.use { output ->
                    file.inputStream().use { input -> input.copyTo(output) }
                } ?: throw ConversionException("无法写入下载目录")
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (exc: Throwable) {
                runCatching { resolver.delete(uri, null, null) }
                throw exc
            }
            "${DISPLAY_PATH}/$name"
        } else {
            @Suppress("DEPRECATION")
            val directory = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                FOLDER,
            )
            if (!directory.isDirectory && !directory.mkdirs()) {
                throw ConversionException("无法创建下载目录，请授予存储权限后重试")
            }
            val target = File(directory, name)
            file.copyTo(target, overwrite = true)
            "${DISPLAY_PATH}/$name"
        }
    }
}