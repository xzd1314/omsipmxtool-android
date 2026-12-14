// SPDX-License-Identifier: AGPL-3.0-only
// Android port of special_body.py: estimate a humanoid body reference without
// distant wings or clothing tails. All geometry is still exported.
package top.xzd1314.omsimod.core

data class BodyReference(
    val method: String,
    val floorY: Double,
    val topY: Double,
    val heightUnits: Double,
    val headSamples: Int,
    val footSamples: Map<String, Int>,
    val ankleBones: Map<String, List<String>>,
    val headRadiusUnits: Double,
    val footRadiusUnits: Map<String, Double>,
    val estimated: Boolean = true,
)

object SpecialBody {

    fun measure(model: PmxModel, joints: Map<String, Int>): BodyReference {
        fun named(bone: PmxBone, names: Set<String>): Boolean {
            val short = bone.name.substringAfterLast(':')
            return Rig.norm(short) in names || Rig.norm(bone.english.substringAfterLast(':')) in names
        }

        fun under(start: Int, roots: Set<Int>): Boolean {
            var cursor = start
            while (cursor != -1) {
                if (cursor in roots) return true
                cursor = model.bones[cursor].parent
            }
            return false
        }

        val visible = HashSet<Int>()
        var offset = 0
        for (material in model.materials) {
            if (material.diffuse[3] > 0f) {
                for (k in offset until offset + material.count) visible.add(model.indices[k])
            }
            offset += material.count
        }

        val head = model.bones[joints.getValue("head")].position
        val neck = model.bones[joints.getValue("neck")].position
        val headRadius = 2 * (head - neck).length()
        if (headRadius < 1e-6) {
            throw ConversionException("特殊体型模式无法测量头部：头和颈关节重合。")
        }
        val headSet = setOf(joints.getValue("head"))
        val headBones = model.bones.indices.filterTo(HashSet()) { under(it, headSet) }

        fun samples(bones: Set<Int>, pivot: V3, radius: Double): List<Double> {
            val result = ArrayList<Double>()
            for (i in visible) {
                val boneIds = model.vertexBones[i]
                val weightValues = model.vertexWeights[i]
                var total = 0.0
                var weight = 0.0
                for (k in boneIds.indices) {
                    val w = weightValues[k]
                    if (w <= 0f) continue
                    total += w
                    if (boneIds[k] in bones) weight += w
                }
                if (weight <= total * 0.5) continue
                val vertex = model.position(i)
                if ((vertex - pivot).length() > radius) continue
                result.add(vertex.y)
            }
            return result
        }

        val headSamples = samples(headBones, head, headRadius)
        if (headSamples.size < 8) {
            throw ConversionException("特殊体型模式缺少可靠的头部网格，请检查头部骨骼映射。")
        }

        val feet = LinkedHashMap<String, List<Double>>()
        val ankleNames = LinkedHashMap<String, List<String>>()
        val radii = LinkedHashMap<String, Double>()
        for ((side, jp) in listOf("left" to "左", "right" to "右")) {
            val shinNames = HashSet<String>()
            for (name in Rig.ALIASES.getValue("${side}_shin")) shinNames.add(Rig.norm(name))
            for (name in Rig.ALIASES.getValue("${side}_shin")) shinNames.add(Rig.norm(name) + "d")
            val shins = HashSet<Int>(shinNames.size + 1)
            shins.add(joints.getValue("${side}_shin"))
            model.bones.forEachIndexed { index, bone -> if (named(bone, shinNames)) shins.add(index) }
            val footNames = setOf(
                jp + "足首", jp + "足首D", side + "foot", side + "ankle", side + "footD", side + "ankleD",
            ).mapTo(HashSet()) { Rig.norm(it) }
            val ankles = model.bones.indices.filter { named(model.bones[it], footNames) && under(it, shins) }
            if (ankles.isEmpty()) {
                throw ConversionException("特殊体型模式无法识别${jp}脚踝，需要标准人体脚部骨骼。")
            }
            val pivot = model.bones[ankles[0]].position
            if (ankles.any { model.bones[it].position.distanceTo(pivot) > 1e-4 }) {
                throw ConversionException("特殊体型模式的${jp}脚踝位置存在歧义，请先检查骨骼。")
            }
            val radius = 0.75 * (model.bones[joints.getValue("${side}_shin")].position - pivot).length()
            val footBones = model.bones.indices.filterTo(HashSet()) { under(it, ankles.toSet()) }
            val footSamples = samples(footBones, pivot, radius)
            if (footSamples.size < 8) {
                throw ConversionException("特殊体型模式缺少可靠的${jp}脚部网格，无法确定脚底。")
            }
            feet[side] = footSamples
            ankleNames[side] = ankles.map { model.bones[it].name }
            radii[side] = radius
        }

        val floor = feet.values.minOf { it.min() }
        val top = headSamples.max()
        if (!(top - floor).isFinite() || top - floor <= 1e-6) {
            throw ConversionException("特殊体型模式无法确定有效的主体高度。")
        }
        return BodyReference(
            method = "visible_mesh_near_head_and_ankles",
            floorY = floor,
            topY = top,
            heightUnits = top - floor,
            headSamples = headSamples.size,
            footSamples = feet.mapValues { it.value.size },
            ankleBones = ankleNames,
            headRadiusUnits = headRadius,
            footRadiusUnits = radii,
        )
    }
}