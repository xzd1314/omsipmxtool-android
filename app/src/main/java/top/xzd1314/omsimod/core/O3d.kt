// SPDX-License-Identifier: AGPL-3.0-only
// Android port of the O3D v1 writer in export.py.
package top.xzd1314.omsimod.core

import java.io.ByteArrayOutputStream

/** One O3D mesh chunk ready to be written as body_XXXX.o3d. */
class O3dMesh(
    val positions: DoubleArray,
    val normals: DoubleArray,
    val uvs: FloatArray,
    val triangles: IntArray,
    val slots: Array<IntArray>,
    val weights: Array<FloatArray>,
    val diffuse: FloatArray,
    val texture: String,
) {
    val vertexCount: Int get() = positions.size / 3
    val triangleCount: Int get() = triangles.size / 3
}

object O3d {

    private fun ByteArrayOutputStream.u8(value: Int) = write(value and 0xFF)

    private fun ByteArrayOutputStream.u16(value: Int) {
        if (value < 0 || value > 0xFFFF) throw ConversionException("O3D 数据超过 65535 项上限")
        write(value and 0xFF)
        write((value ushr 8) and 0xFF)
    }

    private fun ByteArrayOutputStream.f32(value: Double) {
        val bits = java.lang.Float.floatToIntBits(value.toFloat())
        write(bits and 0xFF)
        write((bits ushr 8) and 0xFF)
        write((bits ushr 16) and 0xFF)
        write((bits ushr 24) and 0xFF)
    }

    private fun ByteArrayOutputStream.name(value: String) {
        val bytes = value.toByteArray(Charsets.US_ASCII)
        if (bytes.size > 255) throw ConversionException("O3D name too long")
        write(bytes.size)
        write(bytes)
    }

    fun encode(mesh: O3dMesh): ByteArray {
        val out = ByteArrayOutputStream(4096)
        out.u8(0x84); out.u8(0x19); out.u8(0x01)
        out.u8(0x17); out.u16(mesh.vertexCount)
        for (i in 0 until mesh.vertexCount) {
            out.f32(mesh.positions[i * 3]); out.f32(mesh.positions[i * 3 + 1]); out.f32(mesh.positions[i * 3 + 2])
            out.f32(mesh.normals[i * 3]); out.f32(mesh.normals[i * 3 + 1]); out.f32(mesh.normals[i * 3 + 2])
            out.f32(mesh.uvs[i * 2].toDouble()); out.f32(mesh.uvs[i * 2 + 1].toDouble())
        }
        out.u8(0x49); out.u16(mesh.triangleCount)
        for (t in 0 until mesh.triangleCount) {
            out.u16(mesh.triangles[t * 3]); out.u16(mesh.triangles[t * 3 + 1])
            out.u16(mesh.triangles[t * 3 + 2]); out.u16(0)
        }
        out.u8(0x26); out.u16(1)
        out.f32(mesh.diffuse[0].toDouble()); out.f32(mesh.diffuse[1].toDouble())
        out.f32(mesh.diffuse[2].toDouble()); out.f32(mesh.diffuse[3].toDouble())
        out.f32(0.0)
        out.f32(0.0)
        out.f32(0.0)
        out.f32(0.0)
        out.f32(0.0)
        out.f32(0.0)
        out.f32(1.0)
        out.name(mesh.texture)
        out.u8(0x79)
        for (i in 0 until 16) out.f32(if (i % 5 == 0) 1.0 else 0.0)
        out.u8(0x54); out.u16(Rig.SLOTS.size)
        for (slot in Rig.SLOTS.indices) {
            val entries = ArrayList<Int>()
            for (i in 0 until mesh.vertexCount) {
                var weight = 0.0
                val keys = mesh.slots[i]
                val values = mesh.weights[i]
                for (k in keys.indices) if (keys[k] == slot) weight += values[k]
                if (weight > 0.0) entries.add(i)
            }
            out.name(Rig.SLOTS[slot])
            out.u16(entries.size)
            for (i in entries) {
                var weight = 0.0
                val keys = mesh.slots[i]
                val values = mesh.weights[i]
                for (k in keys.indices) if (keys[k] == slot) weight += values[k]
                out.u16(i)
                out.f32(weight)
            }
        }
        return out.toByteArray()
    }
}