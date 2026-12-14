// SPDX-License-Identifier: AGPL-3.0-only
package top.xzd1314.omsimod.core

/**
 * 轻量字符串保护：常量以异或后的整数数组存放，运行时才拼回文本。
 * jadx 静态查看时看不到明文；配合 R8 改名后，字符串检索基本失效。
 * 真正敏感的逻辑（完整性自检、格式模板）后续迁到 native。
 */
object Obf {

    private const val SEED = 0x2D5B

    fun dec(vararg codes: Int): String {
        val chars = CharArray(codes.size)
        for (i in codes.indices) {
            chars[i] = ((codes[i] xor SEED) and 0xFFFF).toChar()
        }
        return String(chars)
    }
}
