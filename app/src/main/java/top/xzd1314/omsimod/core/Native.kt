// SPDX-License-Identifier: AGPL-3.0-only
package top.xzd1314.omsimod.core

/**
 * JNI 保护层：格式模板、driver.hum 文本与签名指纹只存在于 libshield.so，
 * Kotlin 侧仅负责调用；方法由 JNI_OnLoad 动态注册，so 里没有 Java_ 前缀符号。
 */
object Native {

    val available: Boolean = runCatching { System.loadLibrary("shield") }.isSuccess

    external fun dec(id: Int): String

    /** 安全取串：native 不可用时返回空串而不是抛 UnsatisfiedLinkError。 */
    fun name(id: Int): String = if (available) runCatching { dec(id) }.getOrDefault("") else ""

    external fun cert(): String

    /** 解 BC1/2/3/4/5/7 压缩块，返回 ARGB 像素；失败返回 null。 */
    external fun decodeBc(data: ByteArray, offset: Int, width: Int, height: Int, format: Int): IntArray?

    /** 校验当前签名证书指纹；不匹配时 native 侧模板返回空串，产出即为坏包。 */
    external fun verify(sig: String): Boolean

    external fun driverHum(width: Double, height: Double, seat: Double, links: DoubleArray): String

    external fun modelChunk(
        fileName: String,
        texture: String,
        alpha: Int,
        boneNames: Array<String>,
        boneIds: IntArray,
    ): String
}
