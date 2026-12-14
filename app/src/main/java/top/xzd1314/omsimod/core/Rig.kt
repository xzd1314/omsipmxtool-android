// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (c) 2026 omsipmxtool contributors
// Android port of rig.py: explicit 13-slot rig reduction; PMX model space kept until O3D export.
package top.xzd1314.omsimod.core

import java.text.Normalizer

object Rig {

    val SLOTS = listOf(
        "left_thigh", "right_thigh", "left_shin", "right_shin",
        "left_arm", "right_arm", "left_elbow", "right_elbow",
        "hips", "torso", "head", "left_hand", "right_hand",
    )

    val ALIASES: LinkedHashMap<String, List<String>> = linkedMapOf(
        "hips" to listOf("下半身", "hips", "pelvis", "lower body"),
        "torso" to listOf("上半身", "spine", "upper body"),
        "head" to listOf("頭", "head"),
        "neck" to listOf("首", "neck"),
    ).apply {
        for ((side, jp) in listOf("left" to "左", "right" to "右")) {
            put(
                "${side}_thigh",
                listOf("${jp}足", "${side}leg", "${side}thigh", "${side}upleg"),
            )
            put(
                "${side}_shin",
                listOf("${jp}ひざ", "${jp}膝", "${side}knee", "${side}lowerleg"),
            )
            put(
                "${side}_arm",
                listOf("${jp}腕", "${side}arm", "${side}upperarm"),
            )
            put(
                "${side}_elbow",
                listOf("${jp}ひじ", "${jp}肘", "${side}elbow", "${side}forearm"),
            )
            put(
                "${side}_hand",
                listOf("${jp}手首", "${side}wrist", "${side}hand"),
            )
        }
    }

    fun norm(value: String): String {
        val normalized = Normalizer.normalize(value, Normalizer.Form.NFKC).lowercase()
        val out = StringBuilder(normalized.length)
        for (c in normalized) if (c != ' ' && c != '_' && c != '.' && c != '-') out.append(c)
        return out.toString()
    }

    /** Exact named D counterparts, not arbitrary bones ending in D. */
    fun legDeformBones(model: PmxModel, role: String): List<Int> {
        if (role !in listOf("left_thigh", "right_thigh", "left_shin", "right_shin")) return emptyList()
        val names = ALIASES[role]!!.mapTo(HashSet()) { norm(it + "D") }
        return model.bones.indices.filter { index ->
            val bone = model.bones[index]
            norm(bone.name) in names || norm(bone.english) in names
        }
    }

    /** Resolve one role for conversion and the mapping editor. */
    fun identifyRole(model: PmxModel, role: String, overrides: Map<String, String>): Int {
        val aliases = ALIASES[role]!!
        val explicit = overrides[role]
        val hits: List<Int> = if (explicit != null) {
            model.bones.indices.filter { model.bones[it].name == explicit || model.bones[it].english == explicit }
        } else {
            val names = aliases.mapTo(HashSet()) { norm(it) }
            val named = model.bones.indices.filter {
                val bone = model.bones[it]
                norm(bone.name) in names || norm(bone.english) in names
            }
            named.ifEmpty { legDeformBones(model, role) }
        }
        if (hits.size != 1) {
            val detail = if (hits.isEmpty()) "未找到" else hits.joinToString("、") { model.bones[it].name }
            throw ConversionException("$role: 期望 1 根骨骼，实际 ${hits.size} 根（$detail）。请在骨骼映射中手动指定。")
        }
        var selected = hits[0]
        // Prefer the deformation pivot when the ordinary leg control is offset.
        if (explicit == null) {
            val deform = legDeformBones(model, role)
            if (deform.size == 1 &&
                model.bones[deform[0]].position.distanceTo(model.bones[selected].position) > 1e-4
            ) {
                selected = deform[0]
            }
        }
        return selected
    }

    fun identify(model: PmxModel, overrides: Map<String, String>): LinkedHashMap<String, Int> {
        val unknown = overrides.keys - ALIASES.keys
        if (unknown.isNotEmpty()) throw ConversionException("Unknown mapping roles: " + unknown.joinToString(", "))
        val result = LinkedHashMap<String, Int>()
        for (role in ALIASES.keys) result[role] = identifyRole(model, role, overrides)
        if (result.values.toSet().size != result.size) {
            throw ConversionException("Each required joint must refer to a different bone")
        }
        return result
    }
}

class PreparedMesh(
    val positions: DoubleArray,
    val normals: DoubleArray,
    val slots: Array<IntArray>,
    val slotWeights: Array<FloatArray>,
    val joints: LinkedHashMap<String, V3>,
)

/**
 * Collapse the PMX skeleton onto the 13 target slots, bake a T-pose and scale
 * the whole mesh to the requested height. Mirrors prepare() in rig.py.
 */
fun prepare(
    model: PmxModel,
    joints: LinkedHashMap<String, Int>,
    height: Double,
    bodyBounds: Pair<Double, Double>? = null,
): PreparedMesh {
    val positions = model.bones.map { it.position }.toMutableList()
    val direct = HashMap<Int, Int>()
    Rig.SLOTS.forEachIndexed { slot, name -> direct[joints.getValue(name)] = slot }
    direct[joints.getValue("neck")] = Rig.SLOTS.indexOf("head")

    for (role in listOf("left_thigh", "right_thigh", "left_shin", "right_shin")) {
        val deform = Rig.legDeformBones(model, role)
        if (deform.size > 1) throw ConversionException("$role: ambiguous D deformation bones")
        for (index in deform) {
            val slot = Rig.SLOTS.indexOf(role)
            if (direct.containsKey(index) && direct[index] != slot) {
                throw ConversionException("$role: D bone conflicts with the selected mapping")
            }
            if (positions[index].distanceTo(positions[joints.getValue(role)]) > 1e-4) {
                throw ConversionException(
                    "$role: D bone has a different rest position; map this role to ${model.bones[index].name}",
                )
            }
            direct[index] = slot
        }
        if (joints.getValue(role) in deform) {
            val names = Rig.ALIASES[role]!!.mapTo(HashSet()) { Rig.norm(it) }
            val ordinary = model.bones.indices.filter {
                val bone = model.bones[it]
                Rig.norm(bone.name) in names || Rig.norm(bone.english) in names
            }
            if (ordinary.size > 1) throw ConversionException("$role: ambiguous ordinary leg bones")
            for (index in ordinary) {
                val slot = Rig.SLOTS.indexOf(role)
                if (direct.containsKey(index) && direct[index] != slot) {
                    throw ConversionException("$role: ordinary leg conflicts with the selected mapping")
                }
                direct[index] = slot
            }
        }
    }

    val mapping = IntArray(model.bones.size)
    val fallback = ArrayList<String>()
    for (i in model.bones.indices) {
        var cursor = i
        while (cursor != -1 && !direct.containsKey(cursor)) cursor = model.bones[cursor].parent
        if (cursor == -1) {
            mapping[i] = Rig.SLOTS.indexOf("torso")
            fallback.add(model.bones[i].name)
        } else {
            mapping[i] = direct.getValue(cursor)
        }
    }
    if (fallback.isNotEmpty()) {
        model.warnings.add("Bones without a mapped ancestor follow torso: " + fallback.joinToString(", "))
    }

    val slotIndices = arrayOfNulls<IntArray>(model.vertexCount)
    val slotValues = arrayOfNulls<FloatArray>(model.vertexCount)
    val legHit = BooleanArray(4)
    for (v in 0 until model.vertexCount) {
        val totals = HashMap<Int, Float>(4)
        val boneIds = model.vertexBones[v]
        val weightValues = model.vertexWeights[v]
        for (k in boneIds.indices) {
            val w = weightValues[k]
            if (w <= 0f) continue
            val boneIdx = boneIds[k]
            if (boneIdx < 0) continue
            val slot = mapping[boneIdx]
            totals[slot] = (totals[slot] ?: 0f) + w
        }
        val sum = totals.values.sum()
        if (sum <= 0f) {
            // The desktop converter rejects such vertices in the parser; keep a
            // deterministic fallback so a hostile file cannot silently pass.
            slotIndices[v] = intArrayOf(Rig.SLOTS.indexOf("torso"))
            slotValues[v] = floatArrayOf(1f)
            continue
        }
        val keys = totals.keys.toIntArray()
        val values = FloatArray(keys.size) { totals.getValue(keys[it]) / sum }
        for (value in values) if (value <= 0f) continue
        slotIndices[v] = keys
        slotValues[v] = values
        for (k in keys.indices) if (keys[k] < 4 && values[k] > 0f) legHit[keys[k]] = true
    }
    val emptyLegs = listOf("left_thigh", "right_thigh", "left_shin", "right_shin")
        .filterIndexed { index, _ -> !legHit[index] }
    if (emptyLegs.isNotEmpty()) {
        model.warnings.add("Leg bones have no vertex weights; leg animation cannot deform these parts: " + emptyLegs.joinToString(", "))
    }

    val verts = model.positions.copyOf()
    val normals = model.normals.copyOf()

    fun rotatePoint(p: V3, source: V3, target: V3) = rotateVector(p, source, target)
    fun pointOf(array: DoubleArray, i: Int) = V3(array[i * 3], array[i * 3 + 1], array[i * 3 + 2])
    fun writePoint(array: DoubleArray, i: Int, v: V3) {
        array[i * 3] = v.x; array[i * 3 + 1] = v.y; array[i * 3 + 2] = v.z
    }
    fun pointOf(list: MutableList<V3>, i: Int) = list[i]

    for (side in listOf("left", "right")) {
        val ids = listOf("arm", "elbow", "hand").map { joints.getValue("${side}_$it") }
        val shoulder = positions[ids[0]]
        val elbow = positions[ids[1]]
        val hand = positions[ids[2]]
        if ((elbow - shoulder).unit().dot((hand - elbow).unit()) < 0.97) {
            throw ConversionException("$side elbow is bent: supply a straight-arm T/A rest pose")
        }
        val direction = hand - shoulder
        val target = V3(if (direction.x > 0) 1.0 else -1.0, 0.0, 0.0)
        if (Math.abs(direction.unit().x) < 0.4) {
            throw ConversionException("$side arm is not a supported T/A pose")
        }
        val slots = setOf(
            Rig.SLOTS.indexOf("${side}_arm"),
            Rig.SLOTS.indexOf("${side}_elbow"),
            Rig.SLOTS.indexOf("${side}_hand"),
        )
        for (i in 0 until model.vertexCount) {
            val keys = slotIndices[i] ?: continue
            val values = slotValues[i] ?: continue
            var influence = 0.0
            for (k in keys.indices) if (keys[k] in slots) influence += values[k].toDouble()
            if (influence == 0.0) continue
            val p = pointOf(verts, i)
            val q = rotatePoint(p - shoulder, direction, target)
            writePoint(
                verts, i,
                V3(
                    p.x + influence * (shoulder.x + q.x - p.x),
                    p.y + influence * (shoulder.y + q.y - p.y),
                    p.z + influence * (shoulder.z + q.z - p.z),
                ),
            )
            val n = pointOf(normals, i)
            val rn = rotatePoint(n, direction, target)
            val blended = V3(
                n.x + influence * (rn.x - n.x),
                n.y + influence * (rn.y - n.y),
                n.z + influence * (rn.z - n.z),
            )
            writePoint(normals, i, blended.unit())
        }
        for (index in ids) {
            val q = rotatePoint(positions[index] - shoulder, direction, target)
            positions[index] = shoulder + q
        }
    }

    val right = positions[joints.getValue("right_thigh")]
    val left = positions[joints.getValue("left_thigh")]
    if (Math.abs(right.x - left.x) < 1e-5) {
        throw ConversionException("Cannot establish left/right axis from thighs")
    }
    val sign = if (right.x > left.x) 1.0 else -1.0
    val centerX = (right.x + left.x) / 2
    val centerZ = (right.z + left.z) / 2
    val floor: Double
    val top: Double
    if (bodyBounds != null) {
        floor = bodyBounds.first
        top = bodyBounds.second
    } else {
        var min = Double.MAX_VALUE
        var max = -Double.MAX_VALUE
        for (i in 0 until model.vertexCount) {
            val y = verts[i * 3 + 1]
            if (y < min) min = y
            if (y > max) max = y
        }
        floor = min
        top = max
    }
    if (top - floor < 1e-6) throw ConversionException("Model has no height")
    val scale = height / (top - floor)

    fun transform(p: V3) = V3((p.x - centerX) * sign * scale, (p.y - floor) * scale, (p.z - centerZ) * sign * scale)

    for (i in 0 until model.vertexCount) {
        writePoint(verts, i, transform(pointOf(verts, i)))
        val n = pointOf(normals, i)
        writePoint(normals, i, V3(n.x * sign, n.y, n.z * sign).unit())
    }
    val jointPositions = LinkedHashMap<String, V3>()
    for ((role, index) in joints) jointPositions[role] = transform(positions[index])

    if (bodyBounds == null) {
        model.warnings.add("Height uses full mesh bounds (including hair/accessories); inspect scale in game.")
    } else {
        model.warnings.add(
            "Special-body mode uses estimated head/foot bounds for scale and floor. All accessories are retained, " +
                "including geometry below the feet; inspect size, seating and ground/vehicle intersections in game.",
        )
    }
    model.warnings.add("Extra bones are collapsed; asymmetry is retained in geometry, not in mirrored joint parameters.")

    @Suppress("UNCHECKED_CAST")
    return PreparedMesh(
        positions = verts,
        normals = normals,
        slots = slotIndices as Array<IntArray>,
        slotWeights = slotValues as Array<FloatArray>,
        joints = jointPositions,
    )
}