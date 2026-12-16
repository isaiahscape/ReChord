package com.music.bitchord.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

data class NormalizedJpeg(
    val bytes: ByteArray,
    val width: Int,
    val height: Int,
)

/**
 * OOM-safe JPEG normalization for a cover picked from the device.
 */
object ArtworkSearchRepository {

    private const val MAX_COVER_SIDE = 1200
    private const val JPEG_QUALITY = 90

    suspend fun decodeAndNormalizeJpeg(context: Context, uri: Uri): NormalizedJpeg? = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            val probeStream = resolver.openInputStream(uri) ?: return@runCatching null
            probeStream.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            val opts = BitmapFactory.Options().apply {
                inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, MAX_COVER_SIDE)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decodeStream = resolver.openInputStream(uri) ?: return@runCatching null
            val decoded = decodeStream.use { BitmapFactory.decodeStream(it, null, opts) }
                ?: return@runCatching null
            bitmapToNormalizedJpeg(decoded)
        }.getOrNull()
    }

    private fun bitmapToNormalizedJpeg(source: Bitmap): NormalizedJpeg? {
        val w = source.width
        val h = source.height
        if (w <= 0 || h <= 0) {
            source.recycle()
            return null
        }
        val longest = max(w, h)
        val scaled = if (longest > MAX_COVER_SIDE) {
            val scale = MAX_COVER_SIDE.toFloat() / longest.toFloat()
            val nw = (w * scale).roundToInt().coerceAtLeast(1)
            val nh = (h * scale).roundToInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(source, nw, nh, true).also {
                if (it !== source) source.recycle()
            }
        } else {
            source
        }
        return try {
            val out = ByteArrayOutputStream()
            if (!scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) return null
            NormalizedJpeg(bytes = out.toByteArray(), width = scaled.width, height = scaled.height)
        } finally {
            scaled.recycle()
        }
    }

    internal fun computeInSampleSize(width: Int, height: Int, maxSide: Int): Int {
        var sample = 1
        val longest = max(width, height)
        while (longest / (sample * 2) >= maxSide) {
            sample *= 2
        }
        return sample
    }
}
