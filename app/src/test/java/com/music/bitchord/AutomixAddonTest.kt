package com.music.bitchord

import com.music.bitchord.playback.smart.AutomixCancelled
import com.music.bitchord.playback.smart.AutomixManifest
import com.music.bitchord.playback.smart.BeatTracker
import com.music.bitchord.playback.smart.VocalTracker
import com.music.bitchord.playback.smart.unpackAutomix
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The Automix add-on: only exactly what the app was built for is ever unpacked as installed. */
class AutomixAddonTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val root = listOf(File("."), File("..")).first { File(it, "settings.gradle.kts").isFile }

    private val contents = mapOf(
        AutomixManifest.ENGINE to ByteArray(200_000) { (it * 31).toByte() },
        BeatTracker.MODEL_ASSET to ByteArray(90_000) { (it * 7).toByte() },
        VocalTracker.MODEL_ASSET to ByteArray(10) { it.toByte() },
    )
    private val manifest = AutomixManifest(
        version = 1,
        abi = "arm64-v8a",
        files = contents.map { (name, bytes) -> AutomixManifest.Part(name, bytes.size.toLong(), sha(bytes)) },
        downloadMb = 1,
    )

    private fun sha(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun zip(files: List<Pair<String, ByteArray>>): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            files.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
    }.toByteArray()

    private fun unpack(zip: ByteArray, proceed: () -> Boolean = { true }): File =
        temp.newFolder().also { unpackAutomix(ByteArrayInputStream(zip), manifest, it, proceed) }

    private fun refused(zip: ByteArray) {
        val into = temp.newFolder()
        assertThrows(IOException::class.java) { unpackAutomix(ByteArrayInputStream(zip), manifest, into) { true } }
    }

    private fun read(vararg abis: String): AutomixManifest? =
        File(root, "app/src/main/assets/automix.properties").inputStream().use { AutomixManifest.read(it, abis.toList()) }

    @Test
    fun theRightAddonIsUnpackedWhole() {
        val folder = unpack(zip(contents.toList()))
        contents.forEach { (name, bytes) -> assertArrayEquals(name, bytes, File(folder, name).readBytes()) }
        assertTrue(manifest.isIn(folder))
    }

    @Test
    fun anythingElseIsRefused() {
        val engine = contents.getValue(AutomixManifest.ENGINE)
        fun withEngine(bytes: ByteArray) = zip((contents + (AutomixManifest.ENGINE to bytes)).toList())
        // Different, shorter, longer, missing, twice over.
        refused(withEngine(engine.copyOf().also { it[5] = (it[5] + 1).toByte() }))
        refused(withEngine(engine.copyOf(engine.size - 1)))
        refused(withEngine(engine.copyOf(engine.size + 1)))
        refused(zip(contents.toList().drop(1)))
        refused(zip(emptyList()))
        refused("<html>Not found</html>".toByteArray())
    }

    @Test
    fun aDownloadCutShortIsRefused() {
        val whole = zip(contents.toList())
        for (part in listOf(1, 4, 10)) refused(whole.copyOf(whole.size * part / 20))
    }

    @Test
    fun aFileOutsideItsFolderIsNeverWritten() {
        val into = temp.newFolder("inside")
        unpackAutomix(
            ByteArrayInputStream(zip(listOf("../outside.txt" to ByteArray(3)) + contents.toList())), manifest, into,
        ) { true }
        assertFalse(File(into.parentFile, "outside.txt").exists())
        assertEquals(contents.keys, into.list().orEmpty().toSet())
    }

    @Test
    fun itStopsWhenAsked() {
        var asked = 0
        assertThrows(AutomixCancelled::class.java) { unpack(zip(contents.toList())) { ++asked < 3 } }
        assertEquals(3, asked)
    }

    @Test
    fun halfAnAddonIsNotThere() {
        val folder = unpack(zip(contents.toList()))
        File(folder, BeatTracker.MODEL_ASSET).delete()
        assertFalse(manifest.isIn(folder))
        assertFalse(manifest.isIn(File(folder, "nothing")))
    }

    @Test
    fun everyPhoneTypeHasItsOwn() {
        assertEquals("ReChord-Automix-1_arm64-v8a.zip", read("arm64-v8a", "armeabi-v7a")?.fileName)
        assertEquals("ReChord-Automix-1_armeabi-v7a.zip", read("armeabi-v7a")?.fileName)
        assertEquals("ReChord-Automix-1_x86_64.zip", read("x86_64", "arm64-v8a")?.fileName)
        assertNull(read("mips"))
    }

    @Test
    fun theModelsInTheRepositoryAreTheOnesTheAppExpects() {
        val expected = checkNotNull(read("arm64-v8a")).files.filter { it.name.endsWith(".onnx") }
        assertEquals(2, expected.size)
        expected.forEach { part ->
            val bytes = File(root, "native/automix/${part.name}").readBytes()
            assertEquals(part.name, part.bytes, bytes.size.toLong())
            assertEquals(part.name, part.sha256, sha(bytes))
            assertFalse("${part.name} is back in the phone app", File(root, "app/src/main/assets/${part.name}").exists())
        }
    }
}
