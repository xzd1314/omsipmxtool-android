// SPDX-License-Identifier: AGPL-3.0-only
// Android port of hand_reference.py: measure the HUM hand reference from exported,
// visible middle-finger geometry. HUM has one right-hand reference for both hands.
package top.xzd1314.omsimod.core

data class SideHand(val lengthM: Double, val sampleVertices: Int)

data class HandReferenceResult(
    val method: String,
    val lengthM: Double,
    val side: String?,
    val measuredSides: Map<String, SideHand>,
)

object HandReference {

    private fun middleName(raw: String, side: String): Boolean {
        val name = Rig.norm(raw.substringAfterLast(':'))
        val jp = if (side == "right") "右" else "左"
        val short = side.substring(0, 1)
        val patterns = listOf(
            Regex("${jp}中指[123]"),
            Regex("(?:$side|$short)(?:middlefinger|handmiddle|middle)0?[123]"),
            Regex("(?:middlefinger|middle)0?[123](?:$side|$short)"),
        )
        return patterns.any { it.matchEntire(name) != null }
    }

    fun measure(
        model: PmxModel,
        joints: Map<String, Int>,
        prepared: PreparedMesh,
        height: Double,
    ): HandReferenceResult {
        val visible = BooleanArray(model.vertexCount)
        var offset = 0
        for (material in model.materials) {
            if (material.diffuse[3] > 0f) {
                for (k in offset until offset + material.count) visible[model.indices[k]] = true
            }
            offset += material.count
        }

        val estimates = LinkedHashMap<String, SideHand>()
        for (side in listOf("right", "left")) {
            val wristIndex = joints.getValue("${side}_hand")
            val slot = Rig.SLOTS.indexOf("${side}_hand")
            val memo = HashMap<Int, Boolean>()

            fun descends(start: Int): Boolean {
                val path = ArrayList<Int>()
                var cursor = start
                while (!memo.containsKey(cursor)) {
                    path.add(cursor)
                    cursor = model.bones[cursor].parent
                }
                val result = memo.getValue(cursor)
                for (node in path) memo[node] = result
                return result
            }
            memo[wristIndex] = true
            memo[-1] = false

            val middle = model.bones.indices.filterTo(HashSet()) { index ->
                val bone = model.bones[index]
                (middleName(bone.name, side) || middleName(bone.english, side)) && descends(index)
            }
            if (middle.isEmpty()) continue
            val wrist = prepared.joints.getValue("${side}_hand")
            val direction = if (side == "right") 1.0 else -1.0
            val distances = ArrayList<Double>()
            for (i in 0 until model.vertexCount) {
                if (!visible[i]) continue
                val keys = prepared.slots[i]
                val values = prepared.slotWeights[i]
                var slotWeight = 0.0
                for (k in keys.indices) if (keys[k] == slot) slotWeight += values[k]
                if (slotWeight <= 0.5) continue
                var middleWeight = 0.0
                val boneIds = model.vertexBones[i]
                val weightValues = model.vertexWeights[i]
                for (k in boneIds.indices) {
                    if (boneIds[k] in middle && weightValues[k] > 0f) middleWeight += weightValues[k]
                }
                if (middleWeight <= 0.5) continue
                val distance = direction * (prepared.positions[i * 3] - wrist.x)
                if (distance > 0) distances.add(distance)
            }
            if (distances.size < 8) continue
            distances.sort()
            val measured = distances[(0.98 * (distances.size - 1)).toInt()]
            if (measured < height * 0.025 || measured > height * 0.2) continue
            estimates[side] = SideHand(measured, distances.size)
        }

        val side = listOf("right", "left").firstOrNull { estimates.containsKey(it) } ?: return HandReferenceResult(
            method = "height_ratio_fallback",
            lengthM = height * 0.07,
            side = null,
            measuredSides = emptyMap(),
        )
        return HandReferenceResult(
            method = "middle_finger_vertices",
            lengthM = estimates.getValue(side).lengthM,
            side = side,
            measuredSides = estimates,
        )
    }
}