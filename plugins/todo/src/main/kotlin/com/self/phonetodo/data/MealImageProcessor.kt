package com.self.phonetodo.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import com.self.phonetodo.domain.MealEngine
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream

/**
 * Compresses captured camera files or gallery images into lightweight JPEGs
 * (longest edge <= 1280px, quality ~78%, typically 150-250KB) with correct EXIF orientation.
 */
object MealImageProcessor {
    private const val MAX_EDGE = 1280
    private const val DEFAULT_JPEG_QUALITY = 78
    private const val FALLBACK_JPEG_QUALITY = 72
    private const val SOFT_MAX_BYTES = 340 * 1024

    fun compressFile(file: File): Result<ByteArray> = runCatching {
        require(file.isFile && file.length() > 0L) { "未读取到拍摄的照片" }
        val orientation = runCatching {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "无法解析照片格式" }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = MealEngine.computeInSampleSize(bounds.outWidth, bounds.outHeight, MAX_EDGE)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
            ?: error("无法解码拍摄的照片")
        encodeNormalizedBitmap(decoded, orientation)
    }

    fun compressUri(context: Context, uri: Uri): Result<ByteArray> = runCatching {
        val resolver = context.contentResolver
        val orientation = runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        // Bounds-only decoding returns null even on success. Check the stream before decoding.
        val input = resolver.openInputStream(uri) ?: error("无法打开所选图片")
        input.use { stream -> BitmapFactory.decodeStream(stream, null, bounds) }
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "无法解析所选图片" }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = MealEngine.computeInSampleSize(bounds.outWidth, bounds.outHeight, MAX_EDGE)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = resolver.openInputStream(uri)?.use { stream: InputStream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: error("无法解码所选图片")
        encodeNormalizedBitmap(decoded, orientation)
    }

    fun decodeThumbnail(file: File, targetSizePx: Int = 256): Bitmap? = runCatching {
        if (!file.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = MealEngine.computeInSampleSize(bounds.outWidth, bounds.outHeight, targetSizePx)
        }
        BitmapFactory.decodeFile(file.absolutePath, opts)
    }.getOrNull()

    fun decodeFullPreview(file: File, maxEdgePx: Int = 1280): Bitmap? = runCatching {
        if (!file.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = MealEngine.computeInSampleSize(bounds.outWidth, bounds.outHeight, maxEdgePx)
        }
        BitmapFactory.decodeFile(file.absolutePath, opts)
    }.getOrNull()

    private fun encodeNormalizedBitmap(source: Bitmap, orientation: Int): ByteArray {
        val oriented = applyExifOrientation(source, orientation)
        if (oriented !== source) source.recycle()

        val (targetW, targetH) = MealEngine.computeScaledDimensions(oriented.width, oriented.height, MAX_EDGE)
        val finalBitmap = if (targetW != oriented.width || targetH != oriented.height) {
            Bitmap.createScaledBitmap(oriented, targetW, targetH, true).also {
                if (it !== oriented) oriented.recycle()
            }
        } else {
            oriented
        }

        return try {
            val out = ByteArrayOutputStream()
            finalBitmap.compress(Bitmap.CompressFormat.JPEG, DEFAULT_JPEG_QUALITY, out)
            val primary = out.toByteArray()
            if (primary.size <= SOFT_MAX_BYTES) {
                primary
            } else {
                val smaller = ByteArrayOutputStream()
                finalBitmap.compress(Bitmap.CompressFormat.JPEG, FALLBACK_JPEG_QUALITY, smaller)
                smaller.toByteArray()
            }
        } finally {
            finalBitmap.recycle()
        }
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return runCatching {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }.getOrDefault(bitmap)
    }
}
