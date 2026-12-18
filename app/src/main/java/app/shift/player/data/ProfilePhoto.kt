package app.shift.player.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The listener's own picture, shown on the top bar's profile button and in the
 * profile sheet. Chosen with the system Photo Picker, so no storage permission:
 * the picked image is read once, squared, shrunk and kept as
 * `files/profile/photo.jpg`. Nothing leaves the device.
 *
 * A failed read or write keeps the photo that was there before.
 */
object ProfilePhoto {

    /** The side of the stored square, in pixels: twice the largest place it is drawn. */
    internal const val SIDE = 512

    /** The longest side decoded before cropping, so a 50 MP photo never lands in memory whole. */
    internal const val MAX_DECODE = 1024

    private const val DIR = "profile"
    private const val NAME = "photo.jpg"

    private val _photo = MutableStateFlow<File?>(null)

    /** The stored photo, or null for none. Read [version] alongside to key an image cache. */
    val photo: StateFlow<File?> = _photo.asStateFlow()

    private val _version = MutableStateFlow(0)

    /** Changes each time the photo does, so a cached image of the old one is never shown. */
    val version: StateFlow<Int> = _version.asStateFlow()

    private val lock = Mutex()

    @Volatile
    private var loaded = false

    /** Looks for a stored photo once per process. Cheap: one file check off the main thread. */
    suspend fun ensureLoaded(context: Context) {
        if (loaded) return
        lock.withLock {
            if (loaded) return
            val file = withContext(Dispatchers.IO) { file(context).takeIf { it.isFile && it.length() > 0 } }
            _photo.value = file
            loaded = true
        }
    }

    /**
     * Makes the picture at [uri] the profile photo. True when it was stored;
     * false leaves the old photo, if any, exactly as it was.
     */
    suspend fun set(context: Context, uri: Uri): Boolean = lock.withLock {
        // Not cancelled with the page that asked: once the file is replaced the
        // state has to say so, or the old picture stays on screen.
        val stored = withContext(NonCancellable + Dispatchers.IO) {
            runCatching { store(context, uri) }.getOrDefault(false)
        }
        if (stored) {
            _photo.value = file(context)
            _version.value += 1
            loaded = true
        }
        stored
    }

    /** Takes the photo away. */
    suspend fun remove(context: Context) = lock.withLock {
        withContext(NonCancellable + Dispatchers.IO) { runCatching { file(context).delete() } }
        _photo.value = null
        _version.value += 1
        loaded = true
    }

    private fun file(context: Context) = File(File(context.filesDir, DIR), NAME)

    private fun store(context: Context, uri: Uri): Boolean {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        // A bounds-only decode returns no bitmap by design: what it reads lands in
        // [bounds]. Only a stream that would not open means the photo can't be read.
        val opened = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
            true
        } ?: false
        if (!opened || bounds.outWidth <= 0 || bounds.outHeight <= 0) return false

        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight, MAX_DECODE)
        }
        val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) } ?: return false
        val rotation = runCatching {
            resolver.openInputStream(uri)?.use {
                when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_TRANSPOSE -> 90
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180
                    ExifInterface.ORIENTATION_ROTATE_270, ExifInterface.ORIENTATION_TRANSVERSE -> 270
                    else -> 0
                }
            }
        }.getOrNull() ?: 0

        val square = squareOf(decoded, rotation)
        if (square !== decoded) decoded.recycle()

        val dir = File(context.filesDir, DIR).apply { mkdirs() }
        val temp = File(dir, "$NAME.tmp")
        val ok = runCatching {
            temp.outputStream().use { out -> square.compress(Bitmap.CompressFormat.JPEG, 90, out) }
        }.getOrDefault(false)
        square.recycle()
        if (!ok || temp.length() == 0L) {
            temp.delete()
            return false
        }
        // A rename within one folder replaces the old photo in one step, so a
        // failure part-way never leaves half a picture behind.
        val target = File(dir, NAME)
        if (!temp.renameTo(target)) {
            temp.delete()
            return false
        }
        return true
    }

    /** The centre square of [source], turned upright and scaled to [SIDE]. */
    private fun squareOf(source: Bitmap, rotation: Int): Bitmap {
        val crop = centreSquare(source.width, source.height)
        val scale = SIDE.toFloat() / crop.side
        val matrix = Matrix().apply {
            if (scale < 1f) postScale(scale, scale)
            if (rotation != 0) postRotate(rotation.toFloat())
        }
        return Bitmap.createBitmap(source, crop.left, crop.top, crop.side, crop.side, matrix, true)
    }

    /** The largest centred square inside a width × height picture. */
    internal data class Square(val left: Int, val top: Int, val side: Int)

    internal fun centreSquare(width: Int, height: Int): Square {
        val side = minOf(width, height).coerceAtLeast(1)
        return Square(left = (width - side) / 2, top = (height - side) / 2, side = side)
    }

    /** The smallest power-of-two step down that brings the longest side to [max] or under. */
    internal fun sampleSizeFor(width: Int, height: Int, max: Int): Int {
        var sample = 1
        val longest = maxOf(width, height)
        while (longest / sample > max) sample *= 2
        return sample
    }
}
