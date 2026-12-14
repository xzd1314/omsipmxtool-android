// SPDX-License-Identifier: AGPL-3.0-only
// Android port of library.py's install / activate / restore flow, expressed on
// the Storage Access Framework. openOMSI on Android keeps the OMSI content on
// shared storage (`/storage/emulated/0/openOMSI/OMSI 2`), so a granted folder
// is enough to install a character and edit each map's drivers.txt.
package top.xzd1314.omsimod.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import org.json.JSONObject
import top.xzd1314.omsimod.core.ConversionException
import top.xzd1314.omsimod.core.Native
import java.io.File
import java.nio.charset.Charset
import java.security.MessageDigest
import java.util.Locale

data class GameMap(val name: String, val applied: Boolean, val hasDrivers: Boolean)

data class GameScan(val maps: List<GameMap>, val rootName: String, val humans: Int)

class GameStore(private val context: Context) {

    private val preferences = context.getSharedPreferences("omsimod", Context.MODE_PRIVATE)
    private val stateFile = File(context.filesDir, "game-state.json")

    fun rememberRoot(uri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
        preferences.edit().putString("game_root", uri.toString()).apply()
    }

    fun savedRoot(): Uri? = preferences.getString("game_root", null)?.let(Uri::parse)

    fun rootName(uri: Uri): String =
        DocumentFile.fromTreeUri(context, uri)?.name ?: uri.lastPathSegment ?: "未命名目录"

    private fun root(uri: Uri): DocumentFile =
        DocumentFile.fromTreeUri(context, uri) ?: throw ConversionException("无法访问游戏内容目录，请重新选择")

    // ------------------------------------------------------------------- state

    private fun loadState(): JSONObject {
        if (!stateFile.isFile) return JSONObject()
        return runCatching { JSONObject(stateFile.readText(Charsets.UTF_8)) }.getOrDefault(JSONObject())
    }

    private fun saveState(state: JSONObject) {
        val temp = File(stateFile.parentFile, "game-state.json.tmp")
        temp.writeText(state.toString(2), Charsets.UTF_8)
        if (!temp.renameTo(stateFile)) {
            stateFile.writeText(state.toString(2), Charsets.UTF_8)
            temp.delete()
        }
    }

    private fun mapKey(uri: Uri, map: String): String =
        sha256((uri.toString() + "|" + map).toByteArray(Charsets.UTF_8)).take(24)


    /** 有「所有文件访问」时把 SAF 树转成真实路径，绕开 DocumentFile 的慢与不稳定。 */
    fun realRoot(uri: Uri): File? {
        if (!Environment.isExternalStorageManager()) return null
        val id = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: return null
        val parts = id.split(":", limit = 2)
        val base = if (parts[0] == "primary") Environment.getExternalStorageDirectory()
        else File("/storage/" + parts[0])
        val dir = File(base, parts.getOrElse(1) { "" })
        return dir.takeIf { it.isDirectory }
    }

    // -------------------------------------------------------------------- scan

    fun scan(uri: Uri): GameScan {
        realRoot(uri)?.let { return scanFs(it, uri) }
        val root = root(uri)
        val mapsDir = root.findFile(Native.name(18))
            ?: throw ConversionException("所选目录里没有 maps 文件夹，请选择包含 maps 与 Vehicles 的 OMSI 内容目录")
        val state = loadState()
        val maps = (mapsDir.listFiles())
            .filter { it.isDirectory && it.name != null }
            .mapNotNull { directory ->
                val name = directory.name ?: return@mapNotNull null
                if (directory.findFile(Native.name(20))?.isFile != true) return@mapNotNull null
                val drivers = directory.findFile(Native.name(19))
                GameMap(
                    name = name,
                    applied = state.has(mapKey(uri, name)),
                    hasDrivers = drivers?.isFile == true,
                )
            }
            .sortedBy { it.name.lowercase() }
        if (maps.isEmpty()) throw ConversionException("内容目录里没有找到地图（需要 地图目录/global 配置）")
        val humans = root.findFile(Native.name(17))?.listFiles()?.count { it.isDirectory } ?: 0
        return GameScan(maps, root.name ?: "内容目录", humans)
    }

    // ----------------------------------------------------------------- install

    fun install(rootUri: Uri, packageDir: File, id: String): String {
        if (!Regex("[A-Za-z0-9_-]+").matches(id)) throw ConversionException("非法角色标识")
        if (!packageDir.isDirectory) throw ConversionException("人物包目录已不存在")
        val humanDir = locateHumanDir(packageDir)
            ?: throw ConversionException("人物包里没有 .hum 文件，无法安装：${packageDir.absolutePath}")
        val humFile = humanDir.listFiles()?.firstOrNull { it.isFile && it.extension.equals("hum", true) }
            ?: throw ConversionException("人物目录里没有 .hum 文件：${humanDir.absolutePath}")

        realRoot(rootUri)?.let { return installFs(it, humanDir, humFile, id) }
        val root = root(rootUri)
        val humans = root.findFile(Native.name(17))?.takeIf { it.isDirectory }
            ?: root.createDirectory(Native.name(17))
            ?: throw ConversionException("无法创建角色目录")
        val targetName = "OMSIMod_$id"
        val target = humans.findFile(targetName)?.takeIf { it.isDirectory }
            ?: humans.createDirectory(targetName)
            ?: throw ConversionException("无法创建安装目录 $targetName")
        copyTree(humanDir, target)
        if (target.findFile(humFile.name) == null) {
            // 个别 SAF 提供方会改名或吞掉文件，直接按字节补写一次
            writeFile(target, humFile.name, humFile.readBytes())
        }
        val installed = target.listFiles().mapNotNull { it.name }
        if (humFile.name !in installed) {
            throw ConversionException(
                "写入 ${targetName} 后仍找不到 ${humFile.name}（现有：${installed.joinToString("、")}）。" +
                    "请确认目标目录可写。",
            )
        }
        return Native.name(17) + "\\" + targetName + "\\" + humFile.name
    }

    /** 在人物包里找含 .hum 的那一层，兼容 Humans/<角色>/ 与直接是角色目录两种结构。 */
    private fun locateHumanDir(root: File): File? {
        fun hasHum(dir: File): Boolean =
            dir.listFiles()?.any { it.isFile && it.extension.equals("hum", true) } == true
        if (hasHum(root)) return root
        val stack = ArrayDeque<Pair<File, Int>>()
        stack.add(root to 0)
        while (stack.isNotEmpty()) {
            val (dir, depth) = stack.removeFirst()
            if (depth >= 3) continue
            dir.listFiles()?.filter { it.isDirectory }?.forEach { child ->
                if (hasHum(child)) return child
                stack.add(child to depth + 1)
            }
        }
        return null
    }

    private fun copyTree(source: File, target: DocumentFile) {
        val children = source.listFiles() ?: return
        for (child in children) {
            val name = child.name ?: continue
            if (child.isDirectory) {
                val directory = target.findFile(name)?.takeIf { it.isDirectory }
                    ?: target.createDirectory(name)
                    ?: throw ConversionException("无法创建目录 $name")
                copyTree(child, directory)
            } else {
                writeFile(target, name, child.readBytes())
            }
        }
    }

    private fun writeFile(directory: DocumentFile, name: String, bytes: ByteArray) {
        val existing = directory.findFile(name)
        val document = existing
            ?: directory.createFile(mimeFor(name), name)
            ?: throw ConversionException("无法创建文件 $name")
        context.contentResolver.openOutputStream(document.uri, "wt")?.use { it.write(bytes) }
            ?: throw ConversionException("无法写入文件 $name")
    }

    private fun mimeFor(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "txt", "cfg", "hum", "json" -> "text/plain"
        "png" -> "image/png"
        "o3d" -> "application/octet-stream"
        else -> "application/octet-stream"
    }

    // ---------------------------------------------------------------- activate

    fun activate(rootUri: Uri, map: String, humanRelative: String) {
        realRoot(rootUri)?.let { return activateFs(rootUri, it, map, humanRelative) }
        val directory = mapDirectory(rootUri, map)
        val drivers = directory.findFile(Native.name(19))
        val current = drivers?.takeIf { it.isFile }?.let { readBytes(it) }
        val state = loadState()
        val key = mapKey(rootUri, map)
        val entry = state.optJSONObject(key)
        val original = when {
            entry == null -> current
            entry.isNull("original_hex") -> null
            else -> hexToBytes(entry.getString("original_hex"))
        }
        val newBytes = prependDriver(original, humanRelative)
        val record = JSONObject()
            .put("original_hex", original?.let { bytesToHex(it) } ?: JSONObject.NULL)
            .put("applied_hash", sha256(newBytes))
            .put("map", map)
            .put("target", humanRelative)
        if (entry?.optJSONArray("targets") != null) {
            record.put("targets", entry.getJSONArray("targets"))
        } else {
            record.put("targets", org.json.JSONArray().put(humanRelative))
        }
        state.put(key, record)
        saveState(state)
        writeFile(directory, Native.name(19), newBytes)
    }

    /** 删除已安装角色：先把涉及的地图 drivers.txt 恢复，再删 Humans/OMSIMod_<id>。 */
    fun uninstall(rootUri: Uri, id: String): Int {
        val prefix = "OMSIMod_$id"
        val fsRoot = realRoot(rootUri)
        val state = loadState()
        val known = state.keys().asSequence().mapNotNull { state.optJSONObject(it)?.optString("map") }
            .filter { it.isNotEmpty() }.toSet()
        val maps = if (known.isNotEmpty()) known.toList()
        else runCatching { scan(rootUri).maps.map { it.name } }.getOrDefault(emptyList())
        var restored = 0
        for (map in maps) {
            val entry = state.optJSONObject(mapKey(rootUri, map)) ?: continue
            var touched = entry.optString("target").contains(prefix)
            val targets = entry.optJSONArray("targets")
            if (targets != null) {
                for (i in 0 until targets.length()) if (targets.optString(i).contains(prefix)) touched = true
            }
            if (!touched) continue
            runCatching { restore(rootUri, map) }.onSuccess { restored++ }
        }
        if (fsRoot != null) File(File(fsRoot, Native.name(17)), prefix).deleteRecursively()
        else root(rootUri).findFile(Native.name(17))?.findFile(prefix)?.delete()
        return restored
    }

    fun restore(rootUri: Uri, map: String) {
        realRoot(rootUri)?.let { return restoreFs(rootUri, it, map) }
        val directory = mapDirectory(rootUri, map)
        val state = loadState()
        val key = mapKey(rootUri, map)
        val entry = state.optJSONObject(key)
            ?: throw ConversionException("地图 $map 没有本工具保存的备份")
        val drivers = directory.findFile(Native.name(19))
        drivers?.takeIf { it.isFile }?.let { readBytes(it) }
        if (entry.isNull("original_hex")) {
            drivers?.delete()
        } else {
            writeFile(directory, Native.name(19), hexToBytes(entry.getString("original_hex")))
        }
        state.remove(key)
        saveState(state)
    }

    private fun mapDirectory(rootUri: Uri, map: String): DocumentFile {
        val root = root(rootUri)
        val mapsDir = root.findFile(Native.name(18)) ?: throw ConversionException("所选目录里没有 maps 文件夹")
        val directory = mapsDir.findFile(map)?.takeIf { it.isDirectory }
            ?: throwsMap(map)
        if (directory.findFile(Native.name(20))?.isFile != true) throwsMap(map)
        return directory
    }

    private fun throwsMap(map: String): Nothing = throw ConversionException("地图不存在：$map")

    fun readBytes(document: DocumentFile): ByteArray =
        context.contentResolver.openInputStream(document.uri)?.use { it.readBytes() }
            ?: throw ConversionException("无法读取 ${document.name}")

    // ------------------------------------------------------------- File 后端

    private fun scanFs(root: File, uri: Uri): GameScan {
        val mapsDir = File(root, Native.name(18))
        if (!mapsDir.isDirectory) throw ConversionException("所选目录里没有 maps 文件夹")
        val state = loadState()
        val maps = (mapsDir.listFiles() ?: emptyArray())
            .filter { it.isDirectory && File(it, Native.name(20)).isFile }
            .map { GameMap(it.name, state.has(mapKey(uri, it.name)), File(it, Native.name(19)).isFile) }
            .sortedBy { it.name.lowercase() }
        if (maps.isEmpty()) throw ConversionException("内容目录里没有找到地图")
        val humansDir = File(root, Native.name(17))
        return GameScan(maps, root.name ?: "内容目录", humansDir.listFiles()?.count { it.isDirectory } ?: 0)
    }

    private fun installFs(root: File, humanDir: File, humFile: File, id: String): String {
        val targetName = "OMSIMod_$id"
        val humans = File(root, Native.name(17)).apply { mkdirs() }
        val target = File(humans, targetName)
        if (target.exists()) target.deleteRecursively()
        humanDir.copyRecursively(target, overwrite = true)
        if (!File(target, humFile.name).isFile) {
            humFile.copyTo(File(target, humFile.name), overwrite = true)
        }
        if (!File(target, humFile.name).isFile) throw ConversionException("写入 $targetName 失败，请检查存储权限")
        return (Native.name(17) + "\\" + targetName + "\\" + humFile.name)
    }

    private fun activateFs(rootUri: Uri, root: File, map: String, relative: String) {
        val dir = File(File(root, Native.name(18)), map)
        val file = File(dir, Native.name(19))
        val current = if (file.isFile) file.readBytes() else null
        val state = loadState()
        val key = mapKey(rootUri, map)
        val entry = state.optJSONObject(key)
        val original = when {
            entry == null -> current
            entry.isNull("original_hex") -> null
            else -> hexToBytes(entry.getString("original_hex"))
        }
        val newBytes = prependDriver(original, relative)
        val record = JSONObject()
            .put("original_hex", original?.let { bytesToHex(it) } ?: JSONObject.NULL)
            .put("applied_hash", sha256(newBytes))
            .put("map", map)
            .put("target", relative)
        if (entry?.optJSONArray("targets") != null) record.put("targets", entry.getJSONArray("targets"))
        else record.put("targets", org.json.JSONArray().put(relative))
        state.put(key, record)
        saveState(state)
        file.writeBytes(newBytes)
    }

    private fun restoreFs(rootUri: Uri, root: File, map: String) {
        val state = loadState()
        val key = mapKey(rootUri, map)
        val entry = state.optJSONObject(key) ?: throw ConversionException("地图 $map 没有备份")
        val file = File(File(root, Native.name(18)), map).let { File(it, Native.name(19)) }
        if (entry.isNull("original_hex")) file.delete()
        else file.writeBytes(hexToBytes(entry.getString("original_hex")))
        state.remove(key)
        saveState(state)
    }

    // ------------------------------------------------------------------ helpers

    companion object {

        /**
         * Same rule as prepend_driver(): keep the existing bytes untouched below
         * the new line, honour UTF-16/UTF-8 BOMs, and refuse to guess an unknown
         * legacy encoding.
         */
        private fun ByteArray.startsWithBytes(prefix: ByteArray): Boolean {
            if (size < prefix.size) return false
            for (index in prefix.indices) if (this[index] != prefix[index]) return false
            return true
        }

        fun prependDriver(original: ByteArray?, relative: String): ByteArray {
            val line = "$relative\r\n"
            if (original == null || original.isEmpty()) return line.toByteArray(Charsets.UTF_8)
            val utf16le = byteArrayOf(0xFF.toByte(), 0xFE.toByte())
            val utf16be = byteArrayOf(0xFE.toByte(), 0xFF.toByte())
            val utf8Bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
            fun rest(bom: ByteArray) = original.copyOfRange(bom.size, original.size)
            return when {
                original.startsWithBytes(utf16le) ->
                    utf16le + line.toByteArray(Charset.forName("UTF-16LE")) + rest(utf16le)
                original.startsWithBytes(utf16be) ->
                    utf16be + line.toByteArray(Charset.forName("UTF-16BE")) + rest(utf16be)
                original.startsWithBytes(utf8Bom) ->
                    utf8Bom + line.toByteArray(Charsets.UTF_8) + rest(utf8Bom)
                relative.all { it.code < 128 } ->
                    line.toByteArray(Charsets.US_ASCII) + original
                else -> {
                    val decodable = runCatching { String(original, Charsets.UTF_8) }.isSuccess
                    if (!decodable) {
                        throw ConversionException("旧司机列表编码不明确，请将角色标识改为英文或拼音后再应用。")
                    }
                    line.toByteArray(Charsets.UTF_8) + original
                }
            }
        }

        fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

        private fun bytesToHex(bytes: ByteArray): String =
            bytes.joinToString("") { String.format(Locale.US, "%02x", it) }

        private fun hexToBytes(hex: String): ByteArray =
            ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }
}