package com.music.bitchord.playback.smart

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.Properties
import java.util.zip.ZipInputStream

/** What the Automix add-on for one phone type has to contain, from `assets/automix.properties`. */
internal class AutomixManifest(
    val version: Int,
    val abi: String,
    val files: List<Part>,
    /** The size of the download, in MB, to tell somebody before they start it. */
    val downloadMb: Int,
) {
    class Part(val name: String, val bytes: Long, val sha256: String)

    val fileName: String get() = "ReChord-Automix-${version}_$abi.zip"
    val bytes: Long get() = files.sumOf { it.bytes }

    /** Whether all of it is in [folder]. By size: what is there was checked in full as it arrived. */
    fun isIn(folder: File): Boolean = files.all { File(folder, it.name).length() == it.bytes }

    companion object {
        const val ENGINE = "libonnxruntime.so"

        /** For the first of [abis], best first, that there is an add-on for; null when there is none. */
        fun read(source: InputStream, abis: List<String>): AutomixManifest? {
            val values = Properties().apply { load(source) }
            val abi = abis.firstOrNull { values.getProperty("engine.$it") != null } ?: return null
            fun part(key: String, name: String): Part {
                val (bytes, sha) = values.getProperty(key).trim().split(' ')
                return Part(name, bytes.toLong(), sha)
            }
            return AutomixManifest(
                version = values.getProperty("version").trim().toInt(),
                abi = abi,
                files = listOf(
                    part("engine.$abi", ENGINE),
                    part(BeatTracker.MODEL_ASSET, BeatTracker.MODEL_ASSET),
                    part(VocalTracker.MODEL_ASSET, VocalTracker.MODEL_ASSET),
                ),
                downloadMb = values.getProperty("download.$abi").trim().toInt(),
            )
        }
    }
}

/**
 * Unpacks the add-on from [source] into the empty folder [into], taking only
 * the files [manifest] names and only if each is exactly the one it describes.
 * Throws on anything else: missing, cut short, too long, or different.
 *
 * [proceed] is asked as it goes and stops it by answering false.
 */
internal fun unpackAutomix(source: InputStream, manifest: AutomixManifest, into: File, proceed: () -> Boolean) {
    val wanted = manifest.files.associateBy { it.name }
    val done = HashSet<String>()
    val buffer = ByteArray(64 * 1024)
    ZipInputStream(source).use { zip ->
        while (true) {
            val entry = zip.nextEntry ?: break
            // Looked up, never used as a path: a name with folders in it matches nothing.
            val part = wanted[entry.name] ?: continue
            if (!done.add(part.name)) throw IOException("${part.name} is in the add-on twice")
            val digest = MessageDigest.getInstance("SHA-256")
            var written = 0L
            File(into, part.name).outputStream().use { output ->
                while (true) {
                    if (!proceed()) throw AutomixCancelled()
                    val read = zip.read(buffer)
                    if (read < 0) break
                    written += read
                    if (written > part.bytes) throw IOException("${part.name} is larger than it should be")
                    output.write(buffer, 0, read)
                    digest.update(buffer, 0, read)
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(java.util.Locale.ROOT, it) }
            if (written != part.bytes || actual != part.sha256) throw IOException("${part.name} is not the expected file")
        }
    }
    val missing = wanted.keys - done
    if (missing.isNotEmpty()) throw IOException("The add-on is missing $missing")
}

internal class AutomixCancelled : IOException("Cancelled")
