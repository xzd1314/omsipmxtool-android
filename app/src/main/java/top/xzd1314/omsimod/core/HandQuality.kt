// SPDX-License-Identifier: AGPL-3.0-only
// Android port of hand_quality.py: conservative static-mesh checks, independent
// of any game's grip algorithm.
package top.xzd1314.omsimod.core

data class ThumbQuality(
    val safe: Boolean,
    val distortedEdges: Int,
    val collapsedEdges: Int,
    val maxEdgeRatio: Double,
    val minEdgeRatio: Double,
    val maxEdgeChangeM: Double,
    val maxSeamGapM: Double,
    val edgeChangeLimitM: Double,
    val seamGapLimitM: Double,
)

object HandQuality {

    fun thumbMeshQuality(
        model: PmxModel,
        before: DoubleArray,
        after: DoubleArray,
        forearmLength: Double,
    ): ThumbQuality {
        val edges = HashSet<Long>()
        val visible = HashSet<Int>()
        var offset = 0
        for (material in model.materials) {
            val faces = model.indices
            val end = offset + material.count
            offset = end
            if (material.diffuse[3] <= 0f) continue
            for (k in offset - material.count until end) visible.add(faces[k])
            var k = offset - material.count
            while (k + 2 < end) {
                val a = faces[k]
                val b = faces[k + 1]
                val c = faces[k + 2]
                edges.add(edgeKey(a, b))
                edges.add(edgeKey(b, c))
                edges.add(edgeKey(c, a))
                k += 3
            }
        }
        var maxRatio = 1.0
        var minRatio = 1.0
        var maxChange = 0.0
        var distorted = 0
        var collapsed = 0
        for (key in edges) {
            val a = (key ushr 32).toInt()
            val b = key.toInt()
            val unchanged = before[a * 3] == after[a * 3] && before[a * 3 + 1] == after[a * 3 + 1] &&
                before[a * 3 + 2] == after[a * 3 + 2] &&
                before[b * 3] == after[b * 3] && before[b * 3 + 1] == after[b * 3 + 1] &&
                before[b * 3 + 2] == after[b * 3 + 2]
            if (unchanged) continue
            val old = distance(before, a, b)
            val new = distance(after, a, b)
            if (old < 1e-7) continue
            val ratio = new / old
            val change = Math.abs(new - old)
            if (ratio > maxRatio) maxRatio = ratio
            if (ratio < minRatio) minRatio = ratio
            if (change > maxChange) maxChange = change
            if ((ratio > 1.5 || ratio < 0.5) && change > forearmLength * 0.01) distorted++
            if (ratio < 0.25 && change > forearmLength * 0.01) collapsed++
        }
        val seams = HashMap<String, Int>()
        var maxGap = 0.0
        for (index in visible.sorted()) {
            val key = "${round7(before[index * 3])},${round7(before[index * 3 + 1])},${round7(before[index * 3 + 2])}"
            val other = seams[key]
            if (other != null) {
                val gap = distance(after, index, other)
                if (gap > maxGap) maxGap = gap
            } else {
                seams[key] = index
            }
        }
        return ThumbQuality(
            safe = collapsed == 0 && maxGap <= forearmLength * 0.001,
            distortedEdges = distorted,
            collapsedEdges = collapsed,
            maxEdgeRatio = maxRatio,
            minEdgeRatio = minRatio,
            maxEdgeChangeM = maxChange,
            maxSeamGapM = maxGap,
            edgeChangeLimitM = forearmLength * 0.01,
            seamGapLimitM = forearmLength * 0.001,
        )
    }

    private fun edgeKey(a: Int, b: Int): Long {
        val low = minOf(a, b).toLong()
        val high = maxOf(a, b).toLong()
        return (low shl 32) or high
    }

    private fun distance(array: DoubleArray, a: Int, b: Int): Double {
        val dx = array[a * 3] - array[b * 3]
        val dy = array[a * 3 + 1] - array[b * 3 + 1]
        val dz = array[a * 3 + 2] - array[b * 3 + 2]
        return Math.sqrt(dx * dx + dy * dy + dz * dz)
    }

    private fun round7(value: Double): Long = Math.round(value * 1e7)
}