// SPDX-License-Identifier: AGPL-3.0-only
package top.xzd1314.omsimod.core

/**
 * JNI 保护层：敏感常量、driver.hum 模板和签名指纹都放在 libshield.so 里，
 * Java/Kotlin 层只负责调用，反编译 APK 看不到格式细节。
 */
object Native {

    val available: Boolean = runCatching { System.loadLibrary("shield") }.isSuccess

    external fun dec(id: Int): String

    external fun cert(): String

    external fun driverHum(width: Double, height: Double, seat: Double, links: DoubleArray): String

    external fun modelChunk(
        fileName: String,
        texture: String,
        alpha: Int,
        boneNames: Array<String>,
        boneIds: IntArray,
    ): String

    external fun tag(): Int

    fun literal(id: Int, fallback: String): String =
        if (available) runCatching { dec(id) }.getOrDefault(fallback) else fallback
}
