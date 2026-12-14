// SPDX-License-Identifier: AGPL-3.0-only
// Android port of body_visibility.py. Only the converter's unencrypted O3D v1
// layout is accepted. Three unreferenced vertices carry a signature and a group
// mask in ordinary, normalized weights; rendered data stays untouched.
package top.xzd1314.omsimod.core

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

object BodyVisibility {

    private const val MARKER_A = 9 // torso
    private const val MARKER_B = 8 // hips

    private class ParsedMesh(
        val vertices: List<ByteArray>,
        val faces: List<IntArray>,
        val weights: Array<HashMap<Int, Double>>,
        val middle: ByteArray,
    )

    private class Reader(private val data: ByteArray) {
        var at = 0

        fun take(n: Int): ByteArray {
            if (n < 0 || at + n > data.size) throw ConversionException("O3D 文件不完整。")
            val out = data.copyOfRange(at, at + n)
            at += n
            return out
        }

        fun buffer(n: Int): ByteBuffer = ByteBuffer.wrap(take(n)).order(ByteOrder.LITTLE_ENDIAN)

        fun expect(values: ByteArray) {
            if (!take(values.size).contentEquals(values)) {
                throw ConversionException("仅支持 omsipmxtool 生成的 O3D v1 人物包。")
            }
        }

        fun u8(): Int = take(1)[0].toInt() and 0xFF
        fun u16(): Int = buffer(2).getShort(0).toInt() and 0xFFFF
    }

    private fun parse(data: ByteArray): ParsedMesh {
        val r = Reader(data)
        r.expect(byteArrayOf(0x84.toByte(), 0x19, 0x01, 0x17))
        val vertexCount = r.u16()
        val vertices = List(vertexCount) { r.take(32) }
        r.expect(byteArrayOf(0x49))
        val faceCount = r.u16()
        val faces = List(faceCount) { r.take(8) }.map { raw ->
            val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
            intArrayOf(buf.getShort(0).toInt() and 0xFFFF, buf.getShort(2).toInt() and 0xFFFF, buf.getShort(4).toInt() and 0xFFFF, buf.getShort(6).toInt())
        }
        if (vertices.isEmpty() || faces.isEmpty() ||
            faces.any { maxOf(it[0], it[1], it[2]) >= vertices.size || it[3] != 0 }
        ) {
            throw ConversionException("O3D 三角面索引或材质无效。")
        }
        val middleStart = r.at
        r.expect(byteArrayOf(0x26, 0x01, 0x00))
        r.take(44)
        r.take(r.u8())
        r.expect(byteArrayOf(0x79))
        val transform = DoubleArray(16) { r.take(4).let { b -> ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).getFloat(0).toDouble() } }
        for (i in 0 until 16) {
            val expected = if (i % 5 == 0) 1.0 else 0.0
            if (Math.abs(transform[i] - expected) > 1e-6) throw ConversionException("不支持带额外变换的模型。")
        }
        val middle = data.copyOfRange(middleStart, r.at)
        r.expect(byteArrayOf(0x54))
        if (r.u16() != Rig.SLOTS.size) throw ConversionException("需要本转换器的 13 部位骨骼。")
        val weights = Array(vertices.size) { HashMap<Int, Double>() }
        for (slot in Rig.SLOTS.indices) {
            val name = String(r.take(r.u8()), Charsets.US_ASCII)
            if (name != Rig.SLOTS[slot]) throw ConversionException("模型骨骼顺序不匹配。")
            val entries = r.u16()
            repeat(entries) {
                val index = r.u16()
                val value = ByteBuffer.wrap(r.take(4)).order(ByteOrder.LITTLE_ENDIAN).getFloat(0).toDouble()
                if (index >= vertices.size || weights[index].containsKey(slot) || !value.isFinite() || value <= 0.0) {
                    throw ConversionException("模型骨骼权重无效。")
                }
                weights[index][slot] = value
            }
        }
        if (r.at != data.size || weights.any { it.isEmpty() || it.size > 4 }) {
            throw ConversionException("模型包含不支持的数据或权重。")
        }
        return ParsedMesh(vertices, faces, weights, middle)
    }

    private fun markerWeights(mask: Int): List<HashMap<Int, Double>> = listOf(
        hashMapOf(MARKER_A to 0.75, MARKER_B to 0.25),
        hashMapOf(MARKER_B to 0.625, MARKER_A to 0.375),
        hashMapOf(MARKER_A to 0.5 + mask / 32768.0, MARKER_B to 0.5 - mask / 32768.0),
    )

    /** Split one exported mesh into whole-face groups, each tagged with its slot mask. */
    fun split(data: ByteArray): List<Pair<Int, ByteArray>> {
        val mesh = parse(data)
        val dominant = IntArray(mesh.vertices.size) { i ->
            val entry = mesh.weights[i].entries.maxWithOrNull(
                compareBy<Map.Entry<Int, Double>> { it.value }.thenByDescending { it.key },
            )!!
            entry.key
        }
        val groups = LinkedHashMap<Int, MutableList<IntArray>>()
        for (face in mesh.faces) {
            var mask = 0
            for (k in 0 until 3) mask = mask or (1 shl dominant[face[k]])
            groups.getOrPut(mask) { ArrayList() }.add(face)
        }
        val results = ArrayList<Pair<Int, ByteArray>>()
        for ((mask, faces) in groups.toSortedMap()) {
            var start = 0
            while (start < faces.size) {
                val chunk = faces.subList(start, minOf(start + 20000, faces.size))
                start += 20000
                val local = HashMap<Int, Int>()
                val keys = ArrayList<Int>()
                val triangles = ArrayList<IntArray>()
                for (face in chunk) {
                    val tri = IntArray(3)
                    for (k in 0 until 3) {
                        val index = face[k]
                        val existing = local[index]
                        if (existing == null) {
                            val mapped = keys.size + 3
                            local[index] = mapped
                            keys.add(index)
                            tri[k] = mapped
                        } else {
                            tri[k] = existing
                        }
                    }
                    triangles.add(tri)
                }
                results.add(mask to encode(mesh, mask, keys, triangles))
            }
        }
        return results
    }

    private fun encode(
        mesh: ParsedMesh,
        mask: Int,
        keys: List<Int>,
        triangles: List<IntArray>,
    ): ByteArray {
        val markers = markerWeights(mask)
        val vertexBytes = ArrayList<ByteArray>(keys.size + 3)
        val vertexWeights = ArrayList<HashMap<Int, Double>>(keys.size + 3)
        repeat(3) {
            vertexBytes.add(mesh.vertices[keys[0]])
        }
        for (index in keys) {
            vertexBytes.add(mesh.vertices[index])
            vertexWeights.add(mesh.weights[index])
        }
        vertexWeights.addAll(0, markers)
        val out = ByteArrayOutputStream(vertexBytes.size * 40)
        fun u8(v: Int) = out.write(v and 0xFF)
        fun u16(v: Int) {
            if (v < 0 || v > 0xFFFF) throw ConversionException("O3D 数据超过 65535 项上限")
            out.write(v and 0xFF); out.write((v ushr 8) and 0xFF)
        }
        u8(0x84); u8(0x19); u8(0x01); u8(0x17); u16(vertexBytes.size)
        vertexBytes.forEach { out.write(it) }
        u8(0x49); u16(triangles.size)
        for (tri in triangles) {
            u16(tri[0]); u16(tri[1]); u16(tri[2]); u16(0)
        }
        out.write(mesh.middle)
        u8(0x54); u16(Rig.SLOTS.size)
        for (slot in Rig.SLOTS.indices) {
            val entries = ArrayList<Pair<Int, Double>>()
            for (i in vertexWeights.indices) {
                val weight = vertexWeights[i][slot]
                if (weight != null) entries.add(i to weight)
            }
            val nameBytes = Rig.SLOTS[slot].toByteArray(Charsets.US_ASCII)
            u8(nameBytes.size); out.write(nameBytes)
            u16(entries.size)
            for ((index, weight) in entries) {
                u16(index)
                val bits = java.lang.Float.floatToIntBits(weight.toFloat())
                out.write(bits and 0xFF); out.write((bits ushr 8) and 0xFF)
                out.write((bits ushr 16) and 0xFF); out.write((bits ushr 24) and 0xFF)
            }
        }
        return out.toByteArray()
    }
}