/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.appicon

import java.io.File
import java.io.RandomAccessFile
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.Locale

private data class IconImage(val extension: String, val width: Int, val height: Int)

internal fun writeCustomIcon(image: File, resource: (String) -> File): String {
    require(image.isFile && image.canRead()) { "Select a readable PNG, JPEG, or WebP image" }
    val size = RandomAccessFile(image, "r").use { it.iconSize() }
    require(size.width > 0 && size.height > 0) { "The icon image has invalid dimensions" }
    // Match the intrinsic size of a stock 108dp layer so large photos are sampled at icon resolution.
    val density = (maxOf(size.width, size.height) * 160L / 108).coerceIn(160, 65533)
    val bitmap = resource("res/drawable-${density}dpi/piko_custom_icon_image.${size.extension}")
    bitmap.parentFile.mkdirs()
    val digest = MessageDigest.getInstance("SHA-256")
    DigestInputStream(image.inputStream(), digest).use { input -> bitmap.outputStream().use { input.copyTo(it) } }

    // Adaptive icon layers are 108dp around a 72dp viewport. Center-crop without stretching the artwork.
    val shortSide = minOf(size.width, size.height).toDouble()
    fun inset(side: Int) = String.format(Locale.ROOT, "%.7f%%", (0.5 - side / (3 * shortSide)) * 100)
    val x = inset(size.width)
    val y = inset(size.height)
    // Extend the top-center edge color into transparent corners without duplicating a transparent logo.
    val edgeX = -50 * (size.width.coerceAtMost(512) - 1)
    val edgeBottom = -100 * (size.height.coerceAtMost(512) - 1)
    val icon = resource("res/mipmap-anydpi-v26/piko_custom_app_icon.xml")
    icon.parentFile.mkdirs()
    icon.writeText("""
        <adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
            <background>
                <inset android:drawable="@drawable/piko_custom_icon_image"
                    android:insetLeft="$edgeX%" android:insetRight="$edgeX%" android:insetBottom="$edgeBottom%" />
            </background>
            <foreground>
                <inset android:drawable="@drawable/piko_custom_icon_image"
                    android:insetLeft="$x" android:insetRight="$x" android:insetTop="$y" android:insetBottom="$y" />
            </foreground>
        </adaptive-icon>
    """.trimIndent())
    return digest.digest().joinToString("") { "%02x".format(it) }
}

// Read image headers without decoding an entire photo on the Manager or depending on desktop graphics APIs.
private fun RandomAccessFile.iconSize(): IconImage {
    val signature = readInt()
    seek(0)
    var width = 0
    var height = 0
    var rotated = false
    val extension = when {
        signature == 0x89504e47.toInt() && readLong() == 0x89504e470d0a1a0aUL.toLong() -> {
            while (filePointer + 12 <= length()) {
                val size = readInt().toLong() and 0xffffffffL
                val type = readInt()
                val start = filePointer
                require(start + size + 4 <= length())
                when (type) {
                    0x49484452 -> { width = readInt(); height = readInt() } // IHDR
                    0x65584966 -> rotated = swapsExifAxes(start, size) // eXIf
                    0x49454e44 -> break // IEND
                }
                seek(start + size + 4)
            }
            "png"
        }
        signature ushr 16 == 0xffd8 -> {
            seek(2)
            while (readUnsignedByte() == 0xff) {
                var marker = readUnsignedByte()
                while (marker == 0xff) marker = readUnsignedByte()
                if (marker == 0xda || marker == 0xd9) break
                if (marker == 0x01 || marker in 0xd0..0xd7) continue
                val size = readUnsignedShort() - 2
                val start = filePointer
                require(size >= 0 && start + size <= length())
                if (marker in 0xc0..0xcf && marker !in setOf(0xc4, 0xc8, 0xcc)) {
                    readUnsignedByte()
                    height = readUnsignedShort()
                    width = readUnsignedShort()
                } else if (marker == 0xe1 && size >= 6 && readInt() == 0x45786966 && readUnsignedShort() == 0) {
                    rotated = swapsExifAxes(filePointer, size - 6L)
                }
                seek(start + size)
            }
            "jpg"
        }
        signature == 0x52494646 -> {
            seek(8)
            require(readInt() == 0x57454250) { "Expected a WebP image" }
            while (filePointer + 8 <= length()) {
                val type = readInt()
                val size = Integer.reverseBytes(readInt()).toLong() and 0xffffffffL
                val start = filePointer
                require(start + size <= length())
                when (type) {
                    0x56503858 -> { // VP8X canvas (also used by animated WebP)
                        seek(start + 4)
                        width = readLittle24() + 1
                        height = readLittle24() + 1
                    }
                    0x56503820 -> if (width == 0) {
                        seek(start + 6)
                        width = readLittle16() and 0x3fff
                        height = readLittle16() and 0x3fff
                    }
                    0x5650384c -> if (width == 0) {
                        require(readUnsignedByte() == 0x2f)
                        val dimensions = Integer.reverseBytes(readInt())
                        width = (dimensions and 0x3fff) + 1
                        height = ((dimensions ushr 14) and 0x3fff) + 1
                    }
                    0x45584946 -> rotated = swapsExifAxes(start, size) // EXIF
                }
                seek(start + size + (size and 1))
            }
            "webp"
        }
        else -> error("The custom app icon must be a PNG, JPEG, or WebP image")
    }
    return if (rotated) IconImage(extension, height, width) else IconImage(extension, width, height)
}

private fun RandomAccessFile.readLittle16() = readUnsignedByte() or (readUnsignedByte() shl 8)

private fun RandomAccessFile.readLittle24() = readLittle16() or (readUnsignedByte() shl 16)

private fun RandomAccessFile.swapsExifAxes(start: Long, size: Long): Boolean {
    if (size < 8) return false
    seek(start)
    // WebP writers can include the JPEG Exif prefix.
    val tiff = if (size >= 14 && readInt() == 0x45786966 && readUnsignedShort() == 0) start + 6 else start
    seek(tiff)
    val littleEndian = when (readUnsignedShort()) {
        0x4949 -> true
        0x4d4d -> false
        else -> return false
    }
    fun short() = if (littleEndian) readLittle16() else readUnsignedShort()
    if (short() != 42) return false
    val offset = if (littleEndian) Integer.reverseBytes(readInt()) else readInt()
    if (offset < 8 || tiff + offset + 2 > start + size) return false
    seek(tiff + offset)
    repeat(short()) {
        val entry = filePointer
        if (entry + 12 > start + size) return false
        if (short() == 0x0112 && short() == 3) {
            seek(entry + 8)
            return short() in 5..8
        }
        seek(entry + 12)
    }
    return false
}
