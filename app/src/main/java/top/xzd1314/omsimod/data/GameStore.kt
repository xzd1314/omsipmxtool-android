// SPDX-License-Identifier: AGPL-3.0-only
// Android port of library.py's install / activate / restore flow, expressed on
// the Storage Access Framework. openOMSI on Android keeps the OMSI content on
// shared storage (`/storage/emulated/0/openOMSI/OMSI 2`), so a granted folder
// is enough to install a character and edit each map's drivers.txt.
package top.xzd1314.omsimod.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import org.json.JSONObject
import top.xzd1314.omsimod.core.ConversionException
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

    // -------------------------------------------------------------------- scan

    fun scan(uri: Uri): GameScan {
        val root = root(uri)
        val mapsDir = root.findFile("maps")
            ?: throw ConversionException("所选目录里没有 maps 文件夹，请选择包含 maps 与 Vehicles 的 OMSI 内容目录")
        val state = loadState()
        val maps = (mapsDir.listFiles())
            .filter { it.isDirectory && it.name != null }
            .mapNotNull { directory ->
                val name = directory.name ?: return@mapNotNull null
                if (directory.findFile("global.cfg")?.isFile != true) return@mapNotNull null
                val drivers = directory.findFile("drivers.txt")
                GameMap(
                    name = name,
                    applied = state.has(mapKey(uri, name)),
                    hasDrivers = drivers?.isFile == true,
                )
            }
            .sortedBy { it.name.lowercase() }
        if (maps.isEmpty()) throw ConversionException("内容目录里没有找到地图（需要 maps/<地图>/global.cfg）")
        val humans = root.findFile("Humans")?.listFiles()?.count { it.isDirectory } ?: 0
        return GameScan(maps, root.name ?: "内容目录", humans)
    }

    // ----------------------------------------------------------------- install

    fun install(rootUri: Uri, characterDir: File, id: String): String {
        if (!Regex("[A-Za-z0-9_-]+").matches(id)) throw ConversionException("非法角色标识")
        if (!characterDir.isDirectory) throw ConversionException("人物包目录已不存在")
        val root = root(rootUri)
        val humans = root.findFile("Humans")?.takeIf { it.isDirectory }
            ?: root.createDirectory("Humans")
            ?: throw ConversionException("无法创建 Humans 目录")
        val targetName = "OMSIMod_$id"
        val target = humans.findFile(targetName)?.takeIf { it.isDirectory }
            ?: humans.createDirectory(targetName)
            ?: throw ConversionException("无法创建安装目录 $targetName")
        // 人物包里是 Humans/<角色>/… 的结构，安装到 Humans/OMSIMod_<id> 时只取角色目录，
        // 否则会套成 Humans/OMSIMod_<id>/Humans/<角色>/driver.hum，游戏找不到司机。
        val humanRoot = File(characterDir, "Humans")
            .takeIf { it.isDirectory }
            ?.listFiles()
            ?.filter { it.isDirectory }
            ?.minByOrNull { it.name }
            ?: characterDir
        copyTree(humanRoot, target)
        if (target.findFile("driver.hum") == null) {
            throw ConversionException("安装后缺少 driver.hum，人物包结构异常")
        }
        return "Humans\\$targetName\\driver.hum"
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
        val directory = mapDirectory(rootUri, map)
        val drivers = directory.findFile("drivers.txt")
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
            .put("target", humanRelative)
        if (entry?.optJSONArray("targets") != null) {
            record.put("targets", entry.getJSONArray("targets"))
        } else {
            record.put("targets", org.json.JSONArray().put(humanRelative))
        }
        state.put(key, record)
        saveState(state)
        writeFile(directory, "drivers.txt", newBytes)
    }

    fun restore(rootUri: Uri, map: String) {
        val directory = mapDirectory(rootUri, map)
        val state = loadState()
        val key = mapKey(rootUri, map)
        val entry = state.optJSONObject(key)
            ?: throw ConversionException("地图 $map 没有本工具保存的备份")
        val drivers = directory.findFile("drivers.txt")
        drivers?.takeIf { it.isFile }?.let { readBytes(it) }
        if (entry.isNull("original_hex")) {
            drivers?.delete()
        } else {
            writeFile(directory, "drivers.txt", hexToBytes(entry.getString("original_hex")))
        }
        state.remove(key)
        saveState(state)
    }

    private fun mapDirectory(rootUri: Uri, map: String): DocumentFile {
        val root = root(rootUri)
        val mapsDir = root.findFile("maps") ?: throw ConversionException("所选目录里没有 maps 文件夹")
        val directory = mapsDir.findFile(map)?.takeIf { it.isDirectory }
            ?: throwsMap(map)
        if (directory.findFile("global.cfg")?.isFile != true) throwsMap(map)
        return directory
    }

    private fun throwsMap(map: String): Nothing = throw ConversionException("地图不存在：$map")

    fun readBytes(document: DocumentFile): ByteArray =
        context.contentResolver.openInputStream(document.uri)?.use { it.readBytes() }
            ?: throw ConversionException("无法读取 ${document.name}")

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