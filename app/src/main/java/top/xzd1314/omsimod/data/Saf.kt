// SPDX-License-Identifier: AGPL-3.0-only
package top.xzd1314.omsimod.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import top.xzd1314.omsimod.core.ConversionException
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Models arrive through the Storage Access Framework. The converter needs real
 * files because PMX texture paths are relative to the PMX itself, so the chosen
 * tree is copied into the app's cache before conversion.
 */
object Saf {

    data class ImportResult(val directory: File, val pmxFiles: List<File>, val fileCount: Int, val bytes: Long)

    fun importTree(
        context: Context,
        treeUri: Uri,
        destination: File,
        onProgress: (Float) -> Unit = {},
    ): ImportResult {
        val root = DocumentFile.fromTreeUri(context, treeUri)
            ?: throw ConversionException("无法读取所选文件夹")
        if (!root.isDirectory) throw ConversionException("请选择包含 PMX 与贴图的文件夹")
        destination.deleteRecursively()
        destination.mkdirs()
        var files = 0
        var bytes = 0L
        val queue = ArrayDeque<Pair<DocumentFile, File>>()
        queue.add(root to destination)
        while (queue.isNotEmpty()) {
            val (document, target) = queue.removeFirst()
            for (child in document.listFiles()) {
                val name = child.name ?: continue
                if (name.startsWith(".")) continue
                if (child.isDirectory) {
                    val dir = File(target, name).apply { mkdirs() }
                    queue.add(child to dir)
                } else if (child.isFile && child.length() <= 256L * 1024 * 1024) {
                    val file = File(target, name)
                    context.contentResolver.openInputStream(child.uri)?.use { input ->
                        file.outputStream().use { output -> bytes += input.copyTo(output) }
                    } ?: throw ConversionException("无法读取文件：$name")
                    files++
                    onProgress((bytes / (8.0 * 1024 * 1024)).toFloat().coerceIn(0f, 0.95f))
                }
            }
        }
        val pmxFiles = listPmx(destination)
        if (pmxFiles.isEmpty()) throw ConversionException("所选文件夹里没有 .pmx 文件")
        return ImportResult(destination, pmxFiles, files, bytes)
    }

    fun importDocument(context: Context, uri: Uri, destination: File): File {
        destination.parentFile?.mkdirs()
        context.contentResolver.openInputStream(uri)?.use { input ->
            destination.outputStream().use { output -> input.copyTo(output) }
        } ?: throw ConversionException("无法读取所选文件")
        return destination
    }

    fun listPmx(root: File): List<File> =
        (root.listFiles() ?: emptyArray())
            .flatMap { child ->
                when {
                    child.isFile && child.extension.equals("pmx", ignoreCase = true) -> listOf(child)
                    child.isDirectory -> listPmx(child).take(200)
                    else -> emptyList()
                }
            }
            .sortedBy { it.absolutePath.lowercase() }

    fun zip(directory: File, target: File, extraText: Map<String, String> = emptyMap()): File {
        val root = directory.canonicalFile
        target.parentFile?.mkdirs()
        ZipOutputStream(target.outputStream().buffered()).use { zip ->
            extraText.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(("\uFEFF" + text).toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            val stack = ArrayDeque<File>()
            stack.add(root)
            while (stack.isNotEmpty()) {
                val current = stack.removeFirst()
                val children = current.listFiles() ?: continue
                children.sortedBy { it.name }.forEach { child ->
                    val relative = child.canonicalFile.relativeTo(root).invariantSeparatorsPath
                    when {
                        child.isDirectory -> {
                            zip.putNextEntry(ZipEntry("$relative/"))
                            zip.closeEntry()
                            stack.add(child)
                        }
                        child.isFile -> {
                            zip.putNextEntry(ZipEntry(relative))
                            child.inputStream().use { it.copyTo(zip) }
                            zip.closeEntry()
                        }
                    }
                }
            }
        }
        return target
    }

    fun shareFile(context: Context, file: File, mime: String) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "分享人物包").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}