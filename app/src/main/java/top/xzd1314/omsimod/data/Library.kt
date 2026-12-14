// SPDX-License-Identifier: AGPL-3.0-only
package top.xzd1314.omsimod.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import top.xzd1314.omsimod.core.ConversionResult
import java.io.File
import java.util.UUID

data class LibraryEntry(
    val id: String,
    val character: String,
    val sourceName: String,
    val height: Double,
    val vertices: Int,
    val triangles: Int,
    val meshes: Int,
    val textures: Int,
    val createdAt: Long,
    val packageDir: String,
    val warnings: List<String>,
)

/**
 * Character library: only generated packages are recorded. Deleting an entry
 * never deletes the package or the source model, mirroring the desktop tool.
 */
class Library(context: Context) {

    private val file = File(context.filesDir, "library.json")

    fun load(): List<LibraryEntry> {
        if (!file.isFile) return emptyList()
        return try {
            val array = JSONArray(file.readText(Charsets.UTF_8))
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val packageDir = item.optString("package_dir")
                if (packageDir.isEmpty()) return@mapNotNull null
                LibraryEntry(
                    id = item.optString("id", UUID.randomUUID().toString()),
                    character = item.optString("character"),
                    sourceName = item.optString("source_name"),
                    height = item.optDouble("height", 0.0),
                    vertices = item.optInt("vertices"),
                    triangles = item.optInt("triangles"),
                    meshes = item.optInt("meshes"),
                    textures = item.optInt("textures"),
                    createdAt = item.optLong("created_at"),
                    packageDir = packageDir,
                    warnings = item.optJSONArray("warnings")?.let { warnings ->
                        (0 until warnings.length()).map { warnings.optString(it) }
                    } ?: emptyList(),
                )
            }
        } catch (exc: Exception) {
            emptyList()
        }
    }

    fun save(entries: List<LibraryEntry>) {
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("character", entry.character)
                    .put("source_name", entry.sourceName)
                    .put("height", entry.height)
                    .put("vertices", entry.vertices)
                    .put("triangles", entry.triangles)
                    .put("meshes", entry.meshes)
                    .put("textures", entry.textures)
                    .put("created_at", entry.createdAt)
                    .put("package_dir", entry.packageDir)
                    .put("warnings", JSONArray(entry.warnings)),
            )
        }
        val temp = File(file.parentFile, "library.json.tmp")
        temp.writeText(array.toString(2), Charsets.UTF_8)
        if (!temp.renameTo(file)) {
            file.writeText(array.toString(2), Charsets.UTF_8)
            temp.delete()
        }
    }

    fun entryFrom(result: ConversionResult): LibraryEntry = LibraryEntry(
        id = UUID.randomUUID().toString(),
        character = result.character,
        sourceName = result.report.optString("source_name"),
        height = result.report.optDouble("height", 0.0),
        vertices = result.vertices,
        triangles = result.triangles,
        meshes = result.meshCount,
        textures = result.textureCount,
        createdAt = System.currentTimeMillis(),
        packageDir = result.outputDir.absolutePath,
        warnings = result.warnings,
    )
}