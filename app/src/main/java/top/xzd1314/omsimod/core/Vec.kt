// SPDX-License-Identifier: AGPL-3.0-only
// Port of omsipmxtool core logic (AGPL-3.0-only / GPL-3.0-or-later for the PMX reader).
package top.xzd1314.omsimod.core

/** Same failure surface as the desktop converter's ConversionError. */
class ConversionException(message: String, cause: Throwable? = null) : Exception(message, cause)

data class V3(val x: Double, val y: Double, val z: Double) {
    operator fun plus(o: V3) = V3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: V3) = V3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Double) = V3(x * s, y * s, z * s)
    fun dot(o: V3) = x * o.x + y * o.y + z * o.z
    fun cross(o: V3) = V3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    fun length() = kotlin.math.sqrt(x * x + y * y + z * z)
    fun unit(): V3 {
        val d = length()
        if (d < 1e-8) throw ConversionException("Coincident joints / zero direction")
        return V3(x / d, y / d, z / d)
    }
}

fun V3.distanceTo(o: V3) = this.minus(o).length()

fun rotateVector(v: V3, source: V3, target: V3): V3 {
    val a = source.unit()
    val b = target.unit()
    val c = a.dot(b).coerceIn(-1.0, 1.0)
    val axis = a.cross(b)
    val s = axis.length()
    if (s < 1e-8) {
        if (c < 0) throw ConversionException("Arm points backwards; correct the rest pose before conversion")
        return v
    }
    val k = V3(axis.x / s, axis.y / s, axis.z / s)
    val kv = k.cross(v)
    return V3(
        v.x * c + kv.x * s + k.x * k.dot(v) * (1 - c),
        v.y * c + kv.y * s + k.y * k.dot(v) * (1 - c),
        v.z * c + kv.z * s + k.z * k.dot(v) * (1 - c),
    )
}