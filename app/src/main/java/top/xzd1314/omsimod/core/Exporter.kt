// SPDX-License-Identifier: AGPL-3.0-only
// Android port of export.py: staged content-package export with the same file
// layout, driver.hum values and conversion report as the desktop tool.
package top.xzd1314.omsimod.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

data class ConversionRequest(
    val pmxFile: File,
    val textureRoot: File,
    val outputDir: File,
    val name: String,
    val height: Double,
    val overrides: Map<String, String> = emptyMap(),
    val adaptThumbs: Boolean = true,
    val specialBody: Boolean = false,
    val heightMode: String = "manual",
)

data class ConversionResult(
    val outputDir: File,
    val character: String,
    val report: JSONObject,
    val meshCount: Int,
    val textureCount: Int,
    val warnings: List<String>,
    val vertices: Int,
    val triangles: Int,
)

class Exporter {

    private class TextureExporter(private val folder: File) {
        private val inputs = HashMap<String, Pair<String, Int>>()
        private val contents = HashMap<String, MutableList<Pair<String, Int>>>()
        var count = 0
            private set

        fun export(source: File?, diffuse: FloatArray, name: String): Pair<String, Int> {
            val key = (source?.absolutePath ?: "<none>") + "|" +
                diffuse.joinToString(",") { it.coerceIn(0f, 1f).toString() }
            inputs[key]?.let { return it }
            val destination = File(folder, name)
            val mode = TextureBaker.bake(source, diffuse, destination)
            val digest = sha256(destination)
            val candidates = contents.getOrPut(digest) { ArrayList() }
            for ((existing, existingMode) in candidates) {
                if (sameBytes(destination, File(folder, existing))) {
                    destination.delete()
                    val result = existing to existingMode
                    inputs[key] = result
                    return result
                }
            }
            val result = name to mode
            candidates.add(result)
            count++
            inputs[key] = result
            return result
        }

        private fun sameBytes(first: File, second: File): Boolean {
            if (first.length() != second.length()) return false
            first.inputStream().use { a ->
                second.inputStream().use { b ->
                    val left = ByteArray(64 * 1024)
                    val right = ByteArray(64 * 1024)
                    while (true) {
                        val readA = a.read(left)
                        val readB = b.read(right)
                        if (readA != readB) return false
                        if (readA <= 0) return true
                        for (i in 0 until readA) if (left[i] != right[i]) return false
                    }
                }
            }
        }
    }

    companion object {
        const val VERSION = "0.4-mobile1"

        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { stream ->
                val buffer = ByteArray(1024 * 1024)
                while (true) {
                    val read = stream.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        fun resolveTexture(root: File, relative: String): File {
            val normalized = relative.replace('\\', '/')
            if (normalized.startsWith("/") || Regex("^[A-Za-z]:").containsMatchIn(normalized)) {
                throw ConversionException("Texture must be inside the PMX folder: $relative")
            }
            val rootPath = root.canonicalFile
            val candidate = File(rootPath, normalized).canonicalFile
            if (!candidate.path.startsWith(rootPath.path + File.separator) && candidate != rootPath) {
                throw ConversionException("Texture escapes the PMX folder: $relative")
            }
            if (!candidate.isFile) throw ConversionException("Missing texture: $relative")
            if (!TextureBaker.isSupported(candidate.extension)) {
                throw ConversionException("Unsupported texture extension: $relative")
            }
            return candidate
        }
    }

    fun convert(
        request: ConversionRequest,
        parsed: PmxModel? = null,
        progress: (String, Float) -> Unit = { _, _ -> },
    ): ConversionResult {
        val name = request.name
        if (name.isEmpty() || Naming.characterName(name) != name) {
            throw ConversionException("角色标识须为有效文件夹名称（最多 48 字符，不含路径分隔符或 Windows 保留名称）")
        }
        if (request.height < 0.5 || request.height > 3.0) {
            throw ConversionException("模型总高度须在 0.5–3 米之间")
        }
        val output = request.outputDir.canonicalFile
        if (output.exists()) throw ConversionException("导出目录已存在，无法覆盖")
        val sourceDir = request.pmxFile.canonicalFile.parentFile
        if (output == sourceDir || sourceDir.path.startsWith(output.path + File.separator)) {
            throw ConversionException("导出目录不能包含模型所在目录")
        }

        progress("读取 PMX…", 0.05f)
        val model = parsed ?: Pmx.load(request.pmxFile.readBytes())
        progress("识别骨骼…", 0.15f)
        val joints = Rig.identify(model, request.overrides)
        val bodyReference = if (request.specialBody) SpecialBody.measure(model, joints) else null
        progress("重定向蒙皮…", 0.3f)
        val prepared = prepare(
            model,
            joints,
            request.height,
            bodyBounds = bodyReference?.let { it.floorY to it.topY },
        )
        val handReference = HandReference.measure(model, joints, prepared, request.height)
        var positions = prepared.positions
        var normals = prepared.normals
        val thumbPose = JSONObject().put("enabled", request.adaptThumbs)
        if (request.adaptThumbs) {
            progress("适配拇指姿态…", 0.4f)
            val adaptation = ThumbPose.adapt(model, joints, prepared)
            adaptation.results.forEach { (side, result) ->
                if (result.status == "skipped") {
                    model.warnings.add(
                        "Thumb rest-pose adaptation skipped $side hand (${result.reason}); see thumb_rest_pose in the report.",
                    )
                }
                if (result.reason == "unsafe_static_mesh_deformation") {
                    model.warnings.add(
                        "Thumb adaptation would severely collapse the static mesh or open a seam. Original positions and " +
                            "normals were retained for that hand; its in-game grip still requires verification.",
                    )
                }
                if (result.warning == "local_edge_distortion_requires_visual_check") {
                    model.warnings.add(
                        "Thumb adaptation changes local edge lengths. This is diagnostic only: inspect individual finger " +
                            "shape and direction; local grip stretching may be acceptable.",
                    )
                }
            }
            positions = adaptation.positions
            normals = adaptation.normals
            thumbPose.put("sides", sidesJson(adaptation.results))
        }
        if (handReference.method == "height_ratio_fallback") {
            model.warnings.add(
                "Hand reference uses a height-based fallback: no reliable middle-finger geometry was found. " +
                    "Inspect thumb and finger grip in game.",
            )
        } else {
            val sides = handReference.measuredSides
            if (sides.size == 2 &&
                Math.abs(sides.getValue("left").lengthM - sides.getValue("right").lengthM) > handReference.lengthM * 0.15
            ) {
                model.warnings.add(
                    "Hand lengths differ by more than 15%; HUM shares the right-hand reference across both hands. " +
                        "Inspect both grips in game.",
                )
            }
        }

        // Check all textures before touching the destination directory.
        val sources = HashMap<Int, File>()
        for (material in model.materials) {
            if (material.texture >= 0 && material.diffuse[3] > 0f) {
                val relative = model.textures[material.texture]
                sources[material.texture] = resolveTexture(request.textureRoot, relative)
            }
        }

        progress("写出人物包…", 0.55f)
        output.parentFile?.mkdirs()
        val stage = File(output.parentFile, ".omsimod-${System.nanoTime()}/package")
        var meshCount = 0
        try {
            val folder = File(stage, "Humans/$name")
            val meshFolder = File(folder, "model").apply { mkdirs() }
            val textureFolder = File(folder, "texture").apply { mkdirs() }
            val textureExporter = TextureExporter(textureFolder)
            val cfg = ArrayList<String>()
            val bodyGroups = JSONArray()
            var offset = 0
            for ((mi, material) in model.materials.withIndex()) {
                val start = offset
                offset += material.count
                if (material.diffuse[3] <= 0f) {
                    model.warnings.add("Omitted fully hidden material: ${material.name}")
                    continue
                }
                if (material.count == 0) continue
                val (textureName, alphaMode) = textureExporter.export(
                    sources[material.texture], material.diffuse, "mat_%03d.png".format(mi),
                )
                var chunkStart = start
                while (chunkStart < offset) {
                    val chunkEnd = minOf(chunkStart + 24000, offset)
                    val local = HashMap<Long, Int>()
                    val keys = ArrayList<Long>()
                    val triangles = ArrayList<IntArray>()
                    var k = chunkStart
                    while (k < chunkEnd) {
                        val a = model.indices[k]
                        val b = model.indices[k + 1]
                        val c = model.indices[k + 2]
                        val sides = if (material.doubleSided) 2 else 1
                        for (back in 0 until sides) {
                            val face = if (back == 0) intArrayOf(a, b, c) else intArrayOf(c, b, a)
                            val tri = IntArray(3)
                            for (j in 0 until 3) {
                                val index = face[j]
                                val key = index.toLong() * 2 + back
                                val existing = local[key]
                                if (existing == null) {
                                    val mapped = keys.size
                                    local[key] = mapped
                                    keys.add(key)
                                    tri[j] = mapped
                                } else {
                                    tri[j] = existing
                                }
                            }
                            triangles.add(tri)
                        }
                        k += 3
                    }
                    val vertexCount = keys.size
                    val chunkPositions = DoubleArray(vertexCount * 3)
                    val chunkNormals = DoubleArray(vertexCount * 3)
                    val chunkUvs = FloatArray(vertexCount * 2)
                    val chunkSlots = arrayOfNulls<IntArray>(vertexCount)
                    val chunkWeights = arrayOfNulls<FloatArray>(vertexCount)
                    for (j in 0 until vertexCount) {
                        val key = keys[j]
                        val index = (key / 2).toInt()
                        val back = (key % 2) == 1L
                        chunkPositions[j * 3] = positions[index * 3]
                        chunkPositions[j * 3 + 1] = positions[index * 3 + 1]
                        chunkPositions[j * 3 + 2] = positions[index * 3 + 2]
                        val flip = if (back) -1.0 else 1.0
                        chunkNormals[j * 3] = normals[index * 3] * flip
                        chunkNormals[j * 3 + 1] = normals[index * 3 + 1] * flip
                        chunkNormals[j * 3 + 2] = normals[index * 3 + 2] * flip
                        chunkUvs[j * 2] = model.uvs[index * 2]
                        chunkUvs[j * 2 + 1] = model.uvs[index * 2 + 1]
                        chunkSlots[j] = prepared.slots[index]
                        chunkWeights[j] = prepared.slotWeights[index]
                    }
                    @Suppress("UNCHECKED_CAST")
                    val mesh = O3dMesh(
                        positions = chunkPositions,
                        normals = chunkNormals,
                        uvs = chunkUvs,
                        triangles = IntArray(triangles.size * 3) { i ->
                            triangles[i / 3][i % 3]
                        },
                        slots = chunkSlots as Array<IntArray>,
                        weights = chunkWeights as Array<FloatArray>,
                        diffuse = floatArrayOf(1f, 1f, 1f, 1f),
                        texture = textureName,
                    )
                    val encoded = O3d.encode(mesh)
                    for ((mask, grouped) in BodyVisibility.split(encoded)) {
                        val filename = "body_%04d.o3d".format(meshCount)
                        File(meshFolder, filename).writeBytes(grouped)
                        val nativeChunk = if (Native.available) {
                            runCatching {
                                Native.modelChunk(
                                    fileName = filename,
                                    texture = textureName,
                                    alpha = alphaMode,
                                    boneNames = Rig.SLOTS.toTypedArray(),
                                    boneIds = IntArray(Rig.SLOTS.size) { -2 - it },
                                )
                            }.getOrNull()
                        } else {
                            null
                        }
                        if (nativeChunk != null) {
                            nativeChunk.lineSequence()
                                .filter { it.isNotEmpty() }
                                .forEach { cfg.add(it) }
                        } else {
                            cfg.add("[mesh]")
                            cfg.add(filename)
                            cfg.add("[smoothskin]")
                            Rig.SLOTS.forEachIndexed { slot, bone ->
                                cfg.add("[setbone]")
                                cfg.add(bone)
                                cfg.add((-2 - slot).toString())
                            }
                            cfg.add("[matl]")
                            cfg.add(textureName)
                            cfg.add("0")
                            cfg.add("[matl_alpha]")
                            cfg.add(alphaMode.toString())
                        }
                        cfg.add("")
                        bodyGroups.put(
                            JSONObject()
                                .put("file", filename)
                                .put("parts", mask)
                                .put("sha256", MessageDigest.getInstance("SHA-256").digest(grouped)
                                    .joinToString("") { "%02x".format(it) }),
                        )
                        meshCount++
                    }
                    chunkStart += 24000
                }
                progress("写出人物包… $meshCount 段", 0.55f + 0.3f * (offset.toFloat() / model.indices.size))
            }
            if (meshCount == 0) throw ConversionException("No visible geometry in the default material state")
            writeCrlf(File(meshFolder, "model.cfg"), cfg)
            File(folder, "bodytoggle.json").writeText(
                JSONObject()
                    .put("format", 2)
                    .put("automatic", true)
                    .put("meshes", bodyGroups)
                    .put(
                        "policy",
                        Native.literal(
                            7,
                            "Show each triangle only when all of its dominant-weight parts are selected.",
                        ),
                    )
                    .toString(2),
                Charsets.UTF_8,
            )

            fun world(role: String): V3 {
                val p = prepared.joints.getValue(role)
                return V3(p.x, p.z, p.y)
            }

            val hip = world("right_thigh")
            val knee = world("right_shin")
            val waist = world("torso")
            val neck = world("neck")
            val shoulder = world("right_arm")
            val elbow = world("right_elbow")
            val hand = world("right_hand")
            val finger = V3(hand.x + handReference.lengthM, hand.y, hand.z)
            val links = ArrayList<Double>()
            links.addAll(listOf(hip.x, hip.y, hip.z, knee.x, knee.y, knee.z))
            links.addAll(listOf(waist.y, waist.z))
            links.addAll(listOf(shoulder.x, shoulder.y, shoulder.z, elbow.x, elbow.y, elbow.z))
            links.addAll(listOf(neck.y, neck.z))
            links.addAll(listOf(hand.x, hand.y, hand.z, finger.x, finger.y, finger.z))
            val seat = maxOf(0.01, hip.z - request.height * 0.057)
            val humanPath = "Humans\\$name\\driver.hum"
            val nativeHum = if (Native.available) {
                runCatching {
                    Native.driverHum(Math.abs(hip.x) * 2, request.height, seat, links.toDoubleArray())
                }.getOrNull()
            } else {
                null
            }
            val hum = nativeHum
                ?.lineSequence()
                ?.filter { it.isNotEmpty() }
                ?.toList()
                ?: (listOf(
                    "[model]", "model\\model.cfg", "[humangeom]",
                    format6(Math.abs(hip.x) * 2), format6(request.height),
                    "[seatheight]", format6(seat), "[links]",
                ) + links.map { format6(it) } + listOf(
                    "[walk_param]", "1.4", "66", "1", "1", "0", "[mass]", "75",
                ))
            writeCrlf(File(folder, "driver.hum"), hum)

            val textureCountFinal = countTextures(textureFolder)
            var meshMinY = Double.MAX_VALUE
            var meshMaxY = -Double.MAX_VALUE
            var cursorY = 1
            while (cursorY < positions.size) {
                val value = positions[cursorY]
                if (value < meshMinY) meshMinY = value
                if (value > meshMaxY) meshMaxY = value
                cursorY += 3
            }
            val meshHeight = meshMaxY - meshMinY
            val report = JSONObject()
                .put("format", 1)
                .put("converter_version", VERSION)
                .put("platform", "android")
                .put("source_name", model.name)
                .put("character", name)
                .put("human_path", humanPath)
                .put("height", round6(request.height))
                .put("height_mode", request.heightMode)
                .put("vertices", model.vertexCount)
                .put("triangles", model.triangleCount)
                .put("output_meshes", meshCount)
                .put("body_visibility", JSONObject().put("format", 2).put("automatic", true).put("groups", meshCount))
                .put("output_textures", textureCountFinal)
                .put("hand_reference", handReferenceJson(handReference))
                .put("thumb_rest_pose", thumbPose)
                .put(
                    "special_body",
                    JSONObject()
                        .put("enabled", request.specialBody)
                        .put("body_reference", bodyReference?.let { bodyReferenceJson(it) } ?: JSONObject.NULL)
                        .put("geometry_cropped", false)
                        .put("output_mesh_height_m", round6(meshHeight)),
                )
                .put("weighted_vertices_by_bone", weightedJson(prepared))
                .put("joints", jointsJson(model, joints))
                .put(
                    "warnings",
                    JSONArray(
                        (model.warnings + "Material tint/alpha rendering and seat fit require in-game verification.")
                            .toList(),
                    ),
                )
                .put("game_verified", false)
            File(stage, "conversion-report.json").writeText(report.toString(2), Charsets.UTF_8)
            writeCrlf(
                File(stage, "INSTALL.txt"),
                listOf(
                    "Experimental package: NOT verified in game.",
                    "Copy Humans into an openOMSI content root. Keep the directory structure.",
                    "Back up maps/<map>/drivers.txt, then put the following path first:",
                    humanPath,
                    "Keep existing driver entries below it. AI drivers may also select this model.",
                    "Restart the game completely; inspect outside view and mirrors.",
                    "To undo, restore drivers.txt and remove only this character folder.",
                    "No game files have been modified by this converter.",
                ),
            )
            if (output.exists()) throw ConversionException("Output appeared during conversion; refusing overwrite")
            if (!stage.renameTo(output)) {
                stage.copyRecursively(output, overwrite = false)
                stage.deleteRecursively()
            }
            progress("完成", 1f)
            return ConversionResult(
                outputDir = output,
                character = name,
                report = report,
                meshCount = meshCount,
                textureCount = textureCountFinal,
                warnings = model.warnings.toList(),
                vertices = model.vertexCount,
                triangles = model.triangleCount,
            )
        } catch (exc: Throwable) {
            stage.parentFile?.deleteRecursively()
            throw exc
        }
    }

    private fun countTextures(folder: File): Int =
        folder.listFiles()?.count { it.isFile && it.extension == "png" } ?: 0

    private fun format6(value: Double): String = String.format(java.util.Locale.US, "%.6f", value)
    private fun round6(value: Double): Double = Math.round(value * 1e6) / 1e6

    private fun writeCrlf(file: File, lines: List<String>) {
        file.writeBytes((lines.joinToString("\r\n") + "\r\n").toByteArray(Charsets.UTF_8))
    }

    private fun handReferenceJson(result: HandReferenceResult): JSONObject {
        val json = JSONObject()
            .put("method", result.method)
            .put("length_m", round6(result.lengthM))
        result.side?.let { json.put("side", it) }
        val sides = JSONObject()
        for ((side, value) in result.measuredSides) {
            sides.put(side, JSONObject().put("length_m", round6(value.lengthM)).put("sample_vertices", value.sampleVertices))
        }
        return json.put("measured_sides", sides)
    }

    private fun sidesJson(results: Map<String, ThumbResult>): JSONObject {
        val sides = JSONObject()
        for ((side, result) in results) {
            val json = JSONObject()
                .put("status", result.status)
                .put("rotation_degrees", round6(result.rotationDegrees))
                .put("affected_vertices", result.affectedVertices)
            result.reason?.let { json.put("reason", it) }
            result.warning?.let { json.put("warning", it) }
            if (result.candidateVertices > 0) json.put("candidate_vertices", result.candidateVertices)
            if (result.bones.isNotEmpty()) json.put("bones", JSONArray(result.bones))
            result.quality?.let { quality ->
                json.put(
                    "static_quality",
                    JSONObject()
                        .put("safe", quality.safe)
                        .put("distorted_edges", quality.distortedEdges)
                        .put("collapsed_edges", quality.collapsedEdges)
                        .put("max_edge_ratio", round6(quality.maxEdgeRatio))
                        .put("min_edge_ratio", round6(quality.minEdgeRatio))
                        .put("max_edge_change_m", round6(quality.maxEdgeChangeM))
                        .put("max_seam_gap_m", round6(quality.maxSeamGapM))
                        .put("edge_change_limit_m", round6(quality.edgeChangeLimitM))
                        .put("seam_gap_limit_m", round6(quality.seamGapLimitM)),
                )
            }
            sides.put(side, json)
        }
        return sides
    }

    private fun bodyReferenceJson(reference: BodyReference): JSONObject {
        val feet = JSONObject()
        reference.footSamples.forEach { (side, count) -> feet.put(side, count) }
        val ankles = JSONObject()
        reference.ankleBones.forEach { (side, names) -> ankles.put(side, JSONArray(names)) }
        val radii = JSONObject()
        reference.footRadiusUnits.forEach { (side, value) -> radii.put(side, round6(value)) }
        return JSONObject()
            .put("method", reference.method)
            .put("floor_y", round6(reference.floorY))
            .put("top_y", round6(reference.topY))
            .put("height_units", round6(reference.heightUnits))
            .put("head_samples", reference.headSamples)
            .put("foot_samples", feet)
            .put("ankle_bones", ankles)
            .put("head_radius_units", round6(reference.headRadiusUnits))
            .put("foot_radius_units", radii)
            .put("estimated", reference.estimated)
    }

    private fun weightedJson(prepared: PreparedMesh): JSONObject {
        val counts = IntArray(Rig.SLOTS.size)
        for (i in prepared.slots.indices) {
            val keys = prepared.slots[i]
            for (k in keys.indices) if (prepared.slotWeights[i][k] > 0f) counts[keys[k]]++
        }
        val json = JSONObject()
        Rig.SLOTS.forEachIndexed { slot, name -> json.put(name, counts[slot]) }
        return json
    }

    private fun jointsJson(model: PmxModel, joints: Map<String, Int>): JSONObject {
        val json = JSONObject()
        for ((role, index) in joints) json.put(role, model.bones[index].name)
        return json
    }

}