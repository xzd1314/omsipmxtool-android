// SPDX-License-Identifier: AGPL-3.0-only
// Android port of thumb_pose.py: optional thumb rest-pose adaptation for the
// target's flat-hand convention. Uses PMX thumb chains and proper rotations,
// never a reflection. This is an asset adaptation, not the game's grip code.
package top.xzd1314.omsimod.core

data class ThumbResult(
    val status: String,
    val reason: String? = null,
    val rotationDegrees: Double = 0.0,
    val affectedVertices: Int = 0,
    val candidateVertices: Int = 0,
    val bones: List<String> = emptyList(),
    val quality: ThumbQuality? = null,
    val warning: String? = null,
)

class ThumbAdaptation(
    val positions: DoubleArray,
    val normals: DoubleArray,
    val results: Map<String, ThumbResult>,
)

object ThumbPose {

    private fun thumbName(raw: String, side: String): Boolean {
        val name = Rig.norm(raw.substringAfterLast(':'))
        val jp = if (side == "right") "右" else "左"
        val short = side.substring(0, 1)
        val patterns = listOf(
            Regex("${jp}親指[0123]"),
            Regex("(?:$side|$short)(?:hand)?thumb0?[0123]"),
            Regex("thumb0?[0123](?:$side|$short)"),
        )
        return patterns.any { it.matchEntire(name) != null }
    }

    fun adapt(
        model: PmxModel,
        joints: Map<String, Int>,
        prepared: PreparedMesh,
    ): ThumbAdaptation {
        var out = prepared.positions.copyOf()
        var outNormals = prepared.normals.copyOf()
        val results = LinkedHashMap<String, ThumbResult>()
        val right = model.bones[joints.getValue("right_thigh")].position
        val left = model.bones[joints.getValue("left_thigh")].position
        val sign = if (right.x > left.x) 1.0 else -1.0

        for (side in listOf("left", "right")) {
            val wristIndex = joints.getValue("${side}_hand")

            fun underWrist(start: Int): Boolean {
                var cursor = start
                while (cursor != -1 && cursor != wristIndex) cursor = model.bones[cursor].parent
                return cursor == wristIndex
            }

            val thumb = model.bones.indices.filterTo(HashSet()) { index ->
                val bone = model.bones[index]
                (thumbName(bone.name, side) || thumbName(bone.english, side)) && underWrist(index)
            }
            val roots = thumb.filter { model.bones[it].parent !in thumb }
            val parents = thumb.mapTo(HashSet()) { model.bones[it].parent }
            val tips = thumb.filter { it !in parents }
            if (roots.size != 1 || tips.size != 1 || thumb.size < 2) {
                results[side] = ThumbResult("skipped", reason = "missing_or_ambiguous_thumb_chain")
                continue
            }
            val sourceShoulder = model.bones[joints.getValue("${side}_arm")].position
            val sourceWrist = model.bones[wristIndex].position
            val sourceDirection = sourceWrist - sourceShoulder
            val target = V3(if (sourceDirection.x > 0) 1.0 else -1.0, 0.0, 0.0)
            val wrist = prepared.joints.getValue("${side}_hand")
            val scale = (wrist - prepared.joints.getValue("${side}_arm")).length() / sourceDirection.length()

            fun mappedPoint(index: Int): V3 {
                val q = rotateVector(model.bones[index].position - sourceWrist, sourceDirection, target)
                return V3(
                    wrist.x + q.x * sign * scale,
                    wrist.y + q.y * scale,
                    wrist.z + q.z * sign * scale,
                )
            }

            val pivot = mappedPoint(roots[0])
            val tip = mappedPoint(tips[0])
            val axis = (wrist - prepared.joints.getValue("${side}_elbow")).unit()
            val direction = tip - pivot
            val acrossRaw = V3(
                direction.x - axis.x * direction.dot(axis),
                direction.y - axis.y * direction.dot(axis),
                direction.z - axis.z * direction.dot(axis),
            )
            val desiredRaw = V3(
                (if (0 == 2) 1.0 else 0.0) - axis.x * axis.z,
                (if (1 == 2) 1.0 else 0.0) - axis.y * axis.z,
                (if (2 == 2) 1.0 else 0.0) - axis.z * axis.z,
            )
            if (acrossRaw.length() < 1e-6 || desiredRaw.length() < 1e-6) {
                results[side] = ThumbResult("skipped", reason = "degenerate_thumb_direction")
                continue
            }
            val across = acrossRaw.unit()
            val desired = desiredRaw.unit()
            val angle = Math.atan2(axis.dot(across.cross(desired)), across.dot(desired))
            if (Math.abs(angle) > Math.toRadians(110.0)) {
                results[side] = ThumbResult("skipped", reason = "thumb_points_away_from_expected_side")
                continue
            }
            val c = Math.cos(angle)
            val s = Math.sin(angle)

            fun turn(vector: V3): V3 {
                val vCross = axis.cross(vector)
                return V3(
                    vector.x * c + vCross.x * s + axis.x * axis.dot(vector) * (1 - c),
                    vector.y * c + vCross.y * s + axis.y * axis.dot(vector) * (1 - c),
                    vector.z * c + vCross.z * s + axis.z * axis.dot(vector) * (1 - c),
                )
            }

            var count = 0
            val candidate = out.copyOf()
            val candidateNormals = outNormals.copyOf()
            for (i in 0 until model.vertexCount) {
                val boneIds = model.vertexBones[i]
                val weightValues = model.vertexWeights[i]
                var total = 0.0
                var influence = 0.0
                for (k in boneIds.indices) {
                    val w = weightValues[k]
                    if (w <= 0f) continue
                    total += w
                    if (boneIds[k] in thumb) influence += w
                }
                if (total <= 0.0 || influence <= 0.0) continue
                val blend = influence / total
                val old = V3(out[i * 3], out[i * 3 + 1], out[i * 3 + 2])
                val q = turn(old - pivot)
                candidate[i * 3] = old.x + blend * (pivot.x + q.x - old.x)
                candidate[i * 3 + 1] = old.y + blend * (pivot.y + q.y - old.y)
                candidate[i * 3 + 2] = old.z + blend * (pivot.z + q.z - old.z)
                val n = V3(outNormals[i * 3], outNormals[i * 3 + 1], outNormals[i * 3 + 2])
                val rotated = turn(n)
                val blended = V3(
                    n.x + blend * (rotated.x - n.x),
                    n.y + blend * (rotated.y - n.y),
                    n.z + blend * (rotated.z - n.z),
                ).unit()
                candidateNormals[i * 3] = blended.x
                candidateNormals[i * 3 + 1] = blended.y
                candidateNormals[i * 3 + 2] = blended.z
                count++
            }
            val forearmLength = (wrist - prepared.joints.getValue("${side}_elbow")).length()
            val quality = HandQuality.thumbMeshQuality(model, out, candidate, forearmLength)
            var result = ThumbResult(
                status = if (count > 0) "adapted" else "skipped",
                rotationDegrees = Math.toDegrees(angle),
                affectedVertices = count,
                bones = thumb.sorted().map { model.bones[it].name },
                quality = quality,
            )
            if (count == 0) {
                result = result.copy(reason = "no_thumb_vertex_weights")
            } else if (!quality.safe) {
                result = result.copy(
                    status = "skipped",
                    reason = "unsafe_static_mesh_deformation",
                    affectedVertices = 0,
                    candidateVertices = count,
                )
            } else {
                out = candidate
                outNormals = candidateNormals
                if (quality.distortedEdges > 0) {
                    result = result.copy(warning = "local_edge_distortion_requires_visual_check")
                }
            }
            results[side] = result
        }
        return ThumbAdaptation(out, outNormals, results)
    }
}