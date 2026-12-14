// SPDX-License-Identifier: AGPL-3.0-only
// Android port of the texture baking in export.py. Pillow is replaced by
// BitmapFactory plus small TGA/DDS decoders, because MMD packs still ship those.
package top.xzd1314.omsimod.core

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.FileOutputStream

object TextureBaker {

    private val supported = setOf("png", "jpg", "jpeg", "bmp", "tga", "dds", "webp")

    fun isSupported(extension: String) = extension.lowercase() in supported

    /** Bake one material texture and return the O3D alpha mode (0/1/2). */
    fun bake(source: File?, diffuse: FloatArray, destination: File): Int {
        val image: Bitmap = if (source == null) {
            Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).apply { setPixel(0, 0, 0xFFFFFFFF.toInt()) }
        } else {
            decode(source)
        }
        val baked = tint(image, diffuse)
        if (baked !== image) image.recycle()
        val mode = alphaMode(baked)
        FileOutputStream(destination).use { stream ->
            if (!baked.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                throw ConversionException("无法写入贴图：${destination.name}")
            }
        }
        baked.recycle()
        return mode
    }

    private fun decode(file: File): Bitmap {
        val extension = file.extension.lowercase()
        return when (extension) {
            "png", "jpg", "jpeg", "bmp", "webp" -> BitmapFactory.decodeFile(file.absolutePath)
                ?: throw ConversionException("无法读取贴图：${file.name}")
            "tga" -> TgaDecoder.decode(file.readBytes())
            "dds" -> DdsDecoder.decode(file.readBytes())
            else -> throw ConversionException("Unsupported texture extension: ${file.name}")
        }
    }

    private fun tint(source: Bitmap, diffuse: FloatArray): Bitmap {
        val width = source.width
        val height = source.height
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)
        val r = diffuse[0].coerceIn(0f, 1f)
        val g = diffuse[1].coerceIn(0f, 1f)
        val b = diffuse[2].coerceIn(0f, 1f)
        val a = diffuse[3].coerceIn(0f, 1f)
        if (r == 1f && g == 1f && b == 1f && a == 1f && source.config == Bitmap.Config.ARGB_8888) return source
        for (i in pixels.indices) {
            val pixel = pixels[i]
            val alpha = ((pixel ushr 24) and 0xFF) * a
            val red = ((pixel ushr 16) and 0xFF) * r
            val green = ((pixel ushr 8) and 0xFF) * g
            val blue = (pixel and 0xFF) * b
            pixels[i] = (Math.round(alpha).coerceIn(0, 255) shl 24) or
                (Math.round(red).coerceIn(0, 255) shl 16) or
                (Math.round(green).coerceIn(0, 255) shl 8) or
                Math.round(blue).coerceIn(0, 255)
        }
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        result.setPixels(pixels, 0, width, 0, 0, width, height)
        return result
    }

    private fun alphaMode(bitmap: Bitmap): Int {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        var partial = false
        var transparent = false
        for (pixel in pixels) {
            val alpha = (pixel ushr 24) and 0xFF
            if (alpha in 1..254) {
                partial = true
                break
            }
            if (alpha == 0) transparent = true
        }
        return when {
            partial -> 2
            transparent -> 1
            else -> 0
        }
    }

    /** Minimal truecolor/greyscale TGA reader (uncompressed and RLE). */
    private object TgaDecoder {
        fun decode(data: ByteArray): Bitmap {
            if (data.size < 18) throw ConversionException("TGA 文件不完整")
            val idLength = data[0].toInt() and 0xFF
            val colorMapType = data[1].toInt() and 0xFF
            val imageType = data[2].toInt() and 0xFF
            if (colorMapType != 0 && imageType != 1 && imageType != 9) {
                throw ConversionException("不支持该调色板 TGA")
            }
            val width = littleShort(data, 12)
            val height = littleShort(data, 14)
            val bits = data[16].toInt() and 0xFF
            val descriptor = data[17].toInt() and 0xFF
            if (width <= 0 || height <= 0) throw ConversionException("TGA 尺寸无效")
            val topDown = descriptor and 0x20 != 0
            val base = 18 + idLength
            val pixels = IntArray(width * height)
            val bytesPerPixel = bits / 8
            if ((imageType == 1 || imageType == 9) && colorMapType == 1) {
                return decodeIndexed(data, width, height, bits, base, topDown)
            }
            if (imageType == 2 || imageType == 3) {
                if (imageType == 3 && bits != 8) throw ConversionException("不支持该灰度 TGA 位深")
                if (imageType == 2 && bits != 16 && bits != 24 && bits != 32) {
                    throw ConversionException("不支持该 TGA 位深")
                }
                var cursor = base
                for (index in pixels.indices) {
                    if (cursor + bytesPerPixel > data.size) throw ConversionException("TGA 数据被截断")
                    pixels[index] = when (bytesPerPixel) {
                        1 -> grayValue(data[cursor].toInt() and 0xFF)
                        2 -> rgb555(littleShort(data, cursor))
                        3 -> 0xFF000000.toInt() or
                            ((data[cursor + 2].toInt() and 0xFF) shl 16) or
                            ((data[cursor + 1].toInt() and 0xFF) shl 8) or
                            (data[cursor].toInt() and 0xFF)
                        else -> ((data[cursor + 3].toInt() and 0xFF) shl 24) or
                            ((data[cursor + 2].toInt() and 0xFF) shl 16) or
                            ((data[cursor + 1].toInt() and 0xFF) shl 8) or
                            (data[cursor].toInt() and 0xFF)
                    }
                    cursor += bytesPerPixel
                }
            } else if (imageType == 10 || imageType == 11) {
                var cursor = base
                var index = 0
                while (index < pixels.size) {
                    if (cursor >= data.size) throw ConversionException("TGA 数据被截断")
                    val packet = data[cursor].toInt() and 0xFF
                    cursor++
                    val count = (packet and 0x7F) + 1
                    if (packet and 0x80 != 0) {
                        if (cursor + bytesPerPixel > data.size) throw ConversionException("TGA 数据被截断")
                        val pixel = readPixel(data, cursor, bytesPerPixel)
                        cursor += bytesPerPixel
                        repeat(count) {
                            if (index < pixels.size) pixels[index++] = pixel
                        }
                    } else {
                        repeat(count) {
                            if (index < pixels.size) {
                                pixels[index++] = readPixel(data, cursor, bytesPerPixel)
                                cursor += bytesPerPixel
                            }
                        }
                    }
                }
            } else {
                throw ConversionException("不支持的 TGA 图像类型：$imageType")
            }
            if (!topDown) flipVertically(pixels, width, height)
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
            return bitmap
        }

        private fun readPixel(data: ByteArray, offset: Int, bytes: Int): Int = when (bytes) {
            1 -> grayValue(data[offset].toInt() and 0xFF)
            3 -> 0xFF000000.toInt() or
                ((data[offset + 2].toInt() and 0xFF) shl 16) or
                ((data[offset + 1].toInt() and 0xFF) shl 8) or
                (data[offset].toInt() and 0xFF)
            else -> ((data[offset + 3].toInt() and 0xFF) shl 24) or
                ((data[offset + 2].toInt() and 0xFF) shl 16) or
                ((data[offset + 1].toInt() and 0xFF) shl 8) or
                (data[offset].toInt() and 0xFF)
        }

        private fun rgb555(value: Int): Int {
            val r = (value ushr 10) and 0x1F
            val g = (value ushr 5) and 0x1F
            val b = value and 0x1F
            return 0xFF000000.toInt() or
                (((r shl 3) or (r ushr 2)) shl 16) or
                (((g shl 3) or (g ushr 2)) shl 8) or
                ((b shl 3) or (b ushr 2))
        }

        /** 索引色 TGA（类型 1/9），调色板项支持 15/16/24/32 位。 */
        private fun decodeIndexed(
            data: ByteArray,
            width: Int,
            height: Int,
            bits: Int,
            base: Int,
            topDown: Boolean,
        ): Bitmap {
            val first = littleShort(data, 3)
            val length = littleShort(data, 5)
            val entryBits = data[7].toInt() and 0xFF
            val entryBytes = (entryBits + 7) / 8
            if (entryBytes !in 2..4 || length <= 0) throw ConversionException("TGA 调色板无效")
            val palette = IntArray(length)
            var cursor = base
            for (i in 0 until length) {
                if (cursor + entryBytes > data.size) throw ConversionException("TGA 调色板被截断")
                palette[i] = when (entryBytes) {
                    2 -> rgb555(littleShort(data, cursor))
                    3 -> 0xFF000000.toInt() or
                        ((data[cursor + 2].toInt() and 0xFF) shl 16) or
                        ((data[cursor + 1].toInt() and 0xFF) shl 8) or
                        (data[cursor].toInt() and 0xFF)
                    else -> ((data[cursor + 3].toInt() and 0xFF) shl 24) or
                        ((data[cursor + 2].toInt() and 0xFF) shl 16) or
                        ((data[cursor + 1].toInt() and 0xFF) shl 8) or
                        (data[cursor].toInt() and 0xFF)
                }
                cursor += entryBytes
            }
            val pixels = IntArray(width * height)
            val indexBytes = bits / 8
            if (indexBytes != 1 && indexBytes != 2) throw ConversionException("不支持的索引位深：$bits")
            fun colorAt(offset: Int): Int {
                val index = if (indexBytes == 1) data[offset].toInt() and 0xFF else littleShort(data, offset)
                val slot = index - first
                if (slot < 0 || slot >= palette.size) return 0
                return palette[slot]
            }
            var at = cursor
            var index = 0
            val imageType = data[2].toInt() and 0xFF
            if (imageType == 9) {
                while (index < pixels.size) {
                    if (at >= data.size) throw ConversionException("TGA 数据被截断")
                    val packet = data[at].toInt() and 0xFF
                    at++
                    val count = (packet and 0x7F) + 1
                    if (packet and 0x80 != 0) {
                        val color = colorAt(at)
                        at += indexBytes
                        repeat(count) { if (index < pixels.size) pixels[index++] = color }
                    } else {
                        repeat(count) {
                            if (index < pixels.size) {
                                pixels[index++] = colorAt(at)
                                at += indexBytes
                            }
                        }
                    }
                }
            } else {
                for (i in pixels.indices) {
                    if (at + indexBytes > data.size) throw ConversionException("TGA 数据被截断")
                    pixels[i] = colorAt(at)
                    at += indexBytes
                }
            }
            if (!topDown) flipVertically(pixels, width, height)
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
            return bitmap
        }

        private fun grayValue(value: Int) =
            0xFF000000.toInt() or (value shl 16) or (value shl 8) or value

        private fun littleShort(data: ByteArray, offset: Int) =
            (data[offset].toInt() and 0xFF) or ((data[offset + 1].toInt() and 0xFF) shl 8)

        private fun flipVertically(pixels: IntArray, width: Int, height: Int) {
            val row = IntArray(width)
            for (y in 0 until height / 2) {
                val top = y * width
                val bottom = (height - 1 - y) * width
                System.arraycopy(pixels, top, row, 0, width)
                System.arraycopy(pixels, bottom, pixels, top, width)
                System.arraycopy(row, 0, pixels, bottom, width)
            }
        }
    }

    /** DXT1/DXT3/DXT5 block decoder, enough for MMD textures saved as DDS. */
    private object DdsDecoder {
        fun decode(data: ByteArray): Bitmap {
            if (data.size < 128 || String(data, 0, 4, Charsets.US_ASCII) != "DDS ") {
                throw ConversionException("不是有效的 DDS 文件")
            }
            val height = intAt(data, 12)
            val width = intAt(data, 16)
            var fourCC = String(data, 84, 4, Charsets.US_ASCII)
            var payload = 128
            if (fourCC == "DX10") {
                val dxgi = intAt(data, 128)
                fourCC = when (dxgi) {
                    71, 72 -> "DXT1"
                    74 -> "DXT3"
                    77, 78 -> "DXT5"
                    80 -> "BC4"
                    83 -> "BC5"
                    98 -> "BC7"
                    else -> throw ConversionException("不支持的 DDS DXGI 格式：$dxgi")
                }
                payload = 148
            }
            if (width <= 0 || height <= 0) throw ConversionException("DDS 尺寸无效")
            val nativeFormat = when (fourCC) {
                "DXT1" -> 1
                "DXT3" -> 2
                "DXT5" -> 3
                "BC4", "ATI1" -> 4
                "BC5", "ATI2" -> 5
                "BC7" -> 6
                else -> 0
            }
            if (nativeFormat != 0 && Native.available) {
                val pixels = runCatching {
                    Native.decodeBc(data, payload, width, height, nativeFormat)
                }.getOrNull()
                if (pixels != null && pixels.size == width * height) {
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
                    return bitmap
                }
            }
            val blocksWide = (width + 3) / 4
            val blocksHigh = (height + 3) / 4
            val pixels = IntArray(width * height)
            var offset = payload
            for (by in 0 until blocksHigh) {
                for (bx in 0 until blocksWide) {
                    when (fourCC) {
                        "DXT1" -> {
                            offset = decodeColorBlock(
                                data, offset, pixels, width, height, bx, by, fourColor = false,
                            )
                        }
                        "DXT3" -> {
                            val alpha = LongArray(16)
                            for (i in 0 until 16) {
                                val byte = data[offset + i / 2].toInt() and 0xFF
                                alpha[i] = (if (i % 2 == 0) byte and 0x0F else byte ushr 4) * 17L
                            }
                            offset += 8
                            offset = decodeColorBlock(
                                data, offset, pixels, width, height, bx, by, fourColor = true,
                            ) { alpha[it].toInt() shl 24 }
                        }
                        "DXT5" -> {
                            val alpha = LongArray(16)
                            val a0 = data[offset].toInt() and 0xFF
                            val a1 = data[offset + 1].toInt() and 0xFF
                            val bits = LongArray(6) { (data[offset + 2 + it].toInt() and 0xFF).toLong() }
                            var bitPos = 0
                            for (i in 0 until 16) {
                                val code = ((bits[bitPos / 8] shr (bitPos % 8)) and 0x7).toInt()
                                bitPos += 3
                                alpha[i] = when {
                                    code == 0 -> a0.toLong()
                                    code == 1 -> a1.toLong()
                                    a0 > a1 -> ((7 - code) * a0 + (code - 1) * a1) / 7L
                                    code == 6 -> 0L
                                    code == 7 -> 255L
                                    else -> ((5 - code) * a0 + code * a1) / 5L
                                }
                            }
                            offset += 8
                            offset = decodeColorBlock(
                                data, offset, pixels, width, height, bx, by, fourColor = true,
                            ) { alpha[it].toInt() shl 24 }
                        }
                        else -> throw ConversionException("不支持的 DDS 压缩格式：$fourCC")
                    }
                }
            }
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
            return bitmap
        }

        private fun decodeColorBlock(
            data: ByteArray,
            start: Int,
            pixels: IntArray,
            width: Int,
            height: Int,
            blockX: Int,
            blockY: Int,
            fourColor: Boolean,
            alphaFor: (Int) -> Int = { 0xFF shl 24 },
        ): Int {
            val c0 = intAt(data, start) and 0xFFFF
            val c1 = intAt(data, start + 2) and 0xFFFF
            val palette = IntArray(4)
            palette[0] = colorFrom565(c0)
            palette[1] = colorFrom565(c1)
            if (fourColor || c0 > c1) {
                palette[2] = blend(palette[0], palette[1], 2, 1, 3)
                palette[3] = blend(palette[0], palette[1], 1, 2, 3)
            } else {
                palette[2] = blend(palette[0], palette[1], 1, 1, 2)
                palette[3] = 0
            }
            val bits = intAt(data, start + 4)
            for (i in 0 until 16) {
                val code = (bits ushr (2 * i)) and 0x3
                val x = blockX * 4 + (i % 4)
                val y = blockY * 4 + (i / 4)
                if (x >= width || y >= height) continue
                val color = palette[code]
                pixels[y * width + x] = if (code == 3 && c0 <= c1) 0 else (color and 0x00FFFFFF) or alphaFor(i)
            }
            return start + 8
        }

        private fun colorFrom565(value: Int): Int {
            val r = (value ushr 11) and 0x1F
            val g = (value ushr 5) and 0x3F
            val b = value and 0x1F
            return (((r shl 3) or (r ushr 2)) shl 16) or
                (((g shl 2) or (g ushr 4)) shl 8) or
                ((b shl 3) or (b ushr 2))
        }

        private fun blend(first: Int, second: Int, w1: Int, w2: Int, total: Int): Int {
            val r = (((first ushr 16) and 0xFF) * w1 + ((second ushr 16) and 0xFF) * w2) / total
            val g = (((first ushr 8) and 0xFF) * w1 + ((second ushr 8) and 0xFF) * w2) / total
            val b = ((first and 0xFF) * w1 + (second and 0xFF) * w2) / total
            return (r shl 16) or (g shl 8) or b
        }

        private fun intAt(data: ByteArray, offset: Int): Int =
            (data[offset].toInt() and 0xFF) or
                ((data[offset + 1].toInt() and 0xFF) shl 8) or
                ((data[offset + 2].toInt() and 0xFF) shl 16) or
                ((data[offset + 3].toInt() and 0xFF) shl 24)
    }
}