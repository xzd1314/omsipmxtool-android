// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright 2014 MMD Tools authors (referenced implementation)
// Copyright (c) 2026 omsipmxtool contributors (adaptations)
// Android port: reads the geometry/material/bone prefix of PMX 2.0/2.1. No MMD runtime.
package top.xzd1314.omsimod.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset

data class PmxBone(
    val name: String,
    val english: String,
    val position: V3,
    val parent: Int,
)

data class PmxMaterial(
    val name: String,
    val diffuse: FloatArray,
    val texture: Int,
    val count: Int,
    val doubleSided: Boolean,
)

data class PmxMetadata(
    val name: String,
    val englishName: String,
    val comment: String,
    val englishComment: String,
)

/**
 * Vertex data is stored in flat arrays: a 150k-vertex character costs roughly
 * 12 MB here instead of hundreds of small objects, which matters on phones.
 */
class PmxModel(
    val name: String,
    val positions: DoubleArray,
    val normals: DoubleArray,
    val uvs: FloatArray,
    val vertexBones: Array<IntArray>,
    val vertexWeights: Array<FloatArray>,
    val indices: IntArray,
    val textures: List<String>,
    val materials: List<PmxMaterial>,
    val bones: List<PmxBone>,
    val warnings: MutableList<String>,
) {
    val vertexCount: Int get() = positions.size / 3
    val triangleCount: Int get() = indices.size / 3

    fun position(i: Int) = V3(positions[i * 3], positions[i * 3 + 1], positions[i * 3 + 2])
    fun normal(i: Int) = V3(normals[i * 3], normals[i * 3 + 1], normals[i * 3 + 2])

    /** Conventional MMD scale; PMX has no authoritative real-world height field. */
    fun estimatedHeight(): Double {
        if (vertexCount == 0) throw ConversionException("模型没有顶点，无法读取高度。")
        var min = Double.MAX_VALUE
        var max = -Double.MAX_VALUE
        for (i in 0 until vertexCount) {
            val y = positions[i * 3 + 1]
            if (y < min) min = y
            if (y > max) max = y
        }
        return (max - min) * 0.08
    }
}

private class ByteReader(private val data: ByteArray) {
    var pos = 0
    var encoding: Charset = Charsets.UTF_16LE
    var sizes: IntArray = intArrayOf(1, 1, 1, 1, 1, 1)
    private val buffer: ByteBuffer = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)

    fun take(n: Int): ByteArray {
        if (n < 0 || pos + n > data.size) throw ConversionException("Truncated PMX at byte $pos")
        val out = data.copyOfRange(pos, pos + n)
        pos += n
        return out
    }

    fun u8(): Int {
        if (pos + 1 > data.size) throw ConversionException("Truncated PMX at byte $pos")
        return data[pos++].toInt() and 0xFF
    }

    fun i8(): Int {
        if (pos + 1 > data.size) throw ConversionException("Truncated PMX at byte $pos")
        return data[pos++].toInt()
    }

    fun u16(): Int {
        if (pos + 2 > data.size) throw ConversionException("Truncated PMX at byte $pos")
        val v = buffer.getShort(pos).toInt() and 0xFFFF
        pos += 2
        return v
    }

    fun i16(): Int {
        if (pos + 2 > data.size) throw ConversionException("Truncated PMX at byte $pos")
        val v = buffer.getShort(pos).toInt()
        pos += 2
        return v
    }

    fun i32(): Int {
        if (pos + 4 > data.size) throw ConversionException("Truncated PMX at byte $pos")
        val v = buffer.getInt(pos)
        pos += 4
        return v
    }

    fun f32(): Double {
        val v = f32raw()
        if (!v.isFinite()) throw ConversionException("Non-finite number in PMX")
        return v
    }

    fun f32raw(): Double {
        if (pos + 4 > data.size) throw ConversionException("Truncated PMX at byte $pos")
        val v = buffer.getFloat(pos).toDouble()
        pos += 4
        return v
    }

    fun count(): Int {
        val n = i32()
        val limit = minOf(10_000_000, data.size - pos)
        if (n < 0 || n > limit) throw ConversionException("Invalid PMX count: $n")
        return n
    }

    fun text(): String {
        val bytes = take(count())
        return try {
            String(bytes, encoding)
        } catch (exc: Exception) {
            throw ConversionException("Invalid PMX text encoding", exc)
        }
    }

    fun index(kind: Int): Int {
        return when (sizes[kind]) {
            1 -> if (kind == 0) u8() else i8()
            2 -> if (kind == 0) u16() else i16()
            4 -> if (kind == 0) {
                val v = i32()
                if (v < 0) throw ConversionException("Invalid PMX vertex index")
                v
            } else i32()
            else -> throw ConversionException("Invalid PMX index size")
        }
    }
}

object Pmx {

    /** Read only the four PMX header strings, without parsing model geometry. */
    fun readMetadata(data: ByteArray): PmxMetadata {
        val r = ByteReader(data)
        if (!r.take(4).contentEquals(byteArrayOf(0x50, 0x4D, 0x58, 0x20))) {
            throw ConversionException("Not a PMX file")
        }
        val version = r.f32raw()
        if (!(Math.abs(version - 2.0) < 1e-5 || Math.abs(version - 2.1) < 1e-5)) {
            throw ConversionException("Unsupported PMX version")
        }
        val headerSize = r.u8()
        if (headerSize <= 0) throw ConversionException("Invalid PMX header")
        val header = r.take(headerSize)
        if (header.size < 8 || (header[0].toInt() and 0xFF) > 1) throw ConversionException("Invalid PMX header")
        val encoding = if ((header[0].toInt() and 0xFF) == 0) Charsets.UTF_16LE else Charsets.UTF_8
        fun readString(): String {
            val size = r.i32()
            if (size < 0 || size > 16 * 1024 * 1024) {
                throw ConversionException("PMX 内嵌说明长度异常，未显示完整内容，不能继续。")
            }
            val bytes = r.take(size)
            return String(bytes, encoding)
        }
        return PmxMetadata(readString(), readString(), readString(), readString())
    }

    fun load(data: ByteArray): PmxModel {
        val r = ByteReader(data)
        if (!r.take(4).contentEquals(byteArrayOf(0x50, 0x4D, 0x58, 0x20))) {
            throw ConversionException("Not a PMX file")
        }
        val version = r.f32raw()
        if (!(Math.abs(version - 2.0) < 1e-5 || Math.abs(version - 2.1) < 1e-5)) {
            throw ConversionException("Unsupported PMX version: $version")
        }
        val headerCount = r.u8()
        val header = r.take(headerCount)
        if (header.size < 8) throw ConversionException("Invalid PMX header")
        val encodingFlag = header[0].toInt() and 0xFF
        val additionalUv = header[1].toInt() and 0xFF
        if (encodingFlag !in 0..1 || additionalUv > 4) throw ConversionException("Invalid PMX header")
        r.encoding = if (encodingFlag == 0) Charsets.UTF_16LE else Charsets.UTF_8
        r.sizes = IntArray(6) { header[2 + it].toInt() and 0xFF }
        if (r.sizes.any { it != 1 && it != 2 && it != 4 }) throw ConversionException("Invalid PMX index size")

        val name = r.text()
        r.text()
        r.text()
        r.text()

        val vertexCount = r.count()
        val positions = DoubleArray(vertexCount * 3)
        val normals = DoubleArray(vertexCount * 3)
        val uvs = FloatArray(vertexCount * 2)
        val vertexBones = arrayOfNulls<IntArray>(vertexCount)
        val vertexWeights = arrayOfNulls<FloatArray>(vertexCount)
        val special = sortedSetOf<String>()
        for (i in 0 until vertexCount) {
            val px = r.f32(); val py = r.f32(); val pz = r.f32()
            val nx = r.f32(); val ny = r.f32(); val nz = r.f32()
            val u = r.f32(); val v = r.f32()
            positions[i * 3] = px; positions[i * 3 + 1] = py; positions[i * 3 + 2] = pz
            normals[i * 3] = nx; normals[i * 3 + 1] = ny; normals[i * 3 + 2] = nz
            uvs[i * 2] = u.toFloat(); uvs[i * 2 + 1] = v.toFloat()
            r.pos += 16 * additionalUv
            if (r.pos > data.size) throw ConversionException("Truncated PMX at byte ${r.pos}")
            val mode = r.u8()
            val bones: IntArray
            val weights: FloatArray
            when (mode) {
                0 -> {
                    bones = intArrayOf(r.index(3))
                    weights = floatArrayOf(1f)
                }
                1, 3 -> {
                    val b0 = r.index(3)
                    val b1 = r.index(3)
                    val w = r.f32().toFloat()
                    bones = intArrayOf(b0, b1)
                    weights = floatArrayOf(w, 1f - w)
                    if (mode == 3) {
                        repeat(9) { r.f32() }
                        special.add("SDEF")
                    }
                }
                2, 4 -> {
                    bones = IntArray(4) { r.index(3) }
                    weights = FloatArray(4) { r.f32().toFloat() }
                    if (mode == 4) special.add("QDEF")
                }
                else -> throw ConversionException("Unsupported vertex weight mode: $mode")
            }
            if (weights.any { it < 0f || it > 1.00001f }) throw ConversionException("Invalid vertex weight")
            r.f32() // edge scale
            vertexBones[i] = bones
            vertexWeights[i] = weights
        }

        val indexCount = r.count()
        val indices = IntArray(indexCount) { r.index(0) }
        if (indices.size % 3 != 0 || indices.any { it >= vertexCount }) {
            throw ConversionException("Invalid triangle indices")
        }

        val textureCount = r.count()
        val textures = List(textureCount) { r.text() }

        val materialCount = r.count()
        val materials = ArrayList<PmxMaterial>(materialCount)
        for (mi in 0 until materialCount) {
            val materialName = r.text()
            r.text()
            val diffuse = FloatArray(4) { r.f32().toFloat() }
            repeat(3) { r.f32() }
            r.f32()
            repeat(3) { r.f32() }
            val flags = r.u8()
            repeat(4) { r.f32() }
            r.f32()
            val texture = r.index(1)
            r.index(1)
            r.u8()
            when (val toon = r.u8()) {
                0 -> r.index(1)
                1 -> r.u8()
                else -> throw ConversionException("Invalid toon flag: $toon")
            }
            r.text()
            val count = r.i32()
            if (count < 0 || count > indices.size) throw ConversionException("Invalid material face count")
            if (count % 3 != 0 || texture < -1 || texture >= textures.size) {
                throw ConversionException("Invalid material indices")
            }
            materials.add(PmxMaterial(materialName, diffuse, texture, count, (flags and 1) != 0))
        }
        if (materials.sumOf { it.count } != indices.size) {
            throw ConversionException("Material face counts do not match geometry")
        }

        val boneCount = r.count()
        val bones = ArrayList<PmxBone>(boneCount)
        val ignoredLocalAxes = ArrayList<String>()
        for (bi in 0 until boneCount) {
            val boneName = r.text()
            val english = r.text()
            val bx = r.f32(); val by = r.f32(); val bz = r.f32()
            val parent = r.index(3)
            r.i32()
            val flags = r.u16()
            if (flags and 1 != 0) r.index(3) else { r.f32(); r.f32(); r.f32() }
            if (flags and 0x300 != 0) {
                r.index(3)
                r.f32()
            }
            if (flags and 0x400 != 0) { r.f32(); r.f32(); r.f32() }
            if (flags and 0x800 != 0) {
                // Optional bone-local X/Z axes are not exported. Some PMXs put
                // NaNs here on terminal finger bones; consume without failing.
                val axes = DoubleArray(6) { r.f32raw() }
                if (axes.any { !it.isFinite() }) ignoredLocalAxes.add(boneName)
            }
            if (flags and 0x2000 != 0) r.i32()
            if (flags and 0x20 != 0) {
                r.index(3)
                r.i32()
                r.f32()
                val links = r.count()
                repeat(links) {
                    r.index(3)
                    when (r.u8()) {
                        0 -> {}
                        1 -> repeat(6) { r.f32() }
                        else -> throw ConversionException("Invalid IK limit flag")
                    }
                }
            }
            bones.add(PmxBone(boneName, english, V3(bx, by, bz), parent))
        }

        if (vertexCount == 0 || bones.isEmpty() || indices.isEmpty()) {
            throw ConversionException("Model needs geometry and bones")
        }
        bones.forEach { bone ->
            if (bone.parent < -1 || bone.parent >= bones.size) throw ConversionException("Invalid bone parent")
        }
        for (start in bones.indices) {
            val seen = HashSet<Int>()
            var cursor = start
            while (cursor != -1) {
                if (!seen.add(cursor)) throw ConversionException("Cyclic bone hierarchy")
                cursor = bones[cursor].parent
            }
        }
        for (i in 0 until vertexCount) {
            val boneIds = vertexBones[i]!!
            val weightValues = vertexWeights[i]!!
            for (k in boneIds.indices) {
                if (weightValues[k] > 0 && (boneIds[k] < 0 || boneIds[k] >= bones.size)) {
                    throw ConversionException("Vertex references missing bone")
                }
            }
            if (weightValues.sum() <= 0f) throw ConversionException("Vertex has no usable weights")
        }

        val warnings = mutableListOf(
            "Physics, morphs, IK, append transforms, toon, sphere maps and outlines are not exported.",
        )
        if (ignoredLocalAxes.isNotEmpty()) {
            warnings.add("Ignored non-finite bone-local coordinate axes (not exported): " + ignoredLocalAxes.joinToString(", "))
        }
        for (mode in special) warnings.add("$mode approximated with linear blend skinning.")

        @Suppress("UNCHECKED_CAST")
        return PmxModel(
            name = name,
            positions = positions,
            normals = normals,
            uvs = uvs,
            vertexBones = vertexBones as Array<IntArray>,
            vertexWeights = vertexWeights as Array<FloatArray>,
            indices = indices,
            textures = textures,
            materials = materials,
            bones = bones,
            warnings = warnings,
        )
    }
}